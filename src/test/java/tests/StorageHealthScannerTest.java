package tests;

import continuum.node.NodeRegistry;
import continuum.node.LocalStorageNode;
import continuum.allocation.RoundRobinAllocator;

import continuum.service.StorageEngine;
import continuum.service.KeyManager;
import continuum.service.MetadataManager;
import continuum.service.StorageHealthScanner;
import continuum.service.FileHealthAnalyzer;

import continuum.model.ChunkStatus;
import continuum.model.StorageHealthStatus;

import java.nio.file.Files;
import java.nio.file.Path;

public class StorageHealthScannerTest {

    public static void main(String[] args) throws Exception {

        Path root = Files.createTempDirectory(
                "continuum-health-scanner-");

        NodeRegistry registry = new NodeRegistry();

        // 1. Register three storage nodes
        for (int i = 1; i <= 3; i++) {

            registry.registerNode(
                    new LocalStorageNode(
                            "node-" + i,
                            root.resolve("node-" + i)
                    )
            );
        }

        // 2. Initialize StorageEngine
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

        // 5. Upload with replication factor 2
        var metadata = engine.uploadEncrypted(
                source, keyManager, 2
        );

        String fileId = metadata.getFileId();

        MetadataManager manager = new MetadataManager(
                root.resolve("storage/metadata")
        );

        var manifest = manager.loadManifest(fileId);

        StorageHealthScanner scanner =
                new StorageHealthScanner(registry);

        FileHealthAnalyzer analyzer =
                new FileHealthAnalyzer();

        // 6. Scan healthy storage
        System.out.println("BEFORE FAILURE");

        var before = scanner.scan(manifest);

        for (var result : before) {

            System.out.println(
                    "Chunk " + result.chunkIndex()
                            + " | " + result.nodeId()
                            + " | " + result.status()
            );
        }

        check(
                before.size() == 6 &&
                        before.stream().allMatch(r -> r.isHealthy()),
                "Initial health scan failed"
        );

        check(
                engine.inspectFileHealth(fileId)
                        == StorageHealthStatus.HEALTHY,
                "Initial engine health incorrect"
        );

        // 7. Corrupt primary copy of chunk 0
        var chunk0 = manifest.getChunks().get(0);

        var primary = registry.getNode(chunk0.getNodeId());

        byte[] corrupted;

        try (var input = primary.openChunk(fileId, 0)) {

            corrupted = input.readAllBytes();
        }

        corrupted[12] ^= 1;

        primary.deleteChunk(fileId, 0);

        primary.storeChunk(
                fileId,
                0,
                corrupted,
                corrupted.length
        );

        // 8. Delete replica of chunk 1
        var chunk1 = manifest.getChunks().get(1);

        String replicaId =
                chunk1.getReplicaNodeIds().get(0);

        registry.getNode(replicaId)
                .deleteChunk(fileId, 1);

        // 9. Scan after failures
        System.out.println("\nAFTER FAILURE");

        var after = scanner.scan(manifest);

        int healthy = 0;
        int corruptedCount = 0;
        int missing = 0;
        int errors = 0;

        for (var result : after) {

            System.out.println(
                    "Chunk " + result.chunkIndex()
                            + " | " + result.nodeId()
                            + " | " + result.status()
                            + " | " + result.message()
            );

            switch (result.status()) {

                case HEALTHY -> healthy++;
                case CORRUPTED -> corruptedCount++;
                case MISSING -> missing++;
                case ERROR -> errors++;
            }
        }

        System.out.println("\nHEALTH SUMMARY");

        System.out.println("Healthy: " + healthy);
        System.out.println("Corrupted: " + corruptedCount);
        System.out.println("Missing: " + missing);
        System.out.println("Errors: " + errors);

        check(healthy == 4, "Incorrect healthy count");

        check(corruptedCount == 1,
                "Incorrect corrupted count");

        check(missing == 1,
                "Incorrect missing count");

        check(errors == 0,
                "Unexpected errors");

        check(
                after.stream().anyMatch(r ->
                        r.chunkIndex() == 0 &&
                                r.nodeId().equals(chunk0.getNodeId()) &&
                                r.status() == ChunkStatus.CORRUPTED),
                "Corrupted primary not identified"
        );

        check(
                after.stream().anyMatch(r ->
                        r.chunkIndex() == 1 &&
                                r.nodeId().equals(replicaId) &&
                                r.status() == ChunkStatus.MISSING),
                "Missing replica not identified"
        );

        // 10. Confirm file is still recoverable
        boolean recoverable =
                engine.verifyEncrypted(fileId, keyManager);

        check(recoverable,
                "File should remain recoverable");

        System.out.println(
                "File recoverable: " + recoverable);

        System.out.println("\nHEALTH SCANNER TEST PASSED");

        // 11. Analyze file health
        var initialHealth =
                analyzer.analyze(manifest, before);

        var currentHealth =
                analyzer.analyze(manifest, after);

        System.out.println("\nFILE HEALTH REPORT");

        System.out.println("Before failure: " + initialHealth);

        System.out.println("After failure: " + currentHealth);

        check(
                initialHealth == StorageHealthStatus.HEALTHY,
                "Incorrect initial health"
        );

        check(
                currentHealth == StorageHealthStatus.DEGRADED,
                "Incorrect degraded health"
        );

        // 12. Inspect health through StorageEngine
        System.out.println("\nSTARTING SELF-HEALING");

        var engineHealth =
                engine.inspectFileHealth(fileId);

        System.out.println("Engine health: " + engineHealth);

        check(
                engineHealth == StorageHealthStatus.DEGRADED,
                "Engine failed to detect degradation"
        );

        // 13. Trigger repair through StorageEngine
        int repairedCount = engine.repairFile(fileId);

        System.out.println(
                "Total repaired copies: " + repairedCount);

        check(
                repairedCount == 2,
                "Expected two repaired copies"
        );

        // 14. Scan storage after repair
        var afterRepair = scanner.scan(manifest);

        System.out.println("\nAFTER REPAIR");

        for (var result : afterRepair) {

            System.out.println(
                    "Chunk " + result.chunkIndex()
                            + " | " + result.nodeId()
                            + " | " + result.status()
            );
        }

        check(
                afterRepair.size() == 6 &&
                        afterRepair.stream()
                                .allMatch(r -> r.isHealthy()),
                "Some copies are still damaged"
        );

        // 15. Verify repaired file health
        var repairedHealth =
                engine.inspectFileHealth(fileId);

        System.out.println(
                "\nFile health after repair: " + repairedHealth);

        check(
                repairedHealth == StorageHealthStatus.HEALTHY,
                "File is still degraded"
        );

        // 16. Confirm original file integrity
        check(
                engine.verifyEncrypted(fileId, keyManager),
                "Recovered file integrity failed"
        );

        System.out.println("File integrity verified: true");

        // 17. Download and compare original file
        Path destination = root.resolve("recovered.bin");

        engine.downloadEncrypted(
                fileId,
                destination,
                keyManager
        );

        check(
                Files.mismatch(source, destination) == -1,
                "Recovered file differs from original"
        );

        System.out.println("Files identical: true");

        // 18. Test repair idempotency
        int secondRepair = engine.repairFile(fileId);

        check(
                secondRepair == 0,
                "Healthy copies should not be rewritten"
        );

        System.out.println(
                "Second repair count: " + secondRepair);

        // 19. Cleanup
        engine.deleteEncrypted(fileId, keyManager);

        check(
                engine.listFiles().isEmpty(),
                "Metadata deletion failed"
        );

        System.out.println(
                "\nSELF-HEALING TEST PASSED");
    }

    private static void check(
            boolean condition,
            String message) {

        if (!condition) {

            throw new AssertionError(message);
        }
    }
}