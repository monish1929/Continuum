package continuum.coordinator.service;

import continuum.coordinator.dto.FileUploadResponse;
import continuum.coordinator.entity.StoredFile;
import continuum.coordinator.entity.User;
import continuum.coordinator.repository.StoredFileRepository;
import continuum.coordinator.repository.UserRepository;
import continuum.coordinator.dto.FileResponse;
import continuum.coordinator.dto.FileHealthResponse;
import continuum.coordinator.dto.RepairResponse;
import continuum.coordinator.dto.RepairHistoryResponse;

import continuum.model.StorageHealthStatus;

import java.security.NoSuchAlgorithmException;
import java.util.List;
import continuum.model.FileMetaData;
import continuum.model.ProtectionPolicy;

import continuum.service.KeyManager;
import continuum.service.StorageEngine;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;

@Service
public class FileService {

    private static final Logger log =
            LoggerFactory.getLogger(FileService.class);

    private final StorageEngine storageEngine;

    private final KeyManager keyManager;

    private final UserRepository userRepository;

    private final StoredFileRepository storedFileRepository;

    public FileService(
            StorageEngine storageEngine,
            KeyManager keyManager,
            UserRepository userRepository,
            StoredFileRepository storedFileRepository) {

        this.storageEngine = storageEngine;
        this.keyManager = keyManager;
        this.userRepository = userRepository;
        this.storedFileRepository = storedFileRepository;
    }

