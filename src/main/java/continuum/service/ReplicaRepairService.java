package continuum.service;

import continuum.model.ChunkMetadata;
import continuum.model.ChunkStatus;
import continuum.model.FileManifest;
import continuum.model.ShardHealth;

import continuum.node.NodeRegistry;
import continuum.node.StorageNode;

import continuum.util.HashUtils;

import java.io.IOException;
import java.io.InputStream;
import java.security.NoSuchAlgorithmException;
import java.util.Objects;

public class ReplicaRepairService {

    private final NodeRegistry registry;

    private final StorageHealthScanner scanner;

    public ReplicaRepairService(NodeRegistry registry) {

        this.registry = Objects.requireNonNull(registry);

        this.scanner = new StorageHealthScanner(registry);
    }

    // Find and retrieve a healthy encrypted copy
    private byte[] findHealthyCopy(
            String fileId,
            ChunkMetadata chunk,
            String damagedNodeId
    ) throws IOException, NoSuchAlgorithmException {

        int index = chunk.getChunkIndex();

        int expectedSize = chunk.getChunkSize();

        if (expectedSize <= 28 ||
                expectedSize > 4 * 1024 * 1024) {

            throw new IOException("Invalid encrypted chunk size");
        }

        IOException failure = new IOException(
                "No healthy copy available for chunk " + index
        );

        for (String nodeId : chunk.getAllNodeIds()) {

            // Skip the damaged node
            if (nodeId.equals(damagedNodeId)) {
                continue;
            }

            try {

                StorageNode node = registry.getNode(nodeId);

                byte[] data;

                try (InputStream input =
                             node.openChunk(fileId, index)) {

                    data = input.readNBytes(expectedSize + 1);
                }

                // Validate size
                if (data.length != expectedSize) {
                    continue;
                }

                // Validate hash
                String actualHash = HashUtils.sha256(data);

                if (actualHash.equalsIgnoreCase(
                        chunk.getChunkHash())) {

                    return data;
                }

            } catch (IOException | IllegalArgumentException e) {

                failure.addSuppressed(e);

                if (Thread.currentThread().isInterrupted()) {
                    throw failure;
                }
            }
        }

        throw failure;
    }

    // Repair a single damaged copy
    private boolean repairCopy(
            String fileId,
            ChunkMetadata chunk,
            String damagedNodeId
    ) throws IOException, NoSuchAlgorithmException {

        int index = chunk.getChunkIndex();

        // Recheck target before repair
        ShardHealth current = scanner.inspectShard(
                fileId,
                chunk,
                damagedNodeId
        );

        if (!current.needsRepair()) {
            return false;
        }

        // Retrieve a verified healthy copy first
        byte[] healthyData = findHealthyCopy(
                fileId,
                chunk,
                damagedNodeId
        );

        StorageNode target = registry.getNode(damagedNodeId);

        // Remove corrupted copy
        if (current.status() == ChunkStatus.CORRUPTED) {

            target.deleteChunk(fileId, index);
        }

        // Store healthy encrypted bytes
        target.storeChunk(
                fileId,
                index,
                healthyData,
                healthyData.length
        );

        // Verify repaired copy
        ShardHealth repaired = scanner.inspectShard(
                fileId,
                chunk,
                damagedNodeId
        );

        if (!repaired.isHealthy()) {

            throw new IOException(
                    "Repair verification failed for chunk "
                            + index + " on " + damagedNodeId);
        }

        return true;
    }

    // Repair replicated chunks throughout the file
    public int repair(FileManifest manifest)
            throws IOException, NoSuchAlgorithmException {

        String fileId =
                manifest.getFileMetadata().getFileId();

        int repairedCount = 0;

        // Erasure-coded files require separate recovery logic
        if (!manifest.getStripes().isEmpty()) {

            throw new IllegalArgumentException(
                    "Use erasure repair for striped files");
        }

        for (ChunkMetadata chunk : manifest.getChunks()) {

            if (chunk.getReplicationFactor() <= 1) {
                continue;
            }

            for (String nodeId : chunk.getAllNodeIds()) {

                boolean repaired = repairCopy(
                        fileId,
                        chunk,
                        nodeId
                );

                if (repaired) {

                    repairedCount++;

                    System.out.println(
                            "Repaired chunk "
                                    + chunk.getChunkIndex()
                                    + " on " + nodeId
                    );
                }
            }
        }

        return repairedCount;
    }
}