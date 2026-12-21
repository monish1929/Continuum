package continuum.model;

public final class ChunkMetadata {

    public static final String LEGACY_NODE_ID = "legacy-local";

    private final int chunkIndex;
    private final int chunkSize;
    private final String chunkHash;
    private final String nodeId;

    // V2 constructor
    public ChunkMetadata(
            int chunkIndex,
            int chunkSize,
            String chunkHash) {

        this(
            chunkIndex,
            chunkSize,
            chunkHash,
            LEGACY_NODE_ID
        );
    }

    // V3 constructor
    public ChunkMetadata(
            int chunkIndex,
            int chunkSize,
            String chunkHash,
            String nodeId) {

        if (chunkIndex < 0) {
            throw new IllegalArgumentException(
                "Chunk index cannot be negative"
            );
        }

        if (chunkSize <= 0) {
            throw new IllegalArgumentException(
                "Chunk size must be positive"
            );
        }

        if (chunkHash == null ||
                !chunkHash.matches("[0-9a-fA-F]{64}")) {

            throw new IllegalArgumentException(
                "Invalid SHA-256 chunk hash"
            );
        }

        if (nodeId == null || nodeId.isBlank()) {
            throw new IllegalArgumentException(
                "Invalid node ID"
            );
        }

        this.chunkIndex = chunkIndex;
        this.chunkSize = chunkSize;
        this.chunkHash = chunkHash;
        this.nodeId = nodeId;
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
}