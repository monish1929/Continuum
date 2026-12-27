package tests;

import continuum.allocation.ReplicaAllocator;
import continuum.node.LocalStorageNode;
import continuum.node.StorageNode;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

public class ReplicaAllocatorTest {

    public static void main(String[] args) throws Exception {

        Path root = Files.createTempDirectory(
                "continuum-replica-");

        List<StorageNode> nodes = List.of(
                new LocalStorageNode("node-1", root.resolve("node-1")),
                new LocalStorageNode("node-2", root.resolve("node-2")),
                new LocalStorageNode("node-3", root.resolve("node-3"))
        );

        ReplicaAllocator allocator = new ReplicaAllocator();

        int replicationFactor = 2;

        for (int i = 0; i < 6; i++) {

            List<StorageNode> selected =
                    allocator.selectNodes(
                            nodes, i, replicationFactor
                    );

            System.out.println(
                    "Chunk " + i
                            + " | Primary: " + selected.get(0).getNodeId()
                            + " | Replica: " + selected.get(1).getNodeId()
            );
        }
    }
}