    @Transactional(rollbackFor = Exception.class)
    public FileUploadResponse uploadFile(
            Long userId,
            MultipartFile file,
            ProtectionPolicy policy
    ) throws IOException, GeneralSecurityException {

        // Step 1: Validate the uploaded file
        if (file == null || file.isEmpty()) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "File cannot be empty"
            );
        }

        if (policy == null) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Protection policy is required"
            );
        }

        String fileName = file.getOriginalFilename();

        if (fileName == null ||
                fileName.isBlank() ||
                fileName.length() > 255 ||
                fileName.contains("/") ||
                fileName.contains("\\") ||
                fileName.equals(".") ||
                fileName.equals("..") ||
                fileName.chars().anyMatch(Character::isISOControl)) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Invalid file name"
            );
        }

        // Step 2: Retrieve and lock authenticated user
        User user = userRepository.findByIdForUpdate(userId)
                .orElseThrow(() ->
                        new ResponseStatusException(
                                HttpStatus.UNAUTHORIZED,
                                "User not found"
                        )
                );

        // Step 3: Check storage quota
        if (!user.hasAvailableStorage(file.getSize())) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Storage quota exceeded"
            );
        }

        // Step 4: Create temporary file
        Path temporaryFile = Files.createTempFile(
                "continuum-upload-",
                ".tmp"
        );

        try {

            file.transferTo(temporaryFile);

            // Step 5: Call existing V6 storage engine
            FileMetaData metadata =
                    storageEngine.uploadAdaptive(
                            temporaryFile,
                            keyManager,
                            policy
                    );

            // Remove distributed data if PostgreSQL rolls back
            registerRollbackCleanup(metadata.getFileId());

            // Step 6: Save file ownership
            StoredFile storedFile = new StoredFile(
                    metadata.getFileId(),
                    fileName,
                    metadata.getFileSize(),
                    policy,
                    user,
                    metadata.getUploadedAt()
            );

            storedFileRepository.saveAndFlush(storedFile);

            // Step 7: Update storage usage
            user.increaseStorageUsed(
                    metadata.getFileSize()
            );

            userRepository.saveAndFlush(user);

            // Step 8: Return response
            return new FileUploadResponse(
                    metadata.getFileId(),
                    fileName,
                    metadata.getFileSize(),
                    policy,
                    metadata.getTotalChunks(),
                    user.getStorageUsed(),
                    user.getStorageQuota(),
                    metadata.getUploadedAt(),
                    "File uploaded successfully"
            );

        } finally {

            // Remove temporary plaintext file
            Files.deleteIfExists(temporaryFile);
        }
    }

    private void registerRollbackCleanup(String fileId) {

        TransactionSynchronizationManager
                .registerSynchronization(
                        new TransactionSynchronization() {

                            @Override
                            public void afterCompletion(int status) {

                                if (status != STATUS_ROLLED_BACK) {
                                    return;
                                }

                                try {

                                    storageEngine.deleteEncrypted(
                                            fileId,
                                            keyManager
                                    );

                                } catch (Exception e) {

                                    log.error(
                                            "Rollback cleanup failed for file {}",
                                            fileId,
                                            e
                                    );
                                }
                            }
                        }
                );
    }
    @Transactional(readOnly = true)
    public List<FileResponse> listFiles(Long userId) {

        return storedFileRepository
                .findByOwnerIdOrderByUploadedAtDesc(userId)
                .stream()
                .map(file -> new FileResponse(

                        file.getFileId(),
                        file.getFileName(),
                        file.getFileSize(),
                        file.getProtectionPolicy(),
                        file.getUploadedAt()

                ))
                .toList();
    }
    private StoredFile getOwnedFile(
            Long userId,
            String fileId) {

        return storedFileRepository
                .findByFileIdAndOwnerId(fileId, userId)
                .orElseThrow(() ->
                        new ResponseStatusException(
                                HttpStatus.NOT_FOUND,
                                "File not found"
                        )
                );
    }
    @Transactional(readOnly = true)
    public FileResponse downloadFile(
            Long userId,
            String fileId,
            Path destination
    ) throws IOException, GeneralSecurityException {

        // Verify ownership
        StoredFile file = getOwnedFile(userId, fileId);

        // Retrieve and decrypt distributed chunks
        storageEngine.downloadEncrypted(
                fileId,
                destination,
                keyManager
        );

        return new FileResponse(
                file.getFileId(),
                file.getFileName(),
                file.getFileSize(),
                file.getProtectionPolicy(),
                file.getUploadedAt()
        );
    }
    @Transactional(rollbackFor = Exception.class)
    public void deleteFile(
            Long userId,
            String fileId
    ) throws IOException, GeneralSecurityException {

        // Lock user to prevent concurrent quota updates
        User user = userRepository.findByIdForUpdate(userId)
                .orElseThrow(() ->
                        new ResponseStatusException(
                                HttpStatus.UNAUTHORIZED,
                                "User not found"
                        )
                );

        // Verify file ownership
        StoredFile file = getOwnedFile(userId, fileId);

        // Reduce user's storage usage
        user.decreaseStorageUsed(file.getFileSize());

        // Prepare database changes
        storedFileRepository.delete(file);

        userRepository.save(user);

        storedFileRepository.flush();

        // Delete encrypted chunks, replicas,
        // parity, manifest and encryption key
        storageEngine.deleteEncrypted(
                fileId,
                keyManager
        );
    }
    @Transactional(readOnly = true)
    public FileHealthResponse checkFileHealth(
            Long userId,
            String fileId
    ) throws IOException {

        // Verify ownership
        StoredFile file = getOwnedFile(userId, fileId);

        // Call V5 health scanner
        StorageHealthStatus health =
                storageEngine.inspectFileHealth(fileId);

        return new FileHealthResponse(
                file.getFileId(),
                file.getFileName(),
                health
        );
    }
    @Transactional
    public RepairResponse repairFile(
            Long userId,
            String fileId
    ) throws IOException, NoSuchAlgorithmException {

        // Serialize repair with deletion for this user
        userRepository.findByIdForUpdate(userId)
                .orElseThrow(() ->
                        new ResponseStatusException(
                                HttpStatus.UNAUTHORIZED,
                                "User not found"
                        )
                );

        // Verify ownership
        getOwnedFile(userId, fileId);

        StorageHealthStatus before =
                storageEngine.inspectFileHealth(fileId);

        if (before == StorageHealthStatus.HEALTHY) {

            return new RepairResponse(
                    fileId,
                    0,
                    before,
                    "File is already healthy"
            );
        }

        if (before == StorageHealthStatus.UNRECOVERABLE) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Insufficient healthy shards for recovery"
            );
        }

        if (before == StorageHealthStatus.UNKNOWN) {

            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Unable to determine file health"
            );
        }

        // Call V5 repair engine
        int repaired;

        try {

            repaired = storageEngine.repairFile(fileId);

        } catch (IOException e) {

            log.error("Repair failed for file {}", fileId, e);

            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "File repair could not be completed"
            );
        }

        StorageHealthStatus after =
                storageEngine.inspectFileHealth(fileId);

        return new RepairResponse(
                fileId,
                repaired,
                after,
                after == StorageHealthStatus.HEALTHY
                        ? "File repaired successfully"
                        : "File requires further inspection"
        );
    }
    @Transactional(readOnly = true)
    public List<RepairHistoryResponse> getRepairHistory(
            Long userId,
            String fileId) {

        // Verify ownership
        getOwnedFile(userId, fileId);

        return storageEngine
                .getRepairReportsByFile(fileId)
                .stream()
                .map(report -> new RepairHistoryResponse(

                        report.timestamp(),
                        report.healthBefore(),
                        report.healthAfter(),
                        report.repairedShards(),
                        report.successful()

                ))
                .toList();
    }
}
