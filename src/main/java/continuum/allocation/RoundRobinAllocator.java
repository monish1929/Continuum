package continuum.allocation;

import continuum.node.StorageNode;
import java.util.List;

public class RoundRobinAllocator implements NodeAllocator {

    @Override
    public StorageNode selectNode(
            List<StorageNode> nodes,
            int chunkIndex
    ) {

        if (nodes == null || nodes.isEmpty()) {
            throw new IllegalArgumentException(
                    "No storage nodes available"
            );
        }

        if (chunkIndex < 0) {
            throw new IllegalArgumentException(
                    "Invalid chunk index"
            );
        }

        int nodeIndex = chunkIndex % nodes.size();

        return nodes.get(nodeIndex);
    }
}