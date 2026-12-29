package continuum.model;

public record ProtectionPlan(
        StorageStrategy strategy,
        int replicationFactor,
        int parityCount
) {

    public ProtectionPlan {

        if (strategy == null) {
            throw new IllegalArgumentException(
                    "Storage strategy is required");
        }

        if (strategy == StorageStrategy.REPLICATION) {

            if (replicationFactor < 1 || parityCount != 0) {
                throw new IllegalArgumentException(
                        "Invalid replication plan");
            }

        } else {

            if (replicationFactor != 1 ||
                    parityCount < 1 ||
                    parityCount > 2) {

                throw new IllegalArgumentException(
                        "Invalid erasure coding plan");
            }
        }
    }

    public int requiredNodes() {

        return switch (strategy) {

            case REPLICATION -> replicationFactor;

            case ERASURE_CODING -> 2 + parityCount;
        };
    }
}