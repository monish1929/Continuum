package tests;

import continuum.node.LocalStorageNode;
import continuum.node.NodeRegistry;

import java.nio.file.Path;

public class NodeRegistryTest {

    public static void main(String[] args) throws Exception {

        NodeRegistry registry = new NodeRegistry();

        registry.registerNode(
            new LocalStorageNode("node-1", Path.of("nodes/node-1"))
        );

        registry.registerNode(
            new LocalStorageNode("node-2", Path.of("nodes/node-2"))
        );

        registry.registerNode(
            new LocalStorageNode("node-3", Path.of("nodes/node-3"))
        );

        System.out.println(
            "Total nodes: " + registry.getNodeCount()
        );

        for (var node : registry.getAllNodes()) {
            System.out.println(node.getNodeId());
        }

        System.out.println(
            "Retrieved: " + registry.getNode("node-2").getNodeId()
        );

        System.out.println(
            "Removed: " + registry.removeNode("node-2")
        );

        System.out.println(
            "Remaining nodes: " + registry.getNodeCount()
        );
    }
}
