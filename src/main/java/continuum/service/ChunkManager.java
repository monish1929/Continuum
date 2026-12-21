package continuum.service;

import continuum.model.ChunkMetadata;
import continuum.model.ChunkStatus;
import continuum.model.ChunkingResult;
import continuum.util.HashUtils;
import continuum.model.ChunkVerificationResult;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import continuum.model.FileMetaData;
import continuum.model.FileManifest;
import continuum.node.StorageNode;
import continuum.allocation.NodeAllocator;
import continuum.node.NodeRegistry;
import java.nio.file.NoSuchFileException;
public class ChunkManager {

    private final Path storageRoot;
    private final int chunkSize;

    public ChunkManager(Path storageRoot, int chunkSize) {
        if (chunkSize <= 0) {
            throw new IllegalArgumentException("Chunk size must be positive");
        }

        this.storageRoot = storageRoot;
        this.chunkSize = chunkSize;
    }

    public ChunkingResult splitFile(Path source, String fileId)
            throws IOException, NoSuchAlgorithmException {

        Path storage = storageRoot.resolve(fileId);
        Files.createDirectories(storage);

        byte[] buffer = new byte[chunkSize];
        int chunkIndex = 0;
        long fileSize = 0;
        List<ChunkMetadata> chunks = new ArrayList<>();
        MessageDigest fileDigest = MessageDigest.getInstance("SHA-256");

        try (InputStream fis = Files.newInputStream(source)) {
            while (true) {
                int bytesRead = fis.readNBytes(buffer, 0, chunkSize);
                if (bytesRead == 0) {
                    break;
                }

                // Feed the same valid bytes to two independent hashes.
                fileDigest.update(buffer, 0, bytesRead);
                String chunkHash = HashUtils.sha256(buffer, bytesRead);

                Path destination = storage.resolve("chunk_" + chunkIndex + ".bin");
                try (OutputStream fos = Files.newOutputStream(destination)) {
                    fos.write(buffer, 0, bytesRead);
                }

                // Record the chunk only after its output stream closes successfully.
                ChunkMetadata metadata = new ChunkMetadata(chunkIndex, bytesRead, chunkHash);
                chunks.add(metadata);
                fileSize += bytesRead;
                chunkIndex++;
            }
        }

        // digest() finalizes and resets the running hash. Call it once at EOF.
        String fileHash = HexFormat.of().formatHex(fileDigest.digest());
        return new ChunkingResult(fileHash, fileSize, chunks);
    }

    public void reconstructFile(String fileId, int totalChunks, Path destination)
            throws IOException {

        Path storage = storageRoot.resolve(fileId);
        byte[] buffer = new byte[8192];

        try (OutputStream fos = Files.newOutputStream(destination)) {
            for (int i = 0; i < totalChunks; i++) {
                Path chunkPath = storage.resolve("chunk_" + i + ".bin");
                try (InputStream fis = Files.newInputStream(chunkPath)) {
                    int bytesRead;
                    while ((bytesRead = fis.read(buffer)) != -1) {
                        fos.write(buffer, 0, bytesRead);
                    }
                }
            }
        }
    }

    public void deleteChunks(String fileId) throws IOException {
        Path storage = storageRoot.resolve(fileId);

        if (!Files.exists(storage)) {
            return;
        }

        try (var files = Files.list(storage)) {
            for (Path path : files.toList()) {
                Files.delete(path);
            }
        }

        Files.delete(storage);
    }

    public ChunkStatus verifyChunk(
            String fileId,
            ChunkMetadata metadata)
            throws IOException, NoSuchAlgorithmException {
        Path chunkPath = storageRoot
                .resolve(fileId)
                .resolve("chunk_" + metadata.getChunkIndex() + ".bin");
        if (Files.notExists(chunkPath)) {
            return ChunkStatus.MISSING;
        }
        long actualSize = Files.size(chunkPath);
        if (actualSize != metadata.getChunkSize()) {
            return ChunkStatus.CORRUPTED;
        }
        String actualHash = HashUtils.sha256(chunkPath);

        if (!actualHash.equalsIgnoreCase(metadata.getChunkHash())) {
            return ChunkStatus.CORRUPTED;
        }
        return ChunkStatus.HEALTHY;

    }

    public ChunkVerificationResult verifyChunkDetailed(
            String fileId,
            ChunkMetadata metadata) {

        int index = metadata.getChunkIndex();

        try {

            ChunkStatus status = verifyChunk(fileId, metadata);

            String message = switch (status) {

                case HEALTHY -> "All integrity checks passed";

                case CORRUPTED -> "Chunk size or hash mismatch";

                case MISSING -> "Chunk file not found";

                case ERROR -> "Chunk verification failed";
            };

            return new ChunkVerificationResult(
                    index, status, message);

        } catch (IOException | NoSuchAlgorithmException e) {

            return new ChunkVerificationResult(
                    index,
                    ChunkStatus.ERROR,
                    "Verification failed: " + e.getMessage());
        }
    }

    public String calculateFileHash(
            String fileId,
            int totalChunks)
            throws IOException, NoSuchAlgorithmException {

        Path storage = storageRoot.resolve(fileId);

        MessageDigest md = MessageDigest.getInstance("SHA-256");

        byte[] buffer = new byte[8192];

        for (int i = 0; i < totalChunks; i++) {

            Path chunkPath = storage.resolve(
                    "chunk_" + i + ".bin");

            try (InputStream fis = Files.newInputStream(chunkPath)) {

                int bytesRead;

                while ((bytesRead = fis.read(buffer)) != -1) {

                    md.update(buffer, 0, bytesRead);
                }
            }
        }

        return HexFormat.of().formatHex(md.digest());
    }

    public FileManifest buildManifest(FileMetaData metadata)
            throws IOException, NoSuchAlgorithmException {

        String fileId = metadata.getFileId();

        Path storage = storageRoot.resolve(fileId);

        List<ChunkMetadata> chunks = new ArrayList<>();

        long fileSize = metadata.getFileSize();
        int originalChunkSize = metadata.getChunkSize();

        if (fileSize < 0 || originalChunkSize <= 0) {
            throw new IOException("Invalid file metadata");
        }

        long expectedChunks = fileSize / originalChunkSize;

        if (fileSize % originalChunkSize != 0) {
            expectedChunks++;
        }

        if (expectedChunks != metadata.getTotalChunks()) {
            throw new IOException("Invalid chunk count");
        }

        long totalSize = 0;

        for (int i = 0; i < metadata.getTotalChunks(); i++) {

            Path chunkPath = storage.resolve(
                    "chunk_" + i + ".bin");

            long actualSize = Files.size(chunkPath);

            long expectedSize = Math.min(
                    originalChunkSize,
                    fileSize - (long) i * originalChunkSize);

            if (actualSize != expectedSize) {
                throw new IOException(
                        "Chunk " + i + " size mismatch");
            }

            String chunkHash = HashUtils.sha256(chunkPath);

            ChunkMetadata chunk = new ChunkMetadata(
                    i,
                    (int) actualSize,
                    chunkHash);

            chunks.add(chunk);

            totalSize += actualSize;
        }

        if (totalSize != fileSize) {
            throw new IOException("File size mismatch");
        }

        String actualHash = calculateFileHash(
                fileId,
                metadata.getTotalChunks());

        if (!metadata.getFileHash().equalsIgnoreCase(actualHash)) {

            throw new IOException(
                    "Cannot migrate corrupted file");
        }

        return new FileManifest(metadata, chunks);
    }

    public ChunkingResult splitFileDistributed(
            Path source,
            String fileId,
            List<StorageNode> nodes,
            NodeAllocator allocator) throws IOException, NoSuchAlgorithmException {

        if (nodes == null || nodes.isEmpty()) {
            throw new IOException("No storage nodes available");
        }

        // Take a fixed snapshot for this upload
        List<StorageNode> availableNodes = List.copyOf(nodes);

        byte[] buffer = new byte[chunkSize];

        int chunkIndex = 0;

        long fileSize = 0;

        List<ChunkMetadata> chunks = new ArrayList<>();

        List<StorageNode> writtenNodes = new ArrayList<>();

        MessageDigest fileDigest = MessageDigest.getInstance("SHA-256");

        try (InputStream fis = Files.newInputStream(source)) {

            while (true) {

                int bytesRead = fis.readNBytes(
                        buffer, 0, chunkSize);

                if (bytesRead == 0) {
                    break;
                }

                fileDigest.update(buffer, 0, bytesRead);

                String chunkHash = HashUtils.sha256(buffer, bytesRead);

                // TODO 1: Select storage node using allocator
                StorageNode node = allocator.selectNode(availableNodes, chunkIndex);
                // TODO 2: Create ChunkMetadata with node ID
                ChunkMetadata metadata = new ChunkMetadata(
                        chunkIndex,
                        bytesRead,
                        chunkHash,
                        node.getNodeId());
                // TODO 3: Store chunk in selected node
                node.storeChunk(fileId, chunkIndex, buffer, bytesRead);
                // TODO 4: Add node to writtenNodes
                writtenNodes.add(node);
                // TODO 5: Add ChunkMetadata to chunks
                chunks.add(metadata);               
                fileSize += bytesRead;

                chunkIndex++;
            }

            String fileHash = HexFormat.of().formatHex(fileDigest.digest());

            return new ChunkingResult(
                    fileHash,
                    fileSize,
                    chunks);

        } catch (IOException | NoSuchAlgorithmException | RuntimeException e) {

            // Rollback successfully stored chunks
            for (int i = 0; i < writtenNodes.size(); i++) {

                try {

                    writtenNodes.get(i).deleteChunk(fileId, i);

                } catch (IOException cleanupError) {

                    e.addSuppressed(cleanupError);
                }
            }

            throw e;
        }
    }
    public void reconstructFileDistributed(
        FileManifest manifest,
        NodeRegistry registry,
        Path destination
) throws IOException {

    String fileId =
            manifest.getFileMetadata().getFileId();

    byte[] buffer = new byte[8192];

    List<ChunkMetadata> chunks = manifest.getChunks();

    try (OutputStream fos =
                 Files.newOutputStream(destination)) {

        for (int i = 0; i < chunks.size(); i++) {

            ChunkMetadata chunk = chunks.get(i);

            if (chunk.getChunkIndex() != i) {
                throw new IOException("Invalid chunk sequence");
            }

            StorageNode node;

            try {

                node = registry.getNode(chunk.getNodeId());

            } catch (IllegalArgumentException e) {

                throw new IOException(
                        "Storage node unavailable: " +
                        chunk.getNodeId(), e
                );
            }

            long bytesCopied = 0;

            try (InputStream fis =
                         node.openChunk(
                             fileId,
                             chunk.getChunkIndex()
                         )) {

                int bytesRead;

                while ((bytesRead = fis.read(buffer)) != -1) {

                    bytesCopied += bytesRead;

                    if (bytesCopied > chunk.getChunkSize()) {

                        throw new IOException(
                            "Chunk exceeds expected size"
                        );
                    }

                    fos.write(buffer, 0, bytesRead);
                }
            }

            if (bytesCopied != chunk.getChunkSize()) {

                throw new IOException(
                    "Chunk size mismatch: " + i
                );
            }
        }
    }
}
public ChunkVerificationResult verifyChunkDistributed(
        String fileId,
        ChunkMetadata metadata,
        NodeRegistry registry
) {

    int index = metadata.getChunkIndex();

    try {

        StorageNode node =
                registry.getNode(metadata.getNodeId());

        MessageDigest md =
                MessageDigest.getInstance("SHA-256");

        byte[] buffer = new byte[8192];

        long actualSize = 0;

        try (InputStream fis =
                     node.openChunk(fileId, index)) {

            int bytesRead;

            while ((bytesRead = fis.read(buffer)) != -1) {

                actualSize += bytesRead;

                if (actualSize > metadata.getChunkSize()) {

                    return new ChunkVerificationResult(
                            index,
                            ChunkStatus.CORRUPTED,
                            "Chunk exceeds expected size"
                    );
                }

                md.update(buffer, 0, bytesRead);
            }
        }

        if (actualSize != metadata.getChunkSize()) {

            return new ChunkVerificationResult(
                    index,
                    ChunkStatus.CORRUPTED,
                    "Chunk size mismatch"
            );
        }

        String actualHash =
                HexFormat.of().formatHex(md.digest());

        if (!actualHash.equalsIgnoreCase(
                metadata.getChunkHash())) {

            return new ChunkVerificationResult(
                    index,
                    ChunkStatus.CORRUPTED,
                    "Chunk hash mismatch"
            );
        }

        return new ChunkVerificationResult(
                index,
                ChunkStatus.HEALTHY,
                "Verified on " + metadata.getNodeId()
        );

    } catch (NoSuchFileException e) {

        return new ChunkVerificationResult(
                index,
                ChunkStatus.MISSING,
                "Chunk missing from " + metadata.getNodeId()
        );

    } catch (IOException |
             NoSuchAlgorithmException |
             IllegalArgumentException e) {

        return new ChunkVerificationResult(
                index,
                ChunkStatus.ERROR,
                "Verification failed: " + e.getMessage()
        );
    }
}
public String calculateFileHashDistributed(
        FileManifest manifest,
        NodeRegistry registry
) throws IOException, NoSuchAlgorithmException {

    String fileId =
            manifest.getFileMetadata().getFileId();

    MessageDigest md =
            MessageDigest.getInstance("SHA-256");

    byte[] buffer = new byte[8192];

    List<ChunkMetadata> chunks = manifest.getChunks();

    for (int i = 0; i < chunks.size(); i++) {

        ChunkMetadata chunk = chunks.get(i);

        if (chunk.getChunkIndex() != i) {
            throw new IOException("Invalid chunk sequence");
        }

        StorageNode node =
                registry.getNode(chunk.getNodeId());

        try (InputStream fis =
                     node.openChunk(fileId, i)) {

            int bytesRead;

            while ((bytesRead = fis.read(buffer)) != -1) {

                md.update(buffer, 0, bytesRead);
            }
        }
    }

    return HexFormat.of().formatHex(md.digest());
}
public void deleteDistributedChunks(
        FileManifest manifest,
        NodeRegistry registry
) throws IOException {

    String fileId =
            manifest.getFileMetadata().getFileId();

    IOException failure = null;

    for (ChunkMetadata chunk : manifest.getChunks()) {

        try {

            StorageNode node =
                    registry.getNode(chunk.getNodeId());

            node.deleteChunk(
                    fileId,
                    chunk.getChunkIndex()
            );

        } catch (IOException | IllegalArgumentException e) {

            if (failure == null) {

                failure = new IOException(
                        "Distributed deletion incomplete"
                );
            }

            failure.addSuppressed(e);
        }
    }

    if (failure != null) {
        throw failure;
    }
}
}
