package continuum.service;

import continuum.model.FileMetaData;
import continuum.model.FileManifest;
import continuum.model.ChunkMetadata;
import continuum.model.ChunkingResult;
import continuum.model.ChunkVerificationResult;
import continuum.model.IntegrityReport;
import continuum.util.HashUtils;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.List;
import java.util.ArrayList;
import java.util.UUID;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ExecutionException;

import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

public class StorageEngine {

    private static final int DEFAULT_THREAD_COUNT = 4;

    private final ChunkManager chunkManager;
    private final MetadataManager metadataManager;
    private final int chunkSize;

    private final ReentrantReadWriteLock storageLock =
            new ReentrantReadWriteLock();

    private final Lock readLock = storageLock.readLock();

    private final Lock writeLock = storageLock.writeLock();

    public StorageEngine(Path storageRoot, int chunkSize)
            throws IOException {

        this.chunkSize = chunkSize;

        this.chunkManager = new ChunkManager(
                storageRoot.resolve("chunks"),
                chunkSize
        );

        this.metadataManager = new MetadataManager(
                storageRoot.resolve("metadata")
        );
    }

    // Upload file - Write lock
    public FileMetaData upload(Path source)
            throws IOException, NoSuchAlgorithmException {

        writeLock.lock();

        try {

            if (!Files.isRegularFile(source)) {
                throw new IOException(
                        "Invalid source file: " + source
                );
            }

            String fileId = UUID.randomUUID().toString();

            String fileName = source.getFileName().toString();

            try {

                ChunkingResult result =
                        chunkManager.splitFile(source, fileId);

                for (ChunkMetadata chunk : result.chunks()) {

                    System.out.println(
                            "Chunk index: " + chunk.getChunkIndex()
                    );

                    System.out.println(
                            "Chunk size: " + chunk.getChunkSize()
                    );

                    System.out.println(
                            "Chunk hash: " + chunk.getChunkHash()
                    );

                    System.out.println("-----------------------");
                }

                FileMetaData metadata = new FileMetaData(
                        fileId,
                        fileName,
                        result.fileSize(),
                        chunkSize,
                        result.totalChunks(),
                        result.fileHash(),
                        Instant.now()
                );

                FileManifest manifest = new FileManifest(
                        metadata,
                        result.chunks()
                );

                metadataManager.saveManifest(manifest);

                return metadata;

            } catch (IOException |
                     NoSuchAlgorithmException |
                     RuntimeException e) {

                try {
                    chunkManager.deleteChunks(fileId);
                } catch (IOException cleanupError) {
                    e.addSuppressed(cleanupError);
                }

                try {
                    metadataManager.deleteMetadata(fileId);
                } catch (IOException cleanupError) {
                    e.addSuppressed(cleanupError);
                }

                throw e;
            }

        } finally {

            writeLock.unlock();
        }
    }

    // Download file - Read lock
    public void download(String fileId, Path destination)
            throws IOException, NoSuchAlgorithmException {

        readLock.lock();

        try {

            validateFileId(fileId);

            FileMetaData metadata =
                    metadataManager.loadMetadata(fileId);

            if (Files.exists(destination)) {
                throw new IOException(
                        "Destination already exists"
                );
            }

            Path parent =
                    destination.toAbsolutePath().getParent();

            Files.createDirectories(parent);

            Path temporary = Files.createTempFile(
                    parent, "continuum-", ".tmp"
            );

            try {

                chunkManager.reconstructFile(
                        fileId,
                        metadata.getTotalChunks(),
                        temporary
                );

                String recoveredHash =
                        HashUtils.sha256(temporary);

                if (!metadata.getFileHash()
                        .equalsIgnoreCase(recoveredHash)) {

                    throw new IOException(
                            "File integrity verification failed"
                    );
                }

                Files.move(temporary, destination);

            } finally {

                Files.deleteIfExists(temporary);
            }

        } finally {

            readLock.unlock();
        }
    }

    // List files - Read lock
    public List<FileMetaData> listFiles()
            throws IOException {

        readLock.lock();

        try {

            return metadataManager.listMetadata();

        } finally {

            readLock.unlock();
        }
    }

    // Delete file - Write lock
    public void delete(String fileId)
            throws IOException {

        writeLock.lock();

        try {

            validateFileId(fileId);

            metadataManager.loadMetadata(fileId);

            chunkManager.deleteChunks(fileId);

            metadataManager.deleteMetadata(fileId);

        } finally {

            writeLock.unlock();
        }
    }

    // Whole-file streaming verification - Read lock
    public boolean verify(String fileId)
            throws IOException, NoSuchAlgorithmException {

        readLock.lock();

        try {

            validateFileId(fileId);

            FileMetaData metadata =
                    metadataManager.loadMetadata(fileId);

            String actualHash =
                    chunkManager.calculateFileHash(
                            fileId,
                            metadata.getTotalChunks()
                    );

            return metadata.getFileHash()
                    .equalsIgnoreCase(actualHash);

        } finally {

            readLock.unlock();
        }
    }

    // Validate UUID
    private void validateFileId(String fileId) {

        if (fileId == null) {
            throw new IllegalArgumentException(
                    "File ID is required"
            );
        }

        try {

            UUID uuid = UUID.fromString(fileId);

            if (!uuid.toString().equals(fileId)) {
                throw new IllegalArgumentException();
            }

        } catch (IllegalArgumentException e) {

            throw new IllegalArgumentException(
                    "Invalid file ID: " + fileId
            );
        }
    }

    // Sequential chunk verification - Read lock
    public IntegrityReport verifyFileDetailed(String fileId)
            throws IOException {

        readLock.lock();

        try {

            validateFileId(fileId);

            FileManifest manifest =
                    metadataManager.loadManifest(fileId);

            List<ChunkVerificationResult> results =
                    new ArrayList<>();

            for (ChunkMetadata chunk : manifest.getChunks()) {

                ChunkVerificationResult result =
                        chunkManager.verifyChunkDetailed(
                                fileId, chunk
                        );

                results.add(result);
            }

            return new IntegrityReport(fileId, results);

        } finally {

            readLock.unlock();
        }
    }

    // Parallel chunk verification - Read lock
    public IntegrityReport verifyFileParallel(
            String fileId, int threadCount)
            throws IOException {

        readLock.lock();

        try {

            validateFileId(fileId);

            if (threadCount <= 0) {
                throw new IllegalArgumentException(
                        "Thread count must be positive"
                );
            }

            FileManifest manifest =
                    metadataManager.loadManifest(fileId);

            List<Future<ChunkVerificationResult>> futures =
                    new ArrayList<>();

            List<ChunkVerificationResult> results =
                    new ArrayList<>();

            try (ExecutorService executor =
                         Executors.newFixedThreadPool(threadCount)) {

                try {

                    // Submit all verification tasks
                    for (ChunkMetadata chunk : manifest.getChunks()) {

                        Future<ChunkVerificationResult> future =
                                executor.submit(() ->
                                        chunkManager.verifyChunkDetailed(
                                                fileId, chunk
                                        )
                                );

                        futures.add(future);
                    }

                    // Collect verification results
                    for (Future<ChunkVerificationResult> future
                            : futures) {

                        results.add(future.get());
                    }

                    return new IntegrityReport(fileId, results);

                } catch (InterruptedException e) {

                    Thread.currentThread().interrupt();

                    throw new IOException(
                            "Verification interrupted", e
                    );

                } catch (ExecutionException e) {

                    throw new IOException(
                            "Verification task failed",
                            e.getCause()
                    );

                } finally {

                    executor.shutdownNow();
                }
            }

        } finally {

            readLock.unlock();
        }
    }

    // Parallel verification with default thread count
    public IntegrityReport verifyFileParallel(String fileId)
            throws IOException {

        return verifyFileParallel(
                fileId, DEFAULT_THREAD_COUNT
        );
    }
    public boolean migrateFile(String fileId)
        throws IOException, NoSuchAlgorithmException {

    writeLock.lock();

    try {

        validateFileId(fileId);

        String version =
                metadataManager.getMetadataVersion(fileId);

        if (version.equals("2")) {
            return false;
        }

        if (!version.equals("1")) {
            throw new IOException(
                    "Unsupported metadata version: " + version
            );
        }

        FileMetaData metadata =
                metadataManager.loadMetadata(fileId);

        if (!fileId.equals(metadata.getFileId())) {
            throw new IOException("File ID mismatch");
        }

        FileManifest manifest =
                chunkManager.buildManifest(metadata);

        metadataManager.saveManifest(manifest);

        return true;

    } finally {

        writeLock.unlock();
    }
}
}