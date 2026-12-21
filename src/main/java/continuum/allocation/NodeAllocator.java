package continuum.allocation;

import continuum.node.StorageNode;
import java.util.List;

public interface NodeAllocator {

    StorageNode selectNode(
            List<StorageNode> nodes,
            int chunkIndex
    );
}