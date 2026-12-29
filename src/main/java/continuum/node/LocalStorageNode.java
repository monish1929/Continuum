package continuum.node;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.NoSuchFileException;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.UUID;
import continuum.model.NodeCapacity;
import java.nio.file.FileStore;
public class LocalStorageNode implements StorageNode {

    private final String nodeId;
    private final Path storageRoot;

    public LocalStorageNode(String nodeId, Path storageRoot)
            throws IOException {

        if (nodeId == null || nodeId.isBlank()) {
            throw new IllegalArgumentException("Invalid node ID");
        }

        this.nodeId = nodeId;
        this.storageRoot = storageRoot;

        Files.createDirectories(storageRoot);
    }

    @Override
    public String getNodeId() {
        return nodeId;
    }

    private Path resolveChunkPath(String fileId, int chunkIndex) {

        if (fileId == null ||
                !UUID.fromString(fileId).toString().equals(fileId)) {
            throw new IllegalArgumentException("Invalid file ID");
        }

        if (chunkIndex < 0) {
            throw new IllegalArgumentException("Invalid chunk index");
        }

        return storageRoot
                .resolve(fileId)
                .resolve("chunk_" + chunkIndex + ".bin");
    }

    @Override
    public void storeChunk(
            String fileId,
            int chunkIndex,
            byte[] data,
            int length
    ) throws IOException {

        if (data == null || length <= 0 || length > data.length) {

            throw new IllegalArgumentException(
                    "Invalid chunk data or length"
            );
        }

        Path chunkPath = resolveChunkPath(fileId, chunkIndex);

        Files.createDirectories(chunkPath.getParent());

        OutputStream stream = Files.newOutputStream(
                chunkPath,
                StandardOpenOption.CREATE_NEW,
                StandardOpenOption.WRITE
        );

        try (OutputStream fos = stream) {

            fos.write(data, 0, length);

        } catch (IOException e) {

            try {
                Files.deleteIfExists(chunkPath);
            } catch (IOException cleanupError) {
                e.addSuppressed(cleanupError);
            }

            throw e;
        }
    }

    @Override
    public InputStream openChunk(String fileId, int chunkIndex)
            throws IOException {

        Path chunkPath = resolveChunkPath(fileId, chunkIndex);

        return Files.newInputStream(chunkPath);
    }

    @Override
    public long getChunkSize(String fileId, int chunkIndex)
            throws IOException {

        Path chunkPath = resolveChunkPath(fileId, chunkIndex);

        return Files.size(chunkPath);
    }

    @Override
    public boolean chunkExists(String fileId, int chunkIndex)
            throws IOException {

        Path chunkPath = resolveChunkPath(fileId, chunkIndex);

        try {

            BasicFileAttributes attributes = Files.readAttributes(
                    chunkPath,
                    BasicFileAttributes.class
            );

            if (!attributes.isRegularFile()) {
                throw new IOException("Invalid chunk file");
            }

            return true;

        } catch (NoSuchFileException e) {

            return false;
        }
    }

    @Override
    public void deleteChunk(String fileId, int chunkIndex)
            throws IOException {

        Path chunkPath = resolveChunkPath(fileId, chunkIndex);

        Files.deleteIfExists(chunkPath);
    }
    @Override
    public boolean isReachable() throws IOException {

        return Files.readAttributes(
                storageRoot,
                BasicFileAttributes.class
        ).isDirectory();
    }
    @Override
    public NodeCapacity getCapacity() throws IOException {

        FileStore store = Files.getFileStore(storageRoot);

        long totalBytes = store.getTotalSpace();

        long availableBytes = store.getUsableSpace();

        return new NodeCapacity(
                nodeId,
                totalBytes,
                availableBytes
        );
    }
}