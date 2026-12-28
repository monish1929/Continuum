package tests;

import continuum.node.NodeRegistry;
import continuum.node.LocalStorageNode;
import continuum.allocation.RoundRobinAllocator;

import continuum.service.StorageEngine;
import continuum.service.KeyManager;
import continuum.service.MetadataManager;
import continuum.service.SelfHealingScheduler;

import continuum.model.StorageHealthStatus;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

public class SelfHealingSchedulerTest {

    public static void main(String[] args) throws Exception {

        Path root = Files.createTempDirectory(
                "continuum-scheduler-");

        NodeRegistry registry = new NodeRegistry();

        // 1. Register storage nodes
        for (int i = 1; i <= 3; i++) {

            registry.registerNode(
                    new LocalStorageNode(
                            "node-" + i,
                            root.resolve("node-" + i)
                    )
            );
        }

        // 2. Initialize storage engine
        StorageEngine engine = new StorageEngine(
                root.resolve("storage"),
                4,
                registry,
                new RoundRobinAllocator()
        );

        // 3. Initialize KeyManager
        KeyManager keyManager = new KeyManager(
                root.resolve("keys/continuum.p12"),
                "test-password".toCharArray()
        );

        keyManager.initialize();

        // 4. Create sample file
        Path source = root.resolve("sample.bin");

        Files.write(source, new byte[]{
                1, 2, 3, 4,
                5, 6, 7, 8,
                9, 10, 11, 12
        });

        // 5. Upload replicated file
        var metadata = engine.uploadEncrypted(
                source, keyManager, 2
        );

        String fileId = metadata.getFileId();

        MetadataManager manager = new MetadataManager(
                root.resolve("storage/metadata")
        );

        var manifest = manager.loadManifest(fileId);

        System.out.println("Upload successful");

        System.out.println("Initial health: " +
                engine.inspectFileHealth(fileId));

        check(
                engine.inspectFileHealth(fileId)
                        == StorageHealthStatus.HEALTHY,
                "Initial file health incorrect"
        );

        // 6. Delete primary chunk
        var chunk = manifest.getChunks().get(0);

        var node = registry.getNode(chunk.getNodeId());

        node.deleteChunk(
                fileId,
                chunk.getChunkIndex()
        );

        System.out.println("\nPrimary chunk deleted");

        System.out.println("Health after failure: " +
                engine.inspectFileHealth(fileId));

        check(
                engine.inspectFileHealth(fileId)
                        == StorageHealthStatus.DEGRADED,
                "Failure was not detected"
        );

        // 7. Start automatic background repair
        try (SelfHealingScheduler scheduler =
                     new SelfHealingScheduler(engine, 3)) {

            scheduler.start();

            check(
                    scheduler.isRunning(),
                    "Scheduler did not start"
            );

            System.out.println(
                    "\nWaiting for automatic repair...");

            // Wait up to 15 seconds for background repair
            long deadline = System.nanoTime()
                    + TimeUnit.SECONDS.toNanos(15);

            while (System.nanoTime() < deadline) {

                if (engine.inspectFileHealth(fileId)
                        == StorageHealthStatus.HEALTHY) {

                    break;
                }

                Thread.sleep(500);
            }

            // 8. Verify automatic recovery
            var finalHealth =
                    engine.inspectFileHealth(fileId);

            System.out.println(
                    "\nHealth after automatic repair: "
                            + finalHealth);

            check(
                    finalHealth == StorageHealthStatus.HEALTHY,
                    "Automatic repair failed"
            );

            boolean restored = node.chunkExists(
                    fileId,
                    chunk.getChunkIndex()
            );

            System.out.println(
                    "Missing chunk restored: " + restored);

            check(
                    restored,
                    "Missing chunk was not restored"
            );

            // 9. Verify file integrity
            boolean verified = engine.verifyEncrypted(
                    fileId, keyManager
            );

            System.out.println(
                    "File integrity verified: " + verified);

            check(verified, "Integrity verification failed");

            // 10. Download recovered file
            Path destination = root.resolve("recovered.bin");

            engine.downloadEncrypted(
                    fileId,
                    destination,
                    keyManager
            );

            boolean identical =
                    Files.mismatch(source, destination) == -1;

            System.out.println(
                    "Files identical: " + identical);

            check(identical, "Recovered file mismatch");
        }

        // Scheduler automatically closes here
        System.out.println("\n========= REPAIR HISTORY =========");

        var reports = engine.getRepairReports();

        for (var report : reports) {

            System.out.println("File ID: " + report.fileId());

            System.out.println("Timestamp: " + report.timestamp());

            System.out.println("Health before: " +
                    report.healthBefore());

            System.out.println("Health after: " +
                    report.healthAfter());

            System.out.println("Repaired shards: " +
                    report.repairedShards());

            System.out.println("Successful: " +
                    report.successful());

            System.out.println("Message: " +
                    report.message());

            System.out.println("------------------------------");
        }

        System.out.println("Successful repairs: " +
                engine.getSuccessfulRepairCount());

        System.out.println("Failed repairs: " +
                engine.getFailedRepairCount());

        check(
                engine.getSuccessfulRepairCount() == 1,
                "Incorrect successful repair count"
        );

        check(
                engine.getFailedRepairCount() == 0,
                "Unexpected repair failure"
        );

        check(
                reports.get(0).repairedShards() == 1,
                "Incorrect repaired shard count"
        );

        System.out.println("REPAIR REPORT TEST PASSED");
        engine.deleteEncrypted(fileId, keyManager);

        System.out.println(
                "\nAUTOMATIC SELF-HEALING TEST PASSED");
    }

    private static void check(
            boolean condition,
            String message) {

        if (!condition) {

            throw new AssertionError(message);
        }
    }
}
