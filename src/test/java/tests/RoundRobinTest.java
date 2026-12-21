package tests;

import continuum.allocation.RoundRobinAllocator;
import continuum.node.LocalStorageNode;
import continuum.node.NodeRegistry;

import java.nio.file.Path;

public class RoundRobinTest {

    public static void main(String[] args) throws Exception {

        NodeRegistry registry = new NodeRegistry();

        for (int i = 1; i <= 3; i++) {

            registry.registerNode(
                new LocalStorageNode(
                    "node-" + i,
                    Path.of("nodes/node-" + i)
                )
            );
        }

        RoundRobinAllocator allocator =
                new RoundRobinAllocator();

        var nodes = registry.getAllNodes();

        for (int i = 0; i < 10; i++) {

            var node = allocator.selectNode(nodes, i);

            System.out.println(
                "Chunk " + i + " -> " + node.getNodeId()
            );
        }
    }
}