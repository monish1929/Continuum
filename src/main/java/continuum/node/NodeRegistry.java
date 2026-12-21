package continuum.node;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class NodeRegistry {

    private final Map<String, StorageNode> nodes = new ConcurrentHashMap<>();

    public void registerNode(StorageNode node) {

        if (node == null) {
            throw new IllegalArgumentException("Node cannot be null");
        }

        String nodeId = node.getNodeId();

        if (nodeId == null || nodeId.isBlank()) {
            throw new IllegalArgumentException("Invalid node ID");
        }

        StorageNode existing = nodes.putIfAbsent(nodeId, node);

        if (existing != null) {
            throw new IllegalArgumentException(
                    "Node already registered: " + nodeId);
        }
    }

    public StorageNode getNode(String nodeId) {

        if (nodeId == null || nodeId.isBlank()) {
            throw new IllegalArgumentException("Invalid node ID");
        }

        StorageNode node = nodes.get(nodeId);

        if (node == null) {
            throw new IllegalArgumentException(
                    "Node not found: " + nodeId);
        }

        return node;
    }

    public List<StorageNode> getAllNodes() {

        return nodes.values()
                .stream()
                .sorted(Comparator.comparing(StorageNode::getNodeId))
                .toList();
    }

    public boolean removeNode(String nodeId) {

        if (nodeId == null || nodeId.isBlank()) {
            throw new IllegalArgumentException("Invalid node ID");
        }

        return nodes.remove(nodeId) != null;
    }

    public int getNodeCount() {

        return nodes.size();
    }
}