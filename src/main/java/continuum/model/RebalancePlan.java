package continuum.model;

public record RebalancePlan(
        String sourceNodeId,
        String destinationNodeId,
        double sourceAvailablePercentage,
        double destinationAvailablePercentage
) {

    public RebalancePlan {

        if (sourceNodeId == null ||
                destinationNodeId == null ||
                sourceNodeId.equals(destinationNodeId)) {

            throw new IllegalArgumentException(
                    "Invalid rebalance plan");
        }
    }
}