package continuum.allocation;

import continuum.node.StorageNode;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class ReplicaAllocator {

    public List<StorageNode> selectNodes(
            List<StorageNode> nodes,
            int chunkIndex,
            int replicationFactor) {

        if (nodes == null || nodes.isEmpty()) {
            throw new IllegalArgumentException(
                    "No storage nodes available");
        }

        if (chunkIndex < 0) {
            throw new IllegalArgumentException(
                    "Invalid chunk index");
        }

        if (replicationFactor <= 0 ||
                replicationFactor > nodes.size()) {

            throw new IllegalArgumentException(
                    "Invalid replication factor");
        }

        Set<String> nodeIds = new HashSet<>();

        for (StorageNode node : nodes) {

            if (!nodeIds.add(node.getNodeId())) {

                throw new IllegalArgumentException(
                        "Duplicate storage node");
            }
        }

        List<StorageNode> selected = new ArrayList<>();

        int nodeIndex = chunkIndex % nodes.size();

        for (int i = 0; i < replicationFactor; i++) {

            selected.add(nodes.get(nodeIndex));

            nodeIndex = (nodeIndex + 1) % nodes.size();
        }

        return List.copyOf(selected);
    }
}