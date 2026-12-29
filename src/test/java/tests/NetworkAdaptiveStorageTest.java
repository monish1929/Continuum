package tests;

import continuum.allocation.RoundRobinAllocator;
import continuum.model.NodeCapacity;
import continuum.model.ProtectionPolicy;
import continuum.node.HttpStorageNode;
import continuum.node.NodeRegistry;
import continuum.service.KeyManager;
import continuum.service.MetadataManager;
import continuum.service.RebalanceScheduler;
import continuum.service.StorageEngine;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;

public class NetworkAdaptiveStorageTest {

    // Real HTTP node with optional simulated capacity pressure
    static class TestHttpNode extends HttpStorageNode {

        private volatile int simulatedPercentage = -1;

        public TestHttpNode(String nodeId, String url) {
            super(nodeId, url);
        }

        public void simulateCapacity(int percentage) {
            simulatedPercentage = percentage;
        }

        public void resetCapacity() {
            simulatedPercentage = -1;
        }

        @Override
        public NodeCapacity getCapacity() throws IOException {

            NodeCapacity actual = super.getCapacity();

            int percentage = simulatedPercentage;

            if (percentage < 0) {
                return actual;
            }

            long simulatedBytes =
                    actual.totalBytes() / 100 * percentage;

            return new NodeCapacity(
                    getNodeId(),
                    actual.totalBytes(),
                    Math.min(
                            actual.availableBytes(),
                            simulatedBytes
                    )
            );
        }
    }

    public static void main(String[] args) throws Exception {

        Path root = Files.createTempDirectory(
                "continuum-v6-network-");

        NodeRegistry registry = new NodeRegistry();

        Map<String, TestHttpNode> nodes = new HashMap<>();

        // Register four Docker nodes
        for (int i = 1; i <= 4; i++) {

            String nodeId = "node-" + i;

            TestHttpNode node = new TestHttpNode(
                    nodeId,
                    "http://127.0.0.1:" + (20080 + i)
            );

            registry.registerNode(node);

            nodes.put(nodeId, node);
        }

        System.out.println("NETWORK CAPACITY");

        for (var node : registry.getAllNodes()) {

            var capacity = node.getCapacity();

            System.out.printf(
                    "%s | Available: %.2f GiB | %.2f%%%n",
                    node.getNodeId(),
                    capacity.availableBytes() /
                            (1024.0 * 1024 * 1024),
                    capacity.availablePercentage()
            );
        }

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

        byte[] data = new byte[2 * 1024 * 1024];

        new Random(42).nextBytes(data);

        Files.write(source, data);

        // ==========================================
        // TEST 1 - Adaptive uploads
        // ==========================================

        for (ProtectionPolicy policy :
                ProtectionPolicy.values()) {

            System.out.println(
                    "\n============================");

            System.out.println("Testing: " + policy);

            var metadata = engine.uploadAdaptive(
                    source,
                    keyManager,
                    policy
            );

            String fileId = metadata.getFileId();

            var manifest = manager.loadManifest(fileId);

            System.out.println(
                    "Network upload successful");

            System.out.println("File ID: " + fileId);

            for (var chunk : manifest.getChunks()) {

                System.out.println(
                        "Chunk " + chunk.getChunkIndex()
                                + " -> " + chunk.getAllNodeIds()
                );

                for (String nodeId : chunk.getAllNodeIds()) {

                    check(
                            registry.getNode(nodeId)
                                    .chunkExists(
                                            fileId,
                                            chunk.getChunkIndex()
                                    ),
                            "Data shard missing on " + nodeId
                    );
                }
            }

            for (var stripe : manifest.getStripes()) {

                for (var parity : stripe.parityChunks()) {

                    System.out.println(
                            "Parity " + parity.getChunkIndex()
                                    + " -> " + parity.getNodeId()
                    );

                    check(
                            registry.getNode(parity.getNodeId())
                                    .chunkExists(
                                            fileId,
                                            parity.getChunkIndex()
                                    ),
                            "Parity shard missing"
                    );
                }
            }

            // Validate policy selection
            switch (policy) {

                case HIGH -> {

                    check(
                            manifest.getStripes().isEmpty(),
                            "Unexpected erasure coding"
                    );

                    for (var chunk : manifest.getChunks()) {

                        check(
                                chunk.getReplicationFactor() == 3,
                                "Incorrect replication factor"
                        );
                    }
                }

                case MEDIUM -> {

                    check(
                            manifest.getStripes().size() == 1,
                            "Incorrect stripe count"
                    );

                    check(
                            manifest.getStripes()
                                    .get(0)
                                    .parityShardCount() == 2,
                            "Expected two parity shards"
                    );
                }

                case LOW -> {

                    check(
                            manifest.getStripes().size() == 1,
                            "Incorrect stripe count"
                    );

                    check(
                            manifest.getStripes()
                                    .get(0)
                                    .parityShardCount() == 1,
                            "Expected one parity shard"
                    );
                }
            }

            // Verify complete file
            check(
                    engine.verifyEncrypted(fileId, keyManager),
                    "Integrity verification failed"
            );

            System.out.println("Integrity verified: true");

            // Download through network
            Path destination = root.resolve(
                    "recovered-" + policy + ".bin"
            );

            engine.downloadEncrypted(
                    fileId,
                    destination,
                    keyManager
            );

            check(
                    Files.mismatch(source, destination) == -1,
                    "Downloaded file mismatch"
            );

            System.out.println("Files identical: true");

            // Delete distributed file
            engine.deleteEncrypted(fileId, keyManager);

            for (var chunk : manifest.getChunks()) {

                for (String nodeId : chunk.getAllNodeIds()) {

                    check(
                            !registry.getNode(nodeId)
                                    .chunkExists(
                                            fileId,
                                            chunk.getChunkIndex()
                                    ),
                            "Data shard deletion failed"
                    );
                }
            }

            for (var stripe : manifest.getStripes()) {

                for (var parity : stripe.parityChunks()) {

                    check(
                            !registry.getNode(parity.getNodeId())
                                    .chunkExists(
                                            fileId,
                                            parity.getChunkIndex()
                                    ),
                            "Parity deletion failed"
                    );
                }
            }

            System.out.println("Deletion successful");

            System.out.println(
                    policy + " NETWORK TEST PASSED");
        }

        // ==========================================
        // TEST 2 - Automatic network rebalancing
        // ==========================================

        System.out.println(
                "\n============================");

        System.out.println(
                "NETWORK AUTOMATIC REBALANCING");

        Path smallSource = root.resolve("rebalance.bin");

        byte[] smallData = new byte[1024 * 1024];

        new Random(99).nextBytes(smallData);

        Files.write(smallSource, smallData);

        var metadata = engine.uploadAdaptive(
                smallSource,
                keyManager,
                ProtectionPolicy.HIGH
        );

        String fileId = metadata.getFileId();

        var manifest = manager.loadManifest(fileId);

        var chunk = manifest.getChunks().get(0);

        String sourceId = chunk.getNodeId();

        String destinationId = registry.getAllNodes()
                .stream()
                .map(node -> node.getNodeId())
                .filter(id ->
                        !chunk.getAllNodeIds().contains(id))
                .findFirst()
                .orElseThrow();

        System.out.println("\nBEFORE REBALANCING");

        System.out.println("Primary: " + sourceId);

        System.out.println(
                "Replicas: " + chunk.getReplicaNodeIds());

        System.out.println(
                "Target destination: " + destinationId);

        // Simulate capacity imbalance
        for (var node : nodes.values()) {

            node.simulateCapacity(50);
        }

        nodes.get(sourceId).simulateCapacity(5);

        nodes.get(destinationId).simulateCapacity(80);

        System.out.println("\nSIMULATED CAPACITY");

        for (var node : registry.getAllNodes()) {

            System.out.printf(
                    "%s | Available: %.2f%%%n",
                    node.getNodeId(),
                    node.getCapacity().availablePercentage()
            );
        }

        try (RebalanceScheduler scheduler =
                     new RebalanceScheduler(engine, 3)) {

            scheduler.start();

            System.out.println(
                    "\nWaiting for automatic relocation...");

            long deadline = System.nanoTime()
                    + 60_000_000_000L;

            boolean completed = false;

            while (System.nanoTime() < deadline) {

                var current = manager.loadManifest(fileId);

                if (current.getChunks()
                        .get(0)
                        .getNodeId()
                        .equals(destinationId)

                        && nodes.get(destinationId)
                        .chunkExists(fileId, 0)

                        && !nodes.get(sourceId)
                        .chunkExists(fileId, 0)) {

                    completed = true;

                    break;
                }

                Thread.sleep(500);
            }

            check(completed,
                    "Network rebalancing timed out");

        } finally {

            for (var node : nodes.values()) {
                node.resetCapacity();
            }
        }

        // Validate updated manifest
        var updated = manager.loadManifest(fileId);

        var updatedChunk = updated.getChunks().get(0);

        System.out.println("\nAFTER REBALANCING");

        System.out.println(
                "Primary: " + updatedChunk.getNodeId());

        System.out.println(
                "Replicas: " +
                        updatedChunk.getReplicaNodeIds());

        check(
                updatedChunk.getNodeId().equals(destinationId),
                "Incorrect relocation destination"
        );

        check(
                updatedChunk.getReplicationFactor() == 3,
                "Replication factor changed"
        );

        check(
                !nodes.get(sourceId).chunkExists(fileId, 0),
                "Old copy still exists"
        );

        check(
                nodes.get(destinationId).chunkExists(fileId, 0),
                "New copy missing"
        );

        System.out.println("Old copy removed: true");

        System.out.println("New copy created: true");

        // Verify integrity after relocation
        check(
                engine.verifyEncrypted(fileId, keyManager),
                "Integrity verification failed after relocation"
        );

        System.out.println("Integrity verified: true");

        Path recovered = root.resolve(
                "after-rebalance.bin"
        );

        engine.downloadEncrypted(
                fileId,
                recovered,
                keyManager
        );

        check(
                Files.mismatch(smallSource, recovered) == -1,
                "File mismatch after relocation"
        );

        System.out.println("Files identical: true");

        // Final cleanup
        engine.deleteEncrypted(fileId, keyManager);

        for (var node : registry.getAllNodes()) {

            check(
                    !node.chunkExists(fileId, 0),
                    "Orphaned chunk on " + node.getNodeId()
            );
        }

        check(
                engine.listFiles().isEmpty(),
                "Unexpected remaining metadata"
        );

        System.out.println("Remaining files: 0");

        System.out.println("Orphaned chunks: 0");

        System.out.println(
                "\nNETWORK REBALANCING TEST PASSED");

        System.out.println(
                "\nALL V6 NETWORK TESTS PASSED");

        System.out.println("Test location: " + root);
    }

    private static void check(
            boolean condition,
            String message) {

        if (!condition) {

            throw new AssertionError(message);
        }
    }
}