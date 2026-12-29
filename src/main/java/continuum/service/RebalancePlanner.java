package continuum.service;

import continuum.model.NodeCapacity;
import continuum.model.RebalancePlan;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

public class RebalancePlanner {

    private static final double SOURCE_THRESHOLD = 20.0;

    private static final double DESTINATION_THRESHOLD = 40.0;

    public Optional<RebalancePlan> plan(
            List<NodeCapacity> capacities) {

        if (capacities == null || capacities.isEmpty()) {
            return Optional.empty();
        }

        // Find the most overloaded node
        Optional<NodeCapacity> source =
                capacities.stream()
                        .filter(node ->
                                node.availablePercentage()
                                        < SOURCE_THRESHOLD)
                        .min(Comparator.comparingDouble(
                                NodeCapacity::availablePercentage));

        if (source.isEmpty()) {
            return Optional.empty();
        }

        // Find the node with the most available space
        Optional<NodeCapacity> destination =
                capacities.stream()
                        .filter(node ->
                                !node.nodeId().equals(
                                        source.get().nodeId()))
                        .filter(node ->
                                node.availablePercentage()
                                        >= DESTINATION_THRESHOLD)
                        .max(Comparator.comparingDouble(
                                NodeCapacity::availablePercentage));

        if (destination.isEmpty()) {
            return Optional.empty();
        }

        return Optional.of(
                new RebalancePlan(
                        source.get().nodeId(),
                        destination.get().nodeId(),
                        source.get().availablePercentage(),
                        destination.get().availablePercentage()
                )
        );
    }
}
