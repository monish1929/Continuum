package continuum.model;

public record ShardHealth(
        int chunkIndex,
        String nodeId,
        ChunkStatus status,
        String message
) {

    public ShardHealth {

        if (chunkIndex < 0) {
            throw new IllegalArgumentException(
                    "Invalid chunk index");
        }

        if (nodeId == null || nodeId.isBlank()) {
            throw new IllegalArgumentException(
                    "Invalid node ID");
        }

        if (status == null) {
            throw new IllegalArgumentException(
                    "Status cannot be null");
        }

        if (message == null) {
            message = "";
        }
    }

    public boolean isHealthy() {
        return status == ChunkStatus.HEALTHY;
    }

    public boolean needsRepair() {
        return status == ChunkStatus.CORRUPTED ||
                status == ChunkStatus.MISSING;
    }

    public boolean isUnknown() {
        return status == ChunkStatus.ERROR;
    }
}
