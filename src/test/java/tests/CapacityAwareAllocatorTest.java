package tests;

import continuum.node.HttpStorageNode;
import continuum.node.StorageNode;
import continuum.allocation.CapacityAwareAllocator;

import java.util.List;

public class CapacityAwareAllocatorTest {

    public static void main(String[] args)
            throws Exception {

        List<StorageNode> nodes = List.of(

                new HttpStorageNode(
                        "node-1",
                        "http://localhost:8081"
                ),

                new HttpStorageNode(
                        "node-2",
                        "http://localhost:8082"
                ),

                new HttpStorageNode(
                        "node-3",
                        "http://localhost:8083"
                )
        );

        System.out.println("NODE CAPACITY");

        for (StorageNode node : nodes) {

            var capacity = node.getCapacity();

            System.out.printf(
                    "%s | Available: %.2f GiB | %.2f%%%n",
                    node.getNodeId(),
                    capacity.availableBytes() /
                            (1024.0 * 1024 * 1024),
                    capacity.availablePercentage()
            );
        }

        CapacityAwareAllocator allocator =
                new CapacityAwareAllocator();

        // Require two nodes with 1 MiB each
        var selected = allocator.selectNodes(
                nodes,
                2,
                1024 * 1024
        );

        System.out.println("\nSELECTED NODES");

        for (StorageNode node : selected) {

            System.out.println(node.getNodeId());
        }

        if (selected.size() != 2 ||
                selected.get(0).getNodeId().equals(
                        selected.get(1).getNodeId())) {

            throw new AssertionError(
                    "Incorrect node allocation");
        }

        // Request more storage than any node has
        try {

            allocator.selectNodes(
                    nodes,
                    2,
                    Long.MAX_VALUE
            );

            throw new AssertionError(
                    "Insufficient capacity test failed");

        } catch (java.io.IOException e) {

            System.out.println(
                    "\nInsufficient capacity test: PASSED");
        }

        System.out.println(
                "CAPACITY ALLOCATION TEST PASSED");
    }
}
