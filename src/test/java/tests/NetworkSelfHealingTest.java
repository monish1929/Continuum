package tests;

import continuum.node.HttpStorageNode;
import continuum.node.NodeRegistry;
import continuum.allocation.RoundRobinAllocator;

import continuum.service.StorageEngine;
import continuum.service.KeyManager;
import continuum.service.MetadataManager;
import continuum.service.SelfHealingScheduler;
import continuum.service.StorageHealthScanner;

import continuum.model.ChunkStatus;
import continuum.model.StorageHealthStatus;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;
import java.util.concurrent.TimeUnit;

public class NetworkSelfHealingTest {

    public static void main(String[] args) throws Exception {

        Path root = Files.createTempDirectory(
                "continuum-network-healing-");

        NodeRegistry registry = new NodeRegistry();

        // Register Docker storage nodes
        for (int i = 1; i <= 4; i++) {

            registry.registerNode(
                    new HttpStorageNode(
                            "node-" + i,
                            "http://127.0.0.1:" + (19080 + i)
                    )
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

        // Create 2 MiB sample file
        byte[] data = new byte[2 * 1024 * 1024];

        new Random(42).nextBytes(data);

        Path source = root.resolve("sample.bin");

        Files.write(source, data);

        // Upload using Reed-Solomon
        var metadata = engine.uploadErasureCoded(
                source, keyManager, 2);

        String fileId = metadata.getFileId();

        System.out.println("Network upload successful");
        System.out.println("File ID: " + fileId);

        MetadataManager manager = new MetadataManager(
                root.resolve("storage/metadata"));

        var manifest = manager.loadManifest(fileId);

        StorageHealthScanner scanner =
                new StorageHealthScanner(registry);

        var initialHealth = engine.inspectFileHealth(fileId);

        System.out.println("Initial health: " + initialHealth);

        check(initialHealth == StorageHealthStatus.HEALTHY,
                "Initial health check failed");

        // Delete a data shard through HTTP
        var chunk = manifest.getChunks().get(0);

        var dataNode = registry.getNode(chunk.getNodeId());

        dataNode.deleteChunk(fileId, chunk.getChunkIndex());

        System.out.println("Data shard deleted on "
                + chunk.getNodeId());

        // Corrupt a parity shard through HTTP
        var parity = manifest.getStripes()
                .get(0).parityChunks().get(1);

        var parityNode = registry.getNode(parity.getNodeId());

        byte[] corrupted;

        try (var input = parityNode.openChunk(
                fileId, parity.getChunkIndex())) {

            corrupted = input.readAllBytes();
        }

        corrupted[0] ^= 1;

        parityNode.deleteChunk(
                fileId, parity.getChunkIndex());

        parityNode.storeChunk(
                fileId,
                parity.getChunkIndex(),
                corrupted,
                corrupted.length
        );

        System.out.println("Parity shard corrupted on "
                + parity.getNodeId());

        System.out.println("\nAFTER FAILURE");

        var damaged = scanner.scan(manifest);

        for (var result : damaged) {

            System.out.println(
                    result.chunkIndex()
                            + " | " + result.nodeId()
                            + " | " + result.status()
                            + " | " + result.message()
            );
        }

        check(damaged.stream().anyMatch(r ->
                        r.chunkIndex() == chunk.getChunkIndex()
                                && r.status() == ChunkStatus.MISSING),
                "Missing shard not detected");

        check(damaged.stream().anyMatch(r ->
                        r.chunkIndex() == parity.getChunkIndex()
                                && r.status() == ChunkStatus.CORRUPTED),
                "Corrupted parity not detected");

        var degraded = engine.inspectFileHealth(fileId);

        System.out.println("File health: " + degraded);

        check(degraded == StorageHealthStatus.DEGRADED,
                "Expected degraded file");

        // Start automatic self-healing
        try (SelfHealingScheduler scheduler =
                     new SelfHealingScheduler(engine, 3)) {

            scheduler.start();

            System.out.println("\nWaiting for automatic repair...");

            long deadline = System.nanoTime()
                    + TimeUnit.SECONDS.toNanos(60);

            while (System.nanoTime() < deadline) {

                if (engine.inspectFileHealth(fileId)
                        == StorageHealthStatus.HEALTHY) {

                    break;
                }

                Thread.sleep(1000);
            }
        }

        // Verify restored shards
        System.out.println("\nAFTER REPAIR");

        var restored = scanner.scan(manifest);

        for (var result : restored) {

            System.out.println(
                    result.chunkIndex()
                            + " | " + result.nodeId()
                            + " | " + result.status()
            );
        }

        check(restored.size() == 4 &&
                        restored.stream().allMatch(r -> r.isHealthy()),
                "Some shards remain damaged");

        var finalHealth = engine.inspectFileHealth(fileId);

        check(finalHealth == StorageHealthStatus.HEALTHY,
                "Automatic repair failed");

        System.out.println("Final health: " + finalHealth);

        // Verify integrity
        check(engine.verifyEncrypted(fileId, keyManager),
                "File integrity failed");

        System.out.println("Integrity verified: true");

        // Download and compare
        Path destination = root.resolve("recovered.bin");

        engine.downloadEncrypted(
                fileId, destination, keyManager);

        check(Files.mismatch(source, destination) == -1,
                "Recovered file mismatch");

        System.out.println("Files identical: true");

        // Verify repair history
        var reports = engine.getRepairReportsByFile(fileId);

        check(reports.stream().anyMatch(r ->
                        r.successful() && r.repairedShards() == 2),
                "Successful repair report missing");

        System.out.println("\nREPAIR HISTORY");

        for (var report : reports) {

            System.out.println(
                    "Before: " + report.healthBefore()
                            + " | After: " + report.healthAfter()
                            + " | Repaired: " + report.repairedShards()
                            + " | Success: " + report.successful()
            );
        }

        // Cleanup
        engine.deleteEncrypted(fileId, keyManager);

        check(engine.listFiles().isEmpty(),
                "Metadata deletion failed");

        System.out.println(
                "\nALL NETWORK SELF-HEALING TESTS PASSED");
    }

    private static void check(
            boolean condition, String message) {

        if (!condition) {
            throw new AssertionError(message);
        }
    }
}