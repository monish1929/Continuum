package tests;

import continuum.allocation.RoundRobinAllocator;
import continuum.model.NodeCapacity;
import continuum.node.LocalStorageNode;
import continuum.node.NodeRegistry;
import continuum.service.KeyManager;
import continuum.service.MetadataManager;
import continuum.service.RebalanceScheduler;
import continuum.service.StorageEngine;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;

public class RebalanceSchedulerTest {

    // Simulated capacity with real disk storage
    static class SimulatedStorageNode
            extends LocalStorageNode {

        private final long totalBytes;

        private volatile long availableBytes;

        public SimulatedStorageNode(
                String nodeId,
                Path root,
                long totalBytes,
                long availableBytes
        ) throws IOException {

            super(nodeId, root);

            this.totalBytes = totalBytes;

            this.availableBytes = availableBytes;
        }

        @Override
        public NodeCapacity getCapacity() {

            return new NodeCapacity(
                    getNodeId(),
                    totalBytes,
                    availableBytes
            );
        }

        public void setAvailableBytes(long availableBytes) {

            this.availableBytes = availableBytes;
        }
    }

    public static void main(String[] args)
            throws Exception {

        Path root = Files.createTempDirectory(
                "continuum-auto-rebalance-");

        NodeRegistry registry = new NodeRegistry();

        long GB = 1024L * 1024 * 1024;

        SimulatedStorageNode node1 =
                new SimulatedStorageNode(
                        "node-1",
                        root.resolve("node-1"),
                        100 * GB,
                        5 * GB
                );

        SimulatedStorageNode node2 =
                new SimulatedStorageNode(
                        "node-2",
                        root.resolve("node-2"),
                        100 * GB,
                        60 * GB
                );

        SimulatedStorageNode node3 =
                new SimulatedStorageNode(
                        "node-3",
                        root.resolve("node-3"),
                        100 * GB,
                        50 * GB
                );

        SimulatedStorageNode node4 =
                new SimulatedStorageNode(
                        "node-4",
                        root.resolve("node-4"),
                        100 * GB,
                        80 * GB
                );

        registry.registerNode(node1);
        registry.registerNode(node2);
        registry.registerNode(node3);
        registry.registerNode(node4);

        StorageEngine engine = new StorageEngine(
                root.resolve("storage"),
                1024 * 1024,
                registry,
                new RoundRobinAllocator()
        );

        KeyManager keyManager = new KeyManager(
                root.resolve("keys/continuum.p12"),
                "test-password".toCharArray()
        );

        keyManager.initialize();

        MetadataManager manager = new MetadataManager(
                root.resolve("storage/metadata")
        );

        Path source = root.resolve("sample.bin");

        byte[] data = new byte[1024 * 1024];

        new Random(42).nextBytes(data);

        Files.write(source, data);

        // Use the original replicated upload method
        // to deliberately place data on node-1
        var metadata = engine.uploadEncrypted(
                source,
                keyManager,
                3
        );

        String fileId = metadata.getFileId();

        var manifest = manager.loadManifest(fileId);

        var chunk = manifest.getChunks().get(0);

        System.out.println("BEFORE REBALANCING");

        for (var node : registry.getAllNodes()) {

            System.out.println(
                    node.getNodeId() +
                            " | Available: " +
                            node.getCapacity()
                                    .availablePercentage() +
                            "%"
            );
        }

        System.out.println("\nPrimary: " +
                chunk.getNodeId());

        System.out.println("Replicas: " +
                chunk.getReplicaNodeIds());

        check(chunk.getNodeId().equals("node-1"),
                "Unexpected initial placement");

        check(node1.chunkExists(fileId, 0),
                "Source chunk missing");

        check(!node4.chunkExists(fileId, 0),
                "Destination already occupied");

        // Start automatic rebalancing
        try (RebalanceScheduler scheduler =
                     new RebalanceScheduler(engine, 3)) {

            scheduler.start();

            System.out.println(
                    "\nWaiting for automatic rebalancing...");

            long deadline = System.nanoTime()
                    + 30_000_000_000L;

            boolean completed = false;

            while (System.nanoTime() < deadline) {

                var current =
                        manager.loadManifest(fileId);

                if (current.getChunks()
                        .get(0)
                        .getNodeId()
                        .equals("node-4")
                        && !node1.chunkExists(fileId, 0)
                        && node4.chunkExists(fileId, 0)) {

                    completed = true;

                    break;
                }

                Thread.sleep(200);
            }

            check(completed,
                    "Automatic rebalancing timed out");
        }

        // Verify updated placement
        var updated = manager.loadManifest(fileId);

        var updatedChunk = updated.getChunks().get(0);

        System.out.println("\nAFTER REBALANCING");

        System.out.println("Primary: " +
                updatedChunk.getNodeId());

        System.out.println("Replicas: " +
                updatedChunk.getReplicaNodeIds());

        System.out.println("Node-1 chunk exists: " +
                node1.chunkExists(fileId, 0));

        System.out.println("Node-4 chunk exists: " +
                node4.chunkExists(fileId, 0));

        check(updatedChunk.getNodeId().equals("node-4"),
                "Incorrect destination");

        check(updatedChunk.getReplicationFactor() == 3,
                "Replication factor changed");

        check(!node1.chunkExists(fileId, 0),
                "Old copy still exists");

        check(node4.chunkExists(fileId, 0),
                "New copy missing");

        // Verify integrity
        boolean verified =
                engine.verifyEncrypted(fileId, keyManager);

        check(verified, "Integrity verification failed");

        System.out.println("Integrity verified: " +
                verified);

        // Download and compare
        Path destination = root.resolve("recovered.bin");

        engine.downloadEncrypted(
                fileId,
                destination,
                keyManager
        );

        boolean identical =
                Files.mismatch(source, destination) == -1;

        check(identical, "Downloaded file mismatch");

        System.out.println("Files identical: " +
                identical);

        // Simulate a balanced cluster
        node1.setAvailableBytes(50 * GB);

        boolean additionalMove = engine.rebalanceOnce();

        check(!additionalMove,
                "Unnecessary rebalancing performed");

        System.out.println(
                "Balanced cluster test: PASSED");

        // Cleanup
        engine.deleteEncrypted(fileId, keyManager);

        check(engine.listFiles().isEmpty(),
                "Deletion failed");

        System.out.println("Deletion successful");

        System.out.println(
                "\nAUTOMATIC REBALANCING TEST PASSED");
    }

    private static void check(
            boolean condition,
            String message) {

        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
