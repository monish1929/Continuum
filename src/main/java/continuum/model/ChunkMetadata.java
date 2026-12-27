package continuum.model;

import java.util.List;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
public final class ChunkMetadata {

    public static final String LEGACY_NODE_ID = "legacy-local";

    private final int chunkIndex;
    private final int chunkSize;
    private final String chunkHash;
    private final String nodeId;
    private final List<String> replicaNodeIds;

    // V2: Local storage constructor
    public ChunkMetadata(
            int chunkIndex,
            int chunkSize,
            String chunkHash) {

        this(
                chunkIndex,
                chunkSize,
                chunkHash,
                LEGACY_NODE_ID,
                List.of()
        );
    }

    // V3 and non-replicated V4 constructor
    public ChunkMetadata(
            int chunkIndex,
            int chunkSize,
            String chunkHash,
            String nodeId) {

        this(
                chunkIndex,
                chunkSize,
                chunkHash,
                nodeId,
                List.of()
        );
    }

    // V4: Replicated storage constructor
    public ChunkMetadata(
            int chunkIndex,
            int chunkSize,
            String chunkHash,
            String nodeId,
            List<String> replicaNodeIds) {

        if (chunkIndex < 0) {
            throw new IllegalArgumentException(
                    "Chunk index cannot be negative");
        }

        if (chunkSize <= 0) {
            throw new IllegalArgumentException(
                    "Chunk size must be positive");
        }

        if (chunkHash == null ||
                !chunkHash.matches("[0-9a-fA-F]{64}")) {

            throw new IllegalArgumentException(
                    "Invalid SHA-256 chunk hash");
        }

        if (nodeId == null || nodeId.isBlank()) {

            throw new IllegalArgumentException(
                    "Invalid node ID");
        }

        if (replicaNodeIds == null) {

            throw new IllegalArgumentException(
                    "Replica list cannot be null");
        }

        if (LEGACY_NODE_ID.equals(nodeId) &&
                !replicaNodeIds.isEmpty()) {

            throw new IllegalArgumentException(
                    "Legacy chunks cannot have replicas");
        }

        // Prevent duplicate storage nodes
        Set<String> uniqueNodes = new HashSet<>();

        uniqueNodes.add(nodeId);

        for (String replicaId : replicaNodeIds) {

            if (replicaId == null ||
                    replicaId.isBlank() ||
                    LEGACY_NODE_ID.equals(replicaId)) {

                throw new IllegalArgumentException(
                        "Invalid replica node ID");
            }

            if (!uniqueNodes.add(replicaId)) {

                throw new IllegalArgumentException(
                        "Duplicate storage node");
            }
        }

        this.chunkIndex = chunkIndex;
        this.chunkSize = chunkSize;
        this.chunkHash = chunkHash;
        this.nodeId = nodeId;

        this.replicaNodeIds = List.copyOf(replicaNodeIds);
    }

    public int getChunkIndex() {
        return chunkIndex;
    }

    public int getChunkSize() {
        return chunkSize;
    }

    public String getChunkHash() {
        return chunkHash;
    }

    public String getNodeId() {
        return nodeId;
    }

    public List<String> getReplicaNodeIds() {
        return replicaNodeIds;
    }

    public List<String> getAllNodeIds() {

        if (LEGACY_NODE_ID.equals(nodeId)) {
            return List.of();
        }

        List<String> nodes = new ArrayList<>();

        nodes.add(nodeId);

        nodes.addAll(replicaNodeIds);

        return List.copyOf(nodes);
    }

    public int getReplicationFactor() {

        return 1 + replicaNodeIds.size();
    }
}