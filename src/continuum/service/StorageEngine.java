package continuum.service;

import continuum.model.FileMetaData;
import continuum.util.HashUtils;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public class StorageEngine {

    private final ChunkManager chunkManager;
    private final MetadataManager metadataManager;
    private final int chunkSize;

    public StorageEngine(Path storageRoot, int chunkSize)
            throws IOException {

        this.chunkSize = chunkSize;

        this.chunkManager = new ChunkManager(
                storageRoot.resolve("chunks"),
                chunkSize);

        this.metadataManager = new MetadataManager(
                storageRoot.resolve("metadata"));
    }

    public FileMetaData upload(Path source)
        throws IOException, NoSuchAlgorithmException {

    if (!Files.isRegularFile(source)) {
        throw new IOException(
            "Invalid source file: " + source
        );
    }

    String fileId = UUID.randomUUID().toString();

    String fileName = source.getFileName().toString();

    long fileSize = Files.size(source);

    String fileHash = HashUtils.sha256(source);

    try {

        int totalChunks = chunkManager.splitFile(
            source, fileId
        );

        FileMetaData metadata = new FileMetaData(
            fileId,
            fileName,
            fileSize,
            chunkSize,
            totalChunks,
            fileHash,
            Instant.now()
        );

        metadataManager.saveMetadata(metadata);

        return metadata;

    } catch (IOException | RuntimeException e) {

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
}
    public void download(String fileId, Path destination)
            throws IOException, NoSuchAlgorithmException {
        validateFileId(fileId);
        FileMetaData metadata = metadataManager.loadMetadata(fileId);

        if (Files.exists(destination)) {
            throw new IOException(
                    "Destination already exists");
        }

        Path parent = destination.toAbsolutePath().getParent();

        Files.createDirectories(parent);

        Path temporary = Files.createTempFile(
                parent, "continuum-", ".tmp");

        try {

            chunkManager.reconstructFile(
                    fileId,
                    metadata.getTotalChunks(),
                    temporary);

            String recoveredHash = HashUtils.sha256(temporary);

            if (!metadata.getFileHash().equals(recoveredHash)) {
                throw new IOException(
                        "File integrity verification failed");
            }

            Files.move(temporary, destination);

        } finally {

            Files.deleteIfExists(temporary);
        }

    }

    public List<FileMetaData> listFiles()
            throws IOException {

        return metadataManager.listMetadata();
    }

    public void delete(String fileId)
            throws IOException {
        validateFileId(fileId);
        metadataManager.loadMetadata(fileId);

        chunkManager.deleteChunks(fileId);

        metadataManager.deleteMetadata(fileId);
    }

    public boolean verify(String fileId)
            throws IOException, NoSuchAlgorithmException {
        validateFileId(fileId);
        FileMetaData metadata = metadataManager.loadMetadata(fileId);

        Path temporary = Files.createTempFile(
                "continuum-verify-", ".tmp");

        try {

            chunkManager.reconstructFile(
                    fileId,
                    metadata.getTotalChunks(),
                    temporary);

            String actualHash = HashUtils.sha256(temporary);

            return metadata.getFileHash().equals(actualHash);

        } finally {

            Files.deleteIfExists(temporary);
        }
    }

    private void validateFileId(String fileId) {

        if (fileId == null) {
            throw new IllegalArgumentException("File ID is required");
        }

        try {

            UUID uuid = UUID.fromString(fileId);

            if (!uuid.toString().equals(fileId)) {
                throw new IllegalArgumentException();
            }

        } catch (IllegalArgumentException e) {

            throw new IllegalArgumentException(
                    "Invalid file ID: " + fileId);
        }
    }
}