package continuum.model;

public final class ChunkMetadata {

    private final int chunkIndex;
    private final int chunkSize;
    private final String chunkHash;

    public ChunkMetadata(
            int chunkIndex,
            int chunkSize,
            String chunkHash) {

        if (chunkIndex < 0) {
            throw new IllegalArgumentException(
                    "Chunk index cannot be negative");
        }

        // TODO 1: Validate chunk size
        if (chunkSize <= 0) {
            throw new IllegalArgumentException(
                    "Chunk size cannot be negative");
        }
        if (chunkHash == null ||
                !chunkHash.matches("[0-9a-fA-F]{64}")) {

            throw new IllegalArgumentException(
                    "Invalid SHA-256 chunk hash");
        }
        // TODO 2: Validate chunk hash
        this.chunkIndex = chunkIndex;
        this.chunkSize = chunkSize;
        this.chunkHash = chunkHash;
        // TODO 3: Initialize all three fields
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
    // TODO 4: Implement three public getters
}