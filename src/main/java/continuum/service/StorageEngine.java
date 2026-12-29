package continuum.service;
import continuum.model.NodeCapacity;
import continuum.model.FileMetaData;
import continuum.model.FileManifest;
import continuum.model.ChunkMetadata;
import continuum.model.ChunkingResult;
import continuum.model.ChunkVerificationResult;
import continuum.model.IntegrityReport;
import continuum.model.StripeMetadata;
import continuum.model.StorageHealthStatus;
import continuum.model.ShardHealth;
import continuum.util.HashUtils;
import continuum.model.RepairReport;
import continuum.node.NodeHealthMonitor;
import continuum.node.NodeHealthStatus;
import continuum.node.StorageNode;
import continuum.node.NodeRegistry;
import continuum.model.ProtectionPolicy;
import continuum.model.ProtectionPlan;
import continuum.model.StorageStrategy;
import continuum.allocation.CapacityAwareAllocator;
import continuum.allocation.NodeAllocator;
import continuum.allocation.RoundRobinAllocator;

import javax.crypto.SecretKey;

import java.io.IOException;
import java.io.OutputStream;

import java.nio.file.Files;
import java.nio.file.Path;

import java.security.GeneralSecurityException;
import java.security.NoSuchAlgorithmException;
import java.security.DigestOutputStream;
import java.security.MessageDigest;

import java.time.Instant;

import java.util.List;
import java.util.ArrayList;
import java.util.UUID;
import java.util.HexFormat;
import java.util.Map;
import java.util.HashMap;
import java.util.Objects;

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
    private final RepairHistory repairHistory =
            new RepairHistory();
    private final NodeRegistry nodeRegistry;
    private final NodeAllocator allocator;

    private final ReentrantReadWriteLock storageLock =
            new ReentrantReadWriteLock();

    private final Lock readLock = storageLock.readLock();

    private final Lock writeLock = storageLock.writeLock();

    // V1/V2 compatible constructor
    public StorageEngine(
            Path storageRoot,
            int chunkSize
    ) throws IOException {

        this(
                storageRoot,
                chunkSize,
                new NodeRegistry(),
                new RoundRobinAllocator()
        );
    }

    // Distributed storage constructor
    public StorageEngine(
            Path storageRoot,
            int chunkSize,
            NodeRegistry nodeRegistry,
            NodeAllocator allocator
    ) throws IOException {

        this.chunkSize = chunkSize;

        this.nodeRegistry =
                Objects.requireNonNull(nodeRegistry);

        this.allocator =
                Objects.requireNonNull(allocator);

        this.chunkManager = new ChunkManager(
                storageRoot.resolve("chunks"),
                chunkSize
        );

        this.metadataManager = new MetadataManager(
                storageRoot.resolve("metadata")
        );
    }

    // ==================================================
    // LOCAL STORAGE UPLOAD
    // ==================================================

    public FileMetaData upload(Path source)
            throws IOException, NoSuchAlgorithmException {

        writeLock.lock();

        try {

            if (!Files.isRegularFile(source)) {

                throw new IOException(
                        "Invalid source file: " + source);
            }

            String fileId = UUID.randomUUID().toString();

            String fileName =
                    source.getFileName().toString();

            try {

                ChunkingResult result =
                        chunkManager.splitFile(source, fileId);

                for (ChunkMetadata chunk : result.chunks()) {

                    System.out.println(
                            "Chunk index: " + chunk.getChunkIndex());

                    System.out.println(
                            "Chunk size: " + chunk.getChunkSize());

                    System.out.println(
                            "Chunk hash: " + chunk.getChunkHash());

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

    // ==================================================
    // V1/V2/V3 DOWNLOAD
    // ==================================================

    public void download(
            String fileId,
            Path destination
    ) throws IOException, NoSuchAlgorithmException {

        readLock.lock();

        try {

            validateFileId(fileId);

            FileMetaData metadata =
                    metadataManager.loadMetadata(fileId);

            if (!fileId.equals(metadata.getFileId())) {

                throw new IOException("File ID mismatch");
            }

            String version =
                    metadataManager.getMetadataVersion(fileId);

            if (version.equals("4")) {

                throw new IOException(
                        "Use downloadEncrypted for V4 files");
            }

            if (Files.exists(destination)) {

                throw new IOException(
                        "Destination already exists");
            }

            Path parent =
                    destination.toAbsolutePath().getParent();

            Files.createDirectories(parent);

            Path temporary = Files.createTempFile(
                    parent,
                    "continuum-",
                    ".tmp"
            );

            try {

                if (version.equals("3")) {

                    FileManifest manifest =
                            metadataManager.loadManifest(fileId);

                    chunkManager.reconstructFileDistributed(
                            manifest,
                            nodeRegistry,
                            temporary
                    );

                } else if (version.equals("1") ||
                        version.equals("2")) {

                    chunkManager.reconstructFile(
                            fileId,
                            metadata.getTotalChunks(),
                            temporary
                    );

                } else {

                    throw new IOException(
                            "Unsupported metadata version: " + version);
                }

                String recoveredHash =
                        HashUtils.sha256(temporary);

                if (!metadata.getFileHash()
                        .equalsIgnoreCase(recoveredHash)) {

                    throw new IOException(
                            "File integrity verification failed");
                }

                Files.move(temporary, destination);

            } finally {

                Files.deleteIfExists(temporary);
            }

        } finally {

            readLock.unlock();
        }
    }

    // ==================================================
    // LIST FILES
    // ==================================================

    public List<FileMetaData> listFiles()
            throws IOException {

        readLock.lock();

        try {

            return metadataManager.listMetadata();

        } finally {

            readLock.unlock();
        }
    }

    // ==================================================
    // V1/V2/V3 DELETE
    // ==================================================

    public void delete(String fileId)
            throws IOException {

        writeLock.lock();

        try {

            validateFileId(fileId);

            FileMetaData metadata =
                    metadataManager.loadMetadata(fileId);

            if (!fileId.equals(metadata.getFileId())) {

                throw new IOException("File ID mismatch");
            }

            String version =
                    metadataManager.getMetadataVersion(fileId);

            if (version.equals("4")) {

                throw new IOException(
                        "Use deleteEncrypted for V4 files");
            }

            if (version.equals("3")) {

                FileManifest manifest =
                        metadataManager.loadManifest(fileId);

                if (!fileId.equals(
                        manifest.getFileMetadata().getFileId())) {

                    throw new IOException("File ID mismatch");
                }

                chunkManager.deleteDistributedChunks(
                        manifest,
                        nodeRegistry
                );

            } else if (version.equals("1") ||
                    version.equals("2")) {

                chunkManager.deleteChunks(fileId);

            } else {

                throw new IOException(
                        "Unsupported metadata version: " + version);
            }

            metadataManager.deleteMetadata(fileId);

        } finally {

            writeLock.unlock();
        }
    }

    // ==================================================
    // V1/V2/V3 WHOLE-FILE VERIFICATION
    // ==================================================

    public boolean verify(String fileId)
            throws IOException, NoSuchAlgorithmException {

        readLock.lock();

        try {

            validateFileId(fileId);

            FileMetaData metadata =
                    metadataManager.loadMetadata(fileId);

            if (!fileId.equals(metadata.getFileId())) {

                throw new IOException("File ID mismatch");
            }

            String version =
                    metadataManager.getMetadataVersion(fileId);

            if (version.equals("4")) {

                throw new IOException(
                        "Use verifyEncrypted for V4 files");
            }

            String actualHash;

            if (version.equals("3")) {

                FileManifest manifest =
                        metadataManager.loadManifest(fileId);

                if (!fileId.equals(
                        manifest.getFileMetadata().getFileId())) {

                    throw new IOException("File ID mismatch");
                }

                actualHash =
                        chunkManager.calculateFileHashDistributed(
                                manifest,
                                nodeRegistry
                        );

            } else if (version.equals("1") ||
                    version.equals("2")) {

                actualHash =
                        chunkManager.calculateFileHash(
                                fileId,
                                metadata.getTotalChunks()
                        );

            } else {

                throw new IOException(
                        "Unsupported metadata version: " + version);
            }

            return metadata.getFileHash()
                    .equalsIgnoreCase(actualHash);

        } finally {

            readLock.unlock();
        }
    }

    // ==================================================
    // UUID VALIDATION
    // ==================================================

    private void validateFileId(String fileId) {

        if (fileId == null) {

            throw new IllegalArgumentException(
                    "File ID is required");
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

    // ==================================================
    // CHUNK VERIFICATION HELPER
    // ==================================================

    private ChunkVerificationResult verifyStoredChunk(
            String fileId,
            ChunkMetadata chunk) {

        if (ChunkMetadata.LEGACY_NODE_ID.equals(
                chunk.getNodeId())) {

            return chunkManager.verifyChunkDetailed(
                    fileId, chunk
            );
        }

        return chunkManager.verifyChunkDistributed(
                fileId,
                chunk,
                nodeRegistry
        );
    }

    // ==================================================
    // SEQUENTIAL VERIFICATION
    // ==================================================

    public IntegrityReport verifyFileDetailed(String fileId)
            throws IOException {

        readLock.lock();

        try {

            validateFileId(fileId);

            FileManifest manifest =
                    metadataManager.loadManifest(fileId);

            if (!fileId.equals(
                    manifest.getFileMetadata().getFileId())) {

                throw new IOException("File ID mismatch");
            }

            List<ChunkVerificationResult> results =
                    new ArrayList<>();

            for (ChunkMetadata chunk : manifest.getChunks()) {

                results.add(
                        verifyStoredChunk(fileId, chunk)
                );
            }

            return new IntegrityReport(fileId, results);

        } finally {

            readLock.unlock();
        }
    }

    // ==================================================
    // PARALLEL VERIFICATION
    // ==================================================

    public IntegrityReport verifyFileParallel(
            String fileId,
            int threadCount
    ) throws IOException {

        readLock.lock();

        try {

            validateFileId(fileId);

            if (threadCount <= 0) {

                throw new IllegalArgumentException(
                        "Thread count must be positive");
            }

            FileManifest manifest =
                    metadataManager.loadManifest(fileId);

            if (!fileId.equals(
                    manifest.getFileMetadata().getFileId())) {

                throw new IOException("File ID mismatch");
            }

            List<Future<ChunkVerificationResult>> futures =
                    new ArrayList<>();

            List<ChunkVerificationResult> results =
                    new ArrayList<>();

            try (ExecutorService executor =
                         Executors.newFixedThreadPool(threadCount)) {

                try {

                    for (ChunkMetadata chunk :
                            manifest.getChunks()) {

                        Future<ChunkVerificationResult> future =
                                executor.submit(
                                        () -> verifyStoredChunk(
                                                fileId, chunk)
                                );

                        futures.add(future);
                    }

                    for (Future<ChunkVerificationResult> future :
                            futures) {

                        results.add(future.get());
                    }

                    return new IntegrityReport(
                            fileId, results);

                } catch (InterruptedException e) {

                    Thread.currentThread().interrupt();

                    throw new IOException(
                            "Verification interrupted", e);

                } catch (ExecutionException e) {

                    throw new IOException(
                            "Verification task failed",
                            e.getCause());

                } finally {

                    executor.shutdownNow();
                }
            }

        } finally {

            readLock.unlock();
        }
    }

    public IntegrityReport verifyFileParallel(String fileId)
            throws IOException {

        return verifyFileParallel(
                fileId, DEFAULT_THREAD_COUNT);
    }

    // ==================================================
    // V1 TO V2 METADATA MIGRATION
    // ==================================================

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
                        "Unsupported metadata version: " + version);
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

    // ==================================================
    // V3 DISTRIBUTED UPLOAD
    // ==================================================

    public FileMetaData uploadDistributed(Path source)
            throws IOException, NoSuchAlgorithmException {

        return uploadDistributed(source, null);
    }

    public FileMetaData uploadDistributed(
            Path source,
            NodeHealthMonitor monitor
    ) throws IOException, NoSuchAlgorithmException {

        writeLock.lock();

        try {

            if (!Files.isRegularFile(source)) {

                throw new IOException(
                        "Invalid source file: " + source);
            }

            String fileId =
                    UUID.randomUUID().toString();

            String fileName =
                    source.getFileName().toString();

            // Select available nodes
            List<StorageNode> nodes =
                    nodeRegistry.getAllNodes()
                            .stream()
                            .filter(node ->
                                    !ChunkMetadata.LEGACY_NODE_ID
                                            .equals(node.getNodeId()))
                            .filter(node ->
                                    monitor == null ||
                                            monitor.getStatus(node.getNodeId())
                                                    == NodeHealthStatus.UP)
                            .toList();

            if (nodes.isEmpty()) {

                throw new IOException(
                        "No available storage nodes");
            }

            Map<String, StorageNode> nodeMap =
                    new HashMap<>();

            for (StorageNode node : nodes) {

                nodeMap.put(
                        node.getNodeId(), node);
            }

            ChunkingResult result =
                    chunkManager.splitFileDistributed(
                            source,
                            fileId,
                            nodes,
                            allocator
                    );

            try {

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

                metadataManager.saveDistributedManifest(
                        manifest);

                return metadata;

            } catch (IOException | RuntimeException e) {

                try {

                    metadataManager.deleteMetadata(fileId);

                } catch (IOException cleanupError) {

                    e.addSuppressed(cleanupError);
                }

                for (ChunkMetadata chunk : result.chunks()) {

                    try {

                        StorageNode node =
                                nodeMap.get(chunk.getNodeId());

                        node.deleteChunk(
                                fileId,
                                chunk.getChunkIndex()
                        );

                    } catch (IOException |
                             RuntimeException cleanupError) {

                        e.addSuppressed(cleanupError);
                    }
                }

                throw e;
            }

        } finally {

            writeLock.unlock();
        }
    }

    // ==================================================
    // V4 NORMAL ENCRYPTED UPLOAD
    // ==================================================

    private FileMetaData uploadProtected(
            Path source,
            KeyManager keyManager,
            int replicationFactor,
            int parityCount
    ) throws IOException, GeneralSecurityException {

        return uploadProtected(
                source,
                keyManager,
                replicationFactor,
                parityCount,
                null
        );
    }

    // ==================================================
    // V4 REPLICATED ENCRYPTED UPLOAD
    // ==================================================
    public FileMetaData uploadEncrypted(
            Path source,
            KeyManager keyManager
    ) throws IOException, GeneralSecurityException {

        return uploadEncrypted(
                source,
                keyManager,
                1
        );
    }
    public FileMetaData uploadEncrypted(
            Path source,
            KeyManager keyManager,
            int replicationFactor
    ) throws IOException, GeneralSecurityException {

        return uploadProtected(
                source,
                keyManager,
                replicationFactor,
                0
        );
    }

    // ==================================================
    // V4 ERASURE-CODED UPLOAD
    // ==================================================

    public FileMetaData uploadErasureCoded(
            Path source,
            KeyManager keyManager,
            int parityCount
    ) throws IOException, GeneralSecurityException {

        if (parityCount < 1 || parityCount > 2) {

            throw new IllegalArgumentException(
                    "Parity count must be 1 or 2");
        }

        return uploadProtected(
                source,
                keyManager,
                1,
                parityCount
        );
    }

    // ==================================================
    // V4 COMMON PROTECTED UPLOAD
    // ==================================================

    private FileMetaData uploadProtected(
            Path source,
            KeyManager keyManager,
            int replicationFactor,
            int parityCount,
            List<StorageNode> selectedNodes
    ) throws IOException, GeneralSecurityException {

        writeLock.lock();

        try {

            Objects.requireNonNull(keyManager);

            if (!Files.isRegularFile(source)) {

                throw new IOException(
                        "Invalid source file: " + source);
            }

            List<StorageNode> nodes;

            if (selectedNodes != null) {

                nodes = List.copyOf(selectedNodes);

            } else {

                nodes = nodeRegistry.getAllNodes()
                        .stream()
                        .filter(node ->
                                !ChunkMetadata.LEGACY_NODE_ID
                                        .equals(node.getNodeId()))
                        .toList();
            }

            if (nodes.isEmpty()) {

                throw new IOException(
                        "No storage nodes available");
            }

            if (replicationFactor <= 0 ||
                    replicationFactor > nodes.size()) {

                throw new IllegalArgumentException(
                        "Invalid replication factor");
            }

            if (parityCount < 0 || parityCount > 2) {

                throw new IllegalArgumentException(
                        "Invalid parity count");
            }

            if (parityCount > 0 &&
                    (replicationFactor != 1 ||
                            nodes.size() < 2 + parityCount)) {

                throw new IOException(
                        "Insufficient nodes for erasure coding");
            }

            String fileId =
                    UUID.randomUUID().toString();

            String fileName =
                    source.getFileName().toString();

            EncryptionService encryption =
                    new EncryptionService();

            SecretKey key =
                    encryption.generateKey();

            Map<String, StorageNode> nodeMap =
                    new HashMap<>();

            for (StorageNode node : nodes) {

                nodeMap.put(node.getNodeId(), node);
            }

            ChunkingResult result = null;

            List<StripeMetadata> stripes = List.of();

            boolean keySaved = false;

            try {

                // Persist encryption key
                keyManager.saveKey(fileId, key);

                keySaved = true;

                // Encrypt and distribute data chunks
                result = chunkManager.splitFileEncrypted(
                        source,
                        fileId,
                        nodes,
                        parityCount > 0
                                ? new RoundRobinAllocator()
                                : allocator,
                        key,
                        replicationFactor
                );

                // Generate and distribute parity
                if (parityCount > 0) {

                    stripes =
                            chunkManager.createErasureStripes(
                                    fileId,
                                    result.chunks(),
                                    nodes,
                                    nodeRegistry,
                                    parityCount
                            );
                }

                int plaintextChunkSize = Math.min(
                        chunkSize,
                        (4 * 1024 * 1024) - 28
                );

                // Create file metadata
                FileMetaData metadata = new FileMetaData(
                        fileId,
                        fileName,
                        result.fileSize(),
                        plaintextChunkSize,
                        result.totalChunks(),
                        result.fileHash(),
                        Instant.now()
                );

                // Create manifest with optional stripes
                FileManifest manifest = new FileManifest(
                        metadata,
                        result.chunks(),
                        stripes
                );

                // Persist metadata
                metadataManager.saveEncryptedManifest(
                        manifest);

                return metadata;

            } catch (IOException |
                     GeneralSecurityException |
                     RuntimeException e) {

                // Remove incomplete metadata
                try {

                    metadataManager.deleteMetadata(fileId);

                } catch (IOException cleanupError) {

                    e.addSuppressed(cleanupError);

                    // Preserve data and key if metadata
                    // could not be removed.
                    throw e;
                }

                // Rollback data, replicas and parity
                if (result != null) {

                    List<ChunkMetadata> cleanupChunks =
                            new ArrayList<>(result.chunks());

                    for (StripeMetadata stripe : stripes) {

                        cleanupChunks.addAll(
                                stripe.parityChunks());
                    }

                    for (ChunkMetadata chunk : cleanupChunks) {

                        for (String nodeId :
                                chunk.getAllNodeIds()) {

                            try {

                                StorageNode node =
                                        nodeMap.get(nodeId);

                                if (node == null) {

                                    throw new IOException(
                                            "Rollback node unavailable: "
                                                    + nodeId);
                                }

                                node.deleteChunk(
                                        fileId,
                                        chunk.getChunkIndex()
                                );

                            } catch (IOException |
                                     RuntimeException cleanupError) {

                                e.addSuppressed(cleanupError);
                            }
                        }
                    }
                }

                // Remove unused encryption key
                if (keySaved) {

                    try {

                        keyManager.deleteKey(fileId);

                    } catch (IOException |
                             GeneralSecurityException cleanupError) {

                        e.addSuppressed(cleanupError);
                    }
                }

                throw e;
            }

        } finally {

            writeLock.unlock();
        }
    }

    // ==================================================
    // V4 ENCRYPTED DOWNLOAD
    // ==================================================

    public void downloadEncrypted(
            String fileId,
            Path destination,
            KeyManager keyManager
    ) throws IOException, GeneralSecurityException {

        readLock.lock();

        try {

            validateFileId(fileId);

            String version =
                    metadataManager.getMetadataVersion(fileId);

            if (!version.equals("4")) {

                throw new IOException(
                        "File does not use V4 encryption");
            }

            FileManifest manifest =
                    metadataManager.loadManifest(fileId);

            if (!fileId.equals(
                    manifest.getFileMetadata().getFileId())) {

                throw new IOException(
                        "Manifest file ID mismatch");
            }

            if (Files.exists(destination)) {

                throw new IOException(
                        "Destination already exists");
            }

            SecretKey key = keyManager.getKey(fileId);

            Path parent =
                    destination.toAbsolutePath().getParent();

            Files.createDirectories(parent);

            Path temporary = Files.createTempFile(
                    parent,
                    "continuum-decrypt-",
                    ".tmp"
            );

            try {

                // Supports replicas and erasure recovery
                chunkManager.reconstructFileEncrypted(
                        manifest,
                        nodeRegistry,
                        temporary,
                        key
                );

                String actualHash =
                        HashUtils.sha256(temporary);

                String expectedHash =
                        manifest.getFileMetadata().getFileHash();

                if (!expectedHash.equalsIgnoreCase(actualHash)) {

                    throw new IOException(
                            "Recovered file integrity check failed");
                }

                Files.move(temporary, destination);

            } finally {

                Files.deleteIfExists(temporary);
            }

        } finally {

            readLock.unlock();
        }
    }

    // ==================================================
    // V4 ENCRYPTED VERIFICATION
    // ==================================================

    public boolean verifyEncrypted(
            String fileId,
            KeyManager keyManager
    ) throws IOException, GeneralSecurityException {

        readLock.lock();

        try {

            validateFileId(fileId);

            if (!metadataManager
                    .getMetadataVersion(fileId).equals("4")) {

                throw new IOException(
                        "Not a V4 encrypted file");
            }

            FileManifest manifest =
                    metadataManager.loadManifest(fileId);

            if (!fileId.equals(
                    manifest.getFileMetadata().getFileId())) {

                throw new IOException(
                        "Manifest file ID mismatch");
            }

            SecretKey key = keyManager.getKey(fileId);

            MessageDigest digest =
                    MessageDigest.getInstance("SHA-256");

            try (DigestOutputStream output =
                         new DigestOutputStream(
                                 OutputStream.nullOutputStream(),
                                 digest
                         )) {

                chunkManager.reconstructFileEncrypted(
                        manifest,
                        nodeRegistry,
                        output,
                        key
                );
            }

            String actualHash =
                    HexFormat.of().formatHex(digest.digest());

            return manifest.getFileMetadata()
                    .getFileHash()
                    .equalsIgnoreCase(actualHash);

        } finally {

            readLock.unlock();
        }
    }

    // ==================================================
    // V4 ENCRYPTED DELETION
    // ==================================================

    public void deleteEncrypted(
            String fileId,
            KeyManager keyManager
    ) throws IOException, GeneralSecurityException {

        writeLock.lock();

        try {

            validateFileId(fileId);

            if (!metadataManager
                    .getMetadataVersion(fileId).equals("4")) {

                throw new IOException(
                        "Not a V4 encrypted file");
            }

            FileManifest manifest =
                    metadataManager.loadManifest(fileId);

            if (!fileId.equals(
                    manifest.getFileMetadata().getFileId())) {

                throw new IOException(
                        "Manifest file ID mismatch");
            }

            // Delete primary, replica and parity chunks
            chunkManager.deleteDistributedChunks(
                    manifest,
                    nodeRegistry
            );

            // Delete metadata
            metadataManager.deleteMetadata(fileId);

            // Delete encryption key
            keyManager.deleteKey(fileId);

        } finally {

            writeLock.unlock();
        }
    }
    public StorageHealthStatus inspectFileHealth(
            String fileId
    ) throws IOException {

        readLock.lock();

        try {

            validateFileId(fileId);

            if (!metadataManager.getMetadataVersion(fileId)
                    .equals("4")) {

                throw new IOException(
                        "Health inspection requires V4 metadata");
            }

            FileManifest manifest =
                    metadataManager.loadManifest(fileId);

            if (!fileId.equals(
                    manifest.getFileMetadata().getFileId())) {

                throw new IOException(
                        "Manifest file ID mismatch");
            }

            StorageHealthScanner scanner =
                    new StorageHealthScanner(nodeRegistry);

            FileHealthAnalyzer analyzer =
                    new FileHealthAnalyzer();

            List<ShardHealth> results =
                    scanner.scan(manifest);

            return analyzer.analyze(manifest, results);

        } finally {

            readLock.unlock();
        }
    }
    public int repairFile(String fileId)
            throws IOException, NoSuchAlgorithmException {

        writeLock.lock();

        try {

            validateFileId(fileId);

            StorageHealthStatus before =
                    StorageHealthStatus.UNKNOWN;

            StorageHealthStatus after =
                    StorageHealthStatus.UNKNOWN;

            int repairedCount = -1;

            try {

                if (!metadataManager.getMetadataVersion(fileId)
                        .equals("4")) {

                    throw new IOException(
                            "Repair requires V4 metadata");
                }

                FileManifest manifest =
                        metadataManager.loadManifest(fileId);

                if (!fileId.equals(
                        manifest.getFileMetadata().getFileId())) {

                    throw new IOException(
                            "Manifest file ID mismatch");
                }

                StorageHealthScanner scanner =
                        new StorageHealthScanner(nodeRegistry);

                FileHealthAnalyzer analyzer =
                        new FileHealthAnalyzer();

                // Inspect health before repair
                before = analyzer.analyze(
                        manifest,
                        scanner.scan(manifest)
                );

                if (before == StorageHealthStatus.HEALTHY) {

                    return 0;
                }

                if (before == StorageHealthStatus.UNRECOVERABLE) {

                    after = before;

                    throw new IOException(
                            "File cannot be recovered");
                }

                if (before == StorageHealthStatus.UNKNOWN) {

                    throw new IOException(
                            "File health is unknown");
                }

                // Select appropriate repair strategy
                if (manifest.getStripes().isEmpty()) {

                    ReplicaRepairService service =
                            new ReplicaRepairService(nodeRegistry);

                    repairedCount = service.repair(manifest);

                } else {

                    ErasureRepairService service =
                            new ErasureRepairService(nodeRegistry);

                    repairedCount = service.repair(manifest);
                }

                // Verify health after repair
                after = analyzer.analyze(
                        manifest,
                        scanner.scan(manifest)
                );

                if (after != StorageHealthStatus.HEALTHY) {

                    throw new IOException(
                            "Repair incomplete: " + after);
                }

                // Record successful repair
                repairHistory.addReport(
                        new RepairReport(
                                fileId,
                                Instant.now(),
                                before,
                                after,
                                repairedCount,
                                true,
                                "Repair completed successfully"
                        )
                );

                return repairedCount;

            } catch (IOException |
                     NoSuchAlgorithmException |
                     RuntimeException e) {

                // Record failed repair
                repairHistory.addReport(
                        new RepairReport(
                                fileId,
                                Instant.now(),
                                before,
                                after,
                                repairedCount,
                                false,
                                e.toString()
                        )
                );

                throw e;
            }

        } finally {

            writeLock.unlock();
        }
    }
    public boolean isEncryptedFile(String fileId)
            throws IOException {

        readLock.lock();

        try {

            validateFileId(fileId);

            return metadataManager
                    .getMetadataVersion(fileId)
                    .equals("4");

        } finally {

            readLock.unlock();
        }
    }
    public List<RepairReport> getRepairReports() {

        return repairHistory.getReports();
    }

    public List<RepairReport> getRepairReportsByFile(
            String fileId) {

        validateFileId(fileId);

        return repairHistory.getReportsByFile(fileId);
    }

    public long getSuccessfulRepairCount() {

        return repairHistory.getSuccessfulRepairs();
    }

    public long getFailedRepairCount() {

        return repairHistory.getFailedRepairs();
    }
    // V6 - Adaptive upload
    public FileMetaData uploadAdaptive(
            Path source,
            KeyManager keyManager,
            ProtectionPolicy policy
    ) throws IOException, GeneralSecurityException {

        writeLock.lock();

        try {

            Objects.requireNonNull(keyManager);
            Objects.requireNonNull(policy);

            if (!Files.isRegularFile(source)) {

                throw new IOException("Invalid source file");
            }

            // Step 1: Resolve protection policy
            ProtectionPolicyResolver resolver =
                    new ProtectionPolicyResolver();

            ProtectionPlan plan = resolver.resolve(policy);

            // Step 2: Calculate file size
            long fileSize = Files.size(source);

            if (fileSize == 0) {
                throw new IOException("Empty file");
            }

            // Step 3: Calculate encrypted storage requirements
            int plaintextChunkSize = Math.min(
                    chunkSize,
                    (4 * 1024 * 1024) - 28
            );

            long totalChunks =
                    1 + (fileSize - 1) / plaintextChunkSize;

            long requiredBytes;

            if (plan.strategy() == StorageStrategy.REPLICATION) {

                requiredBytes = Math.addExact(
                        fileSize,
                        Math.multiplyExact(totalChunks, 28L)
                );

            } else {

                long totalStripes =
                        (totalChunks + 1) / 2;

                // At most one shard per node per stripe
                requiredBytes = Math.multiplyExact(
                        totalStripes,
                        Math.min(fileSize, plaintextChunkSize) + 28L
                );
            }

            // Step 4: Retrieve registered nodes
            List<StorageNode> availableNodes =
                    nodeRegistry.getAllNodes()
                            .stream()
                            .filter(node ->
                                    !ChunkMetadata.LEGACY_NODE_ID
                                            .equals(node.getNodeId()))
                            .toList();

            // Step 5: Select capacity-aware nodes
            CapacityAwareAllocator capacityAllocator =
                    new CapacityAwareAllocator();

            List<StorageNode> selectedNodes =
                    capacityAllocator.selectNodes(
                            availableNodes,
                            plan.requiredNodes(),
                            requiredBytes
                    );

            System.out.println("\nADAPTIVE STORAGE PLAN");

            System.out.println("Policy: " + policy);

            System.out.println("Strategy: " +
                    plan.strategy());

            System.out.println("Required nodes: " +
                    plan.requiredNodes());

            System.out.println("Required bytes per node: " +
                    requiredBytes);

            for (StorageNode node : selectedNodes) {

                System.out.println(
                        "Selected: " + node.getNodeId());
            }

            // Step 6: Reuse existing encrypted upload
            return uploadProtected(
                    source,
                    keyManager,
                    plan.replicationFactor(),
                    plan.parityCount(),
                    selectedNodes
            );

        } finally {

            writeLock.unlock();
        }
    }
    // V6 - Safe shard relocation
    public boolean rebalanceShard(
            String fileId,
            int chunkIndex,
            String sourceNodeId,
            String destinationNodeId
    ) throws IOException, NoSuchAlgorithmException {

        writeLock.lock();

        try {

            validateFileId(fileId);

            if (!metadataManager.getMetadataVersion(fileId)
                    .equals("4")) {

                throw new IOException(
                        "Rebalancing requires V4 metadata");
            }

            FileManifest manifest =
                    metadataManager.loadManifest(fileId);

            if (!fileId.equals(
                    manifest.getFileMetadata().getFileId())) {

                throw new IOException(
                        "Manifest file ID mismatch");
            }

            RebalanceService service =
                    new RebalanceService(
                            nodeRegistry,
                            metadataManager
                    );

            return service.moveShard(
                    manifest,
                    chunkIndex,
                    sourceNodeId,
                    destinationNodeId
            );

        } finally {

            writeLock.unlock();
        }
    }
    // V6 - Automatic storage rebalancing
    public boolean rebalanceOnce()
            throws IOException, NoSuchAlgorithmException {

        writeLock.lock();

        try {

            List<NodeCapacity> capacities = new ArrayList<>();

            // Collect capacity information
            for (StorageNode node : nodeRegistry.getAllNodes()) {

                if (ChunkMetadata.LEGACY_NODE_ID
                        .equals(node.getNodeId())) {
                    continue;
                }

                try {

                    capacities.add(node.getCapacity());

                } catch (IOException e) {

                    System.out.println(
                            "Skipping unavailable node: " +
                                    node.getNodeId());
                }
            }

            RebalancePlanner planner = new RebalancePlanner();

            var result = planner.plan(capacities);

            if (result.isEmpty()) {

                System.out.println(
                        "No rebalancing required or possible");

                return false;
            }

            var plan = result.get();

            String sourceId = plan.sourceNodeId();

            String destinationId = plan.destinationNodeId();

            StorageNode destination =
                    nodeRegistry.getNode(destinationId);

            System.out.println("Rebalance source: " + sourceId);

            System.out.println(
                    "Rebalance destination: " + destinationId);

            // Examine stored files
            for (FileMetaData metadata :
                    metadataManager.listMetadata()) {

                String fileId = metadata.getFileId();

                if (!"4".equals(
                        metadataManager.getMetadataVersion(fileId))) {
                    continue;
                }

                FileManifest manifest =
                        metadataManager.loadManifest(fileId);

                List<ChunkMetadata> shards =
                        new ArrayList<>(manifest.getChunks());

                // Include parity shards
                for (var stripe : manifest.getStripes()) {

                    shards.addAll(stripe.parityChunks());
                }

                for (ChunkMetadata shard : shards) {

                    // Source must contain this shard
                    if (!shard.getAllNodeIds().contains(sourceId)) {
                        continue;
                    }

                    // Prevent duplicate copies
                    if (shard.getAllNodeIds()
                            .contains(destinationId)) {
                        continue;
                    }

                    // Prevent two shards from the same stripe
                    // being placed on one node
                    if (!isSafeDestination(
                            manifest,
                            shard.getChunkIndex(),
                            destinationId)) {

                        continue;
                    }

                    NodeCapacity capacity =
                            destination.getCapacity();

                    if (!capacity.canStore(shard.getChunkSize())) {
                        continue;
                    }

                    // Avoid creating another overloaded node
                    long remainingBytes =
                            capacity.availableBytes()
                                    - shard.getChunkSize();

                    double remainingPercentage =
                            remainingBytes * 100.0
                                    / capacity.totalBytes();

                    if (remainingPercentage < 20.0) {
                        continue;
                    }

                    // Skip occupied destinations
                    if (destination.chunkExists(
                            fileId,
                            shard.getChunkIndex())) {

                        continue;
                    }

                    boolean moved = rebalanceShard(
                            fileId,
                            shard.getChunkIndex(),
                            sourceId,
                            destinationId
                    );

                    if (moved) {

                        System.out.println(
                                "Automatically moved shard " +
                                        shard.getChunkIndex() +
                                        " from " + sourceId +
                                        " to " + destinationId);

                        return true;
                    }
                }
            }

            System.out.println("No eligible shard found");

            return false;

        } finally {

            writeLock.unlock();
        }
    }
    private boolean isSafeDestination(
            FileManifest manifest,
            int shardIndex,
            String destinationId) {

        for (var stripe : manifest.getStripes()) {

            boolean belongsToStripe =
                    stripe.dataChunkIndices().contains(shardIndex)
                            || stripe.parityChunks().stream()
                            .anyMatch(p ->
                                    p.getChunkIndex() == shardIndex);

            if (!belongsToStripe) {
                continue;
            }

            // Check data shard locations
            for (int index : stripe.dataChunkIndices()) {

                ChunkMetadata data =
                        manifest.getChunks().get(index);

                if (data.getAllNodeIds()
                        .contains(destinationId)) {

                    return false;
                }
            }

            // Check parity shard locations
            for (ChunkMetadata parity : stripe.parityChunks()) {

                if (parity.getAllNodeIds()
                        .contains(destinationId)) {

                    return false;
                }
            }
        }

        return true;
    }
}