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
import continuum.node.NodeHealthMonitor;
import continuum.node.NodeHealthStatus;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import continuum.node.StorageNode;
import continuum.node.NodeRegistry;
import continuum.allocation.NodeAllocator;
import continuum.allocation.RoundRobinAllocator;
import java.util.Map;
import java.util.HashMap;
import java.util.Objects;
public class StorageEngine {

    private static final int DEFAULT_THREAD_COUNT = 4;

    private final ChunkManager chunkManager;
    private final MetadataManager metadataManager;
    private final int chunkSize;
    private final NodeRegistry nodeRegistry;

    private final NodeAllocator allocator;
    private final ReentrantReadWriteLock storageLock = new ReentrantReadWriteLock();

    private final Lock readLock = storageLock.readLock();

    private final Lock writeLock = storageLock.writeLock();

    private ChunkVerificationResult verifyStoredChunk(
            String fileId,
            ChunkMetadata chunk) {

        if (ChunkMetadata.LEGACY_NODE_ID.equals(
                chunk.getNodeId())) {

            return chunkManager.verifyChunkDetailed(
                    fileId, chunk);
        }

        return chunkManager.verifyChunkDistributed(
                fileId, chunk, nodeRegistry);
    }

    // Existing V2-compatible constructor
    public StorageEngine(Path storageRoot, int chunkSize)
            throws IOException {

        this(
                storageRoot,
                chunkSize,
                new NodeRegistry(),
                new RoundRobinAllocator());
    }

    // V3 constructor
    public StorageEngine(
            Path storageRoot,
            int chunkSize,
            NodeRegistry nodeRegistry,
            NodeAllocator allocator) throws IOException {

        this.chunkSize = chunkSize;

        this.nodeRegistry = Objects.requireNonNull(nodeRegistry);

        this.allocator = Objects.requireNonNull(allocator);

        this.chunkManager = new ChunkManager(
                storageRoot.resolve("chunks"),
                chunkSize);

        this.metadataManager = new MetadataManager(
                storageRoot.resolve("metadata"));
    }

    // Upload file - Write lock
    public FileMetaData upload(Path source)
            throws IOException, NoSuchAlgorithmException {

        writeLock.lock();

        try {

            if (!Files.isRegularFile(source)) {
                throw new IOException(
                        "Invalid source file: " + source);
            }

            String fileId = UUID.randomUUID().toString();

            String fileName = source.getFileName().toString();

            try {

                ChunkingResult result = chunkManager.splitFile(source, fileId);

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
                        Instant.now());

                FileManifest manifest = new FileManifest(
                        metadata,
                        result.chunks());

                metadataManager.saveManifest(manifest);

                return metadata;

            } catch (IOException | NoSuchAlgorithmException | RuntimeException e) {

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

            FileMetaData metadata = metadataManager.loadMetadata(fileId);

            if (!fileId.equals(metadata.getFileId())) {
                throw new IOException("File ID mismatch");
            }

            String version = metadataManager.getMetadataVersion(fileId);

            if (Files.exists(destination)) {
                throw new IOException("Destination already exists");
            }

            Path parent = destination.toAbsolutePath().getParent();

            Files.createDirectories(parent);

            Path temporary = Files.createTempFile(
                    parent, "continuum-", ".tmp");

            try {

                if (version.equals("3")) {

                    FileManifest manifest = metadataManager.loadManifest(fileId);

                    chunkManager.reconstructFileDistributed(
                            manifest,
                            nodeRegistry,
                            temporary);

                } else if (version.equals("1") ||
                        version.equals("2")) {

                    chunkManager.reconstructFile(
                            fileId,
                            metadata.getTotalChunks(),
                            temporary);

                } else {

                    throw new IOException(
                            "Unsupported metadata version: " + version);
                }

                String recoveredHash = HashUtils.sha256(temporary);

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

            String version = metadataManager.getMetadataVersion(fileId);

            if (version.equals("3")) {

                FileManifest manifest = metadataManager.loadManifest(fileId);

                if (!fileId.equals(
                        manifest.getFileMetadata().getFileId())) {
                    throw new IOException("File ID mismatch");
                }

                chunkManager.deleteDistributedChunks(
                        manifest,
                        nodeRegistry);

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

    // Whole-file streaming verification - Read lock
    public boolean verify(String fileId)
            throws IOException, NoSuchAlgorithmException {

        readLock.lock();

        try {

            validateFileId(fileId);

            FileMetaData metadata = metadataManager.loadMetadata(fileId);

            String version = metadataManager.getMetadataVersion(fileId);

            String actualHash;

            if (version.equals("3")) {

                FileManifest manifest = metadataManager.loadManifest(fileId);

                if (!fileId.equals(
                        manifest.getFileMetadata().getFileId())) {
                    throw new IOException("File ID mismatch");
                }

                actualHash = chunkManager.calculateFileHashDistributed(
                        manifest,
                        nodeRegistry);

            } else if (version.equals("1") ||
                    version.equals("2")) {

                actualHash = chunkManager.calculateFileHash(
                        fileId,
                        metadata.getTotalChunks());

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

    // Validate UUID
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

    // Sequential chunk verification - Read lock
    public IntegrityReport verifyFileDetailed(String fileId)
            throws IOException {

        readLock.lock();

        try {

            validateFileId(fileId);

            FileManifest manifest = metadataManager.loadManifest(fileId);

            List<ChunkVerificationResult> results = new ArrayList<>();

            for (ChunkMetadata chunk : manifest.getChunks()) {

                ChunkVerificationResult result = verifyStoredChunk(fileId, chunk);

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
                        "Thread count must be positive");
            }

            FileManifest manifest = metadataManager.loadManifest(fileId);

            List<Future<ChunkVerificationResult>> futures = new ArrayList<>();

            List<ChunkVerificationResult> results = new ArrayList<>();

            try (ExecutorService executor = Executors.newFixedThreadPool(threadCount)) {

                try {

                    // Submit all verification tasks
                    for (ChunkMetadata chunk : manifest.getChunks()) {

                        Future<ChunkVerificationResult> future = executor
                                .submit(() -> verifyStoredChunk(fileId, chunk));

                        futures.add(future);
                    }

                    // Collect verification results
                    for (Future<ChunkVerificationResult> future : futures) {

                        results.add(future.get());
                    }

                    return new IntegrityReport(fileId, results);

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

    // Parallel verification with default thread count
    public IntegrityReport verifyFileParallel(String fileId)
            throws IOException {

        return verifyFileParallel(
                fileId, DEFAULT_THREAD_COUNT);
    }

    public boolean migrateFile(String fileId)
            throws IOException, NoSuchAlgorithmException {

        writeLock.lock();

        try {

            validateFileId(fileId);

            String version = metadataManager.getMetadataVersion(fileId);

            if (version.equals("2")) {
                return false;
            }

            if (!version.equals("1")) {
                throw new IOException(
                        "Unsupported metadata version: " + version);
            }

            FileMetaData metadata = metadataManager.loadMetadata(fileId);

            if (!fileId.equals(metadata.getFileId())) {
                throw new IOException("File ID mismatch");
            }

            FileManifest manifest = chunkManager.buildManifest(metadata);

            metadataManager.saveManifest(manifest);

            return true;

        } finally {

            writeLock.unlock();
        }
    }

    public FileMetaData uploadDistributed(Path source)
            throws IOException, NoSuchAlgorithmException {

        return uploadDistributed(source, null);
    }

    public FileMetaData uploadDistributed(
            Path source,
            NodeHealthMonitor monitor)
            throws IOException, NoSuchAlgorithmException {

        writeLock.lock();

        try {

            if (!Files.isRegularFile(source)) {
                throw new IOException(
                        "Invalid source file: " + source);
            }

            String fileId = UUID.randomUUID().toString();

            String fileName = source.getFileName().toString();

            // Select only available storage nodes
            List<StorageNode> nodes = nodeRegistry.getAllNodes()
                    .stream()
                    .filter(node -> !ChunkMetadata.LEGACY_NODE_ID.equals(
                            node.getNodeId()))
                    .filter(node -> monitor == null ||
                            monitor.getStatus(node.getNodeId())
                                    == NodeHealthStatus.UP)
                    .toList();

            if (nodes.isEmpty()) {
                throw new IOException("No available storage nodes");
            }

            Map<String, StorageNode> nodeMap = new HashMap<>();

            for (StorageNode node : nodes) {
                nodeMap.put(node.getNodeId(), node);
            }

            ChunkingResult result = chunkManager.splitFileDistributed(
                    source,
                    fileId,
                    nodes,
                    allocator);

            try {

                FileMetaData metadata = new FileMetaData(
                        fileId,
                        fileName,
                        result.fileSize(),
                        chunkSize,
                        result.totalChunks(),
                        result.fileHash(),
                        Instant.now());

                FileManifest manifest = new FileManifest(
                        metadata,
                        result.chunks());

                metadataManager.saveDistributedManifest(manifest);

                return metadata;

            } catch (IOException | RuntimeException e) {

                try {
                    metadataManager.deleteMetadata(fileId);
                } catch (IOException cleanupError) {
                    e.addSuppressed(cleanupError);
                }

                // Rollback if metadata saving fails
                for (ChunkMetadata chunk : result.chunks()) {

                    try {

                        StorageNode node = nodeMap.get(chunk.getNodeId());

                        node.deleteChunk(
                                fileId,
                                chunk.getChunkIndex());

                    } catch (IOException cleanupError) {
                        e.addSuppressed(cleanupError);
                    }
                }

                throw e;
            }

        } finally {

            writeLock.unlock();
        }
    }

}