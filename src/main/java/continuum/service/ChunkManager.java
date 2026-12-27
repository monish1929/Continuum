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
import javax.crypto.SecretKey;
import java.security.GeneralSecurityException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import continuum.allocation.ReplicaAllocator;
import continuum.model.StripeMetadata;
import continuum.redundancy.ReedSolomonCodec;
import java.util.Set;
import java.util.HashSet;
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
    private byte[] createChunkAAD(String fileId, int chunkIndex) {

        return (fileId + ":" + chunkIndex)
                .getBytes(StandardCharsets.UTF_8);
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
    public ChunkingResult splitFileEncrypted(
            Path source,
            String fileId,
            List<StorageNode> nodes,
            NodeAllocator allocator,
            SecretKey key
    ) throws IOException, GeneralSecurityException {

        return splitFileEncrypted(
                source,
                fileId,
                nodes,
                allocator,
                key,
                1
        );
    }
    public ChunkingResult splitFileEncrypted(
            Path source,
            String fileId,
            List<StorageNode> nodes,
            NodeAllocator allocator,
            SecretKey key,
            int replicationFactor
    ) throws IOException, GeneralSecurityException {

        if (nodes == null || nodes.isEmpty()) {

            throw new IOException("No storage nodes available");
        }

        List<StorageNode> availableNodes = List.copyOf(nodes);

        if (replicationFactor <= 0 ||
                replicationFactor > availableNodes.size()) {

            throw new IllegalArgumentException(
                    "Invalid replication factor");
        }

        EncryptionService encryptionService =
                new EncryptionService();

        ReplicaAllocator replicaAllocator =
                new ReplicaAllocator();

        int plaintextChunkSize = Math.min(
                chunkSize,
                (4 * 1024 * 1024) - 28
        );

        byte[] buffer = new byte[plaintextChunkSize];

        int chunkIndex = 0;

        long fileSize = 0;

        List<ChunkMetadata> chunks = new ArrayList<>();

        // Track individual chunk copies for rollback
        record ChunkWrite(StorageNode node, int index) {}

        List<ChunkWrite> writtenCopies = new ArrayList<>();

        MessageDigest fileDigest =
                MessageDigest.getInstance("SHA-256");

        try (InputStream fis = Files.newInputStream(source)) {

            while (true) {

                int bytesRead = fis.readNBytes(
                        buffer, 0, plaintextChunkSize
                );

                if (bytesRead == 0) {
                    break;
                }

                if (chunkIndex >= 1_000_000) {
                    throw new IOException("Chunk limit exceeded");
                }

                fileDigest.update(buffer, 0, bytesRead);

                byte[] plaintext =
                        Arrays.copyOf(buffer, bytesRead);

                byte[] aad =
                        createChunkAAD(fileId, chunkIndex);

                // Encrypt only once
                byte[] encrypted = encryptionService.encrypt(
                        plaintext, key, aad
                );

                String chunkHash =
                        HashUtils.sha256(encrypted);

                // Select primary and replica nodes
                List<StorageNode> selectedNodes;

                if (replicationFactor == 1) {

                    selectedNodes = List.of(
                            allocator.selectNode(
                                    availableNodes, chunkIndex)
                    );

                } else {

                    selectedNodes = replicaAllocator.selectNodes(
                            availableNodes,
                            chunkIndex,
                            replicationFactor
                    );
                }

                String primaryNodeId =
                        selectedNodes.get(0).getNodeId();

                List<String> replicaNodeIds = new ArrayList<>();

                for (int i = 1; i < selectedNodes.size(); i++) {

                    replicaNodeIds.add(
                            selectedNodes.get(i).getNodeId()
                    );
                }

                ChunkMetadata metadata = new ChunkMetadata(
                        chunkIndex,
                        encrypted.length,
                        chunkHash,
                        primaryNodeId,
                        replicaNodeIds
                );

                // Store identical encrypted bytes on all selected nodes
                for (StorageNode node : selectedNodes) {

                    writtenCopies.add(
                            new ChunkWrite(node, chunkIndex)
                    );

                    node.storeChunk(
                            fileId,
                            chunkIndex,
                            encrypted,
                            encrypted.length
                    );
                }

                chunks.add(metadata);

                fileSize += bytesRead;

                chunkIndex++;
            }

            String fileHash =
                    HexFormat.of().formatHex(fileDigest.digest());

            return new ChunkingResult(
                    fileHash,
                    fileSize,
                    chunks
            );

        } catch (IOException |
                 GeneralSecurityException |
                 RuntimeException e) {

            // Rollback all attempted copies
            for (ChunkWrite copy : writtenCopies) {

                try {

                    copy.node().deleteChunk(fileId, copy.index());

                } catch (IOException | RuntimeException cleanupError) {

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

        // Include all data chunks
        List<ChunkMetadata> allChunks =
                new ArrayList<>(manifest.getChunks());

        // Include all parity chunks
        for (StripeMetadata stripe : manifest.getStripes()) {

            allChunks.addAll(stripe.parityChunks());
        }

        // Delete every physical copy
        for (ChunkMetadata chunk : allChunks) {

            for (String nodeId : chunk.getAllNodeIds()) {

                try {

                    StorageNode node =
                            registry.getNode(nodeId);

                    node.deleteChunk(
                            fileId,
                            chunk.getChunkIndex()
                    );

                } catch (IOException | IllegalArgumentException e) {

                    if (failure == null) {

                        failure = new IOException(
                                "Distributed deletion incomplete");
                    }

                    failure.addSuppressed(e);
                }
            }
        }

        if (failure != null) {
            throw failure;
        }
    }

    public void reconstructFileEncrypted(
            FileManifest manifest,
            NodeRegistry registry,
            OutputStream fos,
            SecretKey key
    ) throws IOException, GeneralSecurityException {

        EncryptionService encryption = new EncryptionService();

        FileMetaData metadata = manifest.getFileMetadata();

        String fileId = metadata.getFileId();

        long remaining = metadata.getFileSize();

        int expectedIndex = 0;

        for (ChunkMetadata chunk : manifest.getChunks()) {

            int index = chunk.getChunkIndex();

            if (index != expectedIndex++) {
                throw new IOException("Invalid chunk order");
            }

            byte[] encrypted = readWithErasureRecovery(
                    manifest,
                    chunk,
                    registry
            );

            // Recreate AAD
            byte[] aad = createChunkAAD(fileId, index);

            // Decrypt chunk
            byte[] plaintext = encryption.decrypt(
                    encrypted, key, aad
            );

            long expectedPlaintextSize = Math.min(
                    metadata.getChunkSize(), remaining
            );

            if (plaintext.length != expectedPlaintextSize) {

                throw new IOException(
                        "Plaintext size mismatch: " + index);
            }

            // Write decrypted bytes to supplied stream
            fos.write(plaintext);

            remaining -= plaintext.length;
        }

        if (remaining != 0) {
            throw new IOException("Incomplete file reconstruction");
        }
    }
    public void reconstructFileEncrypted(
            FileManifest manifest,
            NodeRegistry registry,
            Path destination,
            SecretKey key
    ) throws IOException, GeneralSecurityException {

        try (OutputStream fos =
                     Files.newOutputStream(destination)) {

            reconstructFileEncrypted(
                    manifest, registry, fos, key
            );
        }
    }
    private byte[] readVerifiedEncryptedChunk(
            String fileId,
            ChunkMetadata chunk,
            NodeRegistry registry
    ) throws IOException, NoSuchAlgorithmException {

        int index = chunk.getChunkIndex();

        int expectedSize = chunk.getChunkSize();

        if (expectedSize <= 28 ||
                expectedSize > 4 * 1024 * 1024) {

            throw new IOException("Invalid encrypted chunk size");
        }

        IOException failure = new IOException(
                "All copies unavailable or corrupted for chunk " + index
        );

        // Try primary first, followed by replicas
        for (String nodeId : chunk.getAllNodeIds()) {

            try {

                StorageNode node = registry.getNode(nodeId);

                byte[] encrypted;

                try (InputStream fis =
                             node.openChunk(fileId, index)) {

                    encrypted = fis.readNBytes(expectedSize + 1);
                }

                // Verify chunk size
                if (encrypted.length != expectedSize) {

                    throw new IOException(
                            "Chunk size mismatch on " + nodeId);
                }

                // Verify chunk hash
                String actualHash = HashUtils.sha256(encrypted);

                if (!actualHash.equalsIgnoreCase(chunk.getChunkHash())) {

                    throw new IOException(
                            "Chunk hash mismatch on " + nodeId);
                }

                // Valid copy found
                return encrypted;

            } catch (IOException | IllegalArgumentException e) {

                failure.addSuppressed(e);

                if (Thread.currentThread().isInterrupted()) {
                    throw failure;
                }

                // Try the next replica
            }
        }

        // No healthy copies available
        throw failure;
    }
    public List<StripeMetadata> createErasureStripes(
            String fileId,
            List<ChunkMetadata> chunks,
            List<StorageNode> nodes,
            NodeRegistry registry,
            int parityCount
    ) throws IOException, NoSuchAlgorithmException {

        if (parityCount < 1 || parityCount > 2 ||
                nodes.size() < 2 + parityCount) {

            throw new IllegalArgumentException(
                    "Not enough nodes for erasure coding");
        }

        List<StripeMetadata> stripes = new ArrayList<>();

        record ParityWrite(StorageNode node, int index) {}

        List<ParityWrite> written = new ArrayList<>();

        try {

            // Process two data chunks per stripe
            for (int start = 0; start < chunks.size(); start += 2) {

                int stripeIndex = stripes.size();

                ChunkMetadata first = chunks.get(start);

                ChunkMetadata second =
                        start + 1 < chunks.size()
                                ? chunks.get(start + 1)
                                : null;

                // Retrieve encrypted data chunks
                byte[] a = readVerifiedEncryptedChunk(
                        fileId, first, registry);

                byte[] b = second != null
                        ? readVerifiedEncryptedChunk(
                        fileId, second, registry)
                        : new byte[0];

                // Generate Reed-Solomon parity
                byte[][] encoded = ReedSolomonCodec.encode(
                        a, b, parityCount
                );

                List<Integer> dataIndices = new ArrayList<>();

                Set<String> usedNodes = new HashSet<>();

                dataIndices.add(first.getChunkIndex());

                usedNodes.add(first.getNodeId());

                if (second != null) {

                    dataIndices.add(second.getChunkIndex());

                    if (!usedNodes.add(second.getNodeId())) {

                        throw new IOException(
                                "Data shards share the same node");
                    }
                }

                List<ChunkMetadata> parityMetadata =
                        new ArrayList<>();

                // Store parity shards
                for (int i = 0; i < parityCount; i++) {

                    StorageNode parityNode = null;

                    // Select a different storage node
                    for (StorageNode node : nodes) {

                        if (usedNodes.add(node.getNodeId())) {

                            parityNode = node;

                            break;
                        }
                    }

                    if (parityNode == null) {

                        throw new IOException(
                                "No distinct parity node available");
                    }

                    int parityIndex =
                            1_000_000 + stripeIndex * 2 + i;

                    byte[] parity = encoded[2 + i];

                    ChunkMetadata metadata = new ChunkMetadata(
                            parityIndex,
                            parity.length,
                            HashUtils.sha256(parity),
                            parityNode.getNodeId()
                    );

                    written.add(
                            new ParityWrite(parityNode, parityIndex)
                    );

                    parityNode.storeChunk(
                            fileId,
                            parityIndex,
                            parity,
                            parity.length
                    );

                    parityMetadata.add(metadata);
                }

                // Save stripe information
                stripes.add(new StripeMetadata(
                        stripeIndex,
                        dataIndices,
                        parityMetadata
                ));
            }

            return List.copyOf(stripes);

        } catch (IOException |
                 NoSuchAlgorithmException |
                 RuntimeException e) {

            // Rollback attempted parity writes
            for (ParityWrite copy : written) {

                try {

                    copy.node().deleteChunk(
                            fileId, copy.index()
                    );

                } catch (IOException | RuntimeException cleanup) {

                    e.addSuppressed(cleanup);
                }
            }

            throw e;
        }
    }
    private byte[] readWithErasureRecovery(
            FileManifest manifest,
            ChunkMetadata target,
            NodeRegistry registry
    ) throws IOException, NoSuchAlgorithmException {

        String fileId =
                manifest.getFileMetadata().getFileId();

        try {

            // Try normal read and replica fallback
            return readVerifiedEncryptedChunk(
                    fileId, target, registry);

        } catch (IOException originalError) {

            if (Thread.currentThread().isInterrupted()) {
                throw originalError;
            }

            StripeMetadata stripe = null;

            // Find the stripe containing the missing chunk
            for (StripeMetadata item : manifest.getStripes()) {

                if (item.dataChunkIndices()
                        .contains(target.getChunkIndex())) {

                    stripe = item;

                    break;
                }
            }

            if (stripe == null) {
                throw originalError;
            }

            int shardSize =
                    stripe.parityChunks().get(0).getChunkSize();

            byte[][] shards =
                    new byte[2 + stripe.parityShardCount()][];

            int targetPosition = stripe.dataChunkIndices()
                    .indexOf(target.getChunkIndex());

            // Retrieve surviving data shards
            for (int i = 0; i < stripe.dataShardCount(); i++) {

                if (i == targetPosition) {
                    continue;
                }

                ChunkMetadata data = manifest.getChunks().get(
                        stripe.dataChunkIndices().get(i)
                );

                try {

                    byte[] bytes = readVerifiedEncryptedChunk(
                            fileId, data, registry);

                    shards[i] = Arrays.copyOf(bytes, shardSize);

                } catch (IOException e) {

                    originalError.addSuppressed(e);

                    if (Thread.currentThread().isInterrupted()) {
                        throw originalError;
                    }
                }
            }

            // Handle a stripe with only one actual data chunk
            if (stripe.dataShardCount() == 1) {

                shards[1] = new byte[shardSize];
            }

            // Retrieve surviving parity shards
            for (int i = 0; i < stripe.parityShardCount(); i++) {

                try {

                    shards[2 + i] = readVerifiedEncryptedChunk(
                            fileId,
                            stripe.parityChunks().get(i),
                            registry
                    );

                } catch (IOException e) {

                    originalError.addSuppressed(e);

                    if (Thread.currentThread().isInterrupted()) {
                        throw originalError;
                    }
                }
            }

            byte[][] recovered;

            try {

                // Recover missing shards
                recovered = ReedSolomonCodec.recover(shards);

            } catch (IllegalArgumentException e) {

                originalError.addSuppressed(e);

                throw originalError;
            }

            // Remove padding from recovered ciphertext
            byte[] restored = Arrays.copyOf(
                    recovered[targetPosition],
                    target.getChunkSize()
            );

            // Verify recovered hash
            if (!HashUtils.sha256(restored)
                    .equalsIgnoreCase(target.getChunkHash())) {

                throw new IOException(
                        "Recovered chunk failed integrity verification");
            }

            return restored;
        }
    }

}

