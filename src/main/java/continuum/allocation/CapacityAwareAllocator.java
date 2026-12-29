package continuum.allocation;

import continuum.model.NodeCapacity;
import continuum.node.StorageNode;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class CapacityAwareAllocator {

    private record Candidate(
            StorageNode node,
            long availableBytes
    ) {}

    public List<StorageNode> selectNodes(
            List<StorageNode> nodes,
            int requiredNodes,
            long requiredBytes
    ) throws IOException {

        if (nodes == null || nodes.isEmpty()) {
            throw new IOException("No storage nodes available");
        }

        if (requiredNodes <= 0 || requiredBytes <= 0) {
            throw new IllegalArgumentException(
                    "Invalid allocation requirements");
        }

        List<Candidate> candidates = new ArrayList<>();

        Set<String> seen = new HashSet<>();

        for (StorageNode node : nodes) {

            if (!seen.add(node.getNodeId())) {
                continue;
            }

            try {

                NodeCapacity capacity = node.getCapacity();

                if (capacity.canStore(requiredBytes)) {

                    candidates.add(new Candidate(
                            node,
                            capacity.availableBytes()
                    ));
                }

            } catch (IOException e) {

                System.out.println(
                        "Skipping unavailable node: " +
                                node.getNodeId());
            }
        }

        candidates.sort(
                Comparator.comparingLong(
                                Candidate::availableBytes
                        ).reversed()
                        .thenComparing(c -> c.node().getNodeId())
        );

        if (candidates.size() < requiredNodes) {

            throw new IOException(
                    "Insufficient eligible storage nodes");
        }

        return candidates.stream()
                .limit(requiredNodes)
                .map(Candidate::node)
                .toList();
    }
}
