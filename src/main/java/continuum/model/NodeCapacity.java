package continuum.model;

public record NodeCapacity(
        String nodeId,
        long totalBytes,
        long availableBytes
) {

    public NodeCapacity {

        if (nodeId == null || nodeId.isBlank()) {
            throw new IllegalArgumentException("Invalid node ID");
        }

        if (totalBytes <= 0 ||
                availableBytes < 0 ||
                availableBytes > totalBytes) {

            throw new IllegalArgumentException(
                    "Invalid storage capacity");
        }
    }

    public double availablePercentage() {

        return (availableBytes * 100.0) / totalBytes;
    }

    public boolean canStore(long requiredBytes) {

        return requiredBytes >= 0 &&
                availableBytes >= requiredBytes;
    }
}