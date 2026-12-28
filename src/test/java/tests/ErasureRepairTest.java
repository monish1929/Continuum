package tests;

import continuum.node.NodeRegistry;
import continuum.node.LocalStorageNode;
import continuum.allocation.RoundRobinAllocator;

import continuum.service.StorageEngine;
import continuum.service.KeyManager;
import continuum.service.MetadataManager;
import continuum.service.StorageHealthScanner;
import continuum.service.FileHealthAnalyzer;
import continuum.service.ErasureRepairService;

import continuum.model.StorageHealthStatus;
import continuum.model.ChunkStatus;

import java.nio.file.Files;
import java.nio.file.Path;

public class ErasureRepairTest {

    public static void main(String[] args) throws Exception {

        Path root = Files.createTempDirectory(
                "continuum-erasure-repair-");

        // 1. Register four storage nodes
        NodeRegistry registry = new NodeRegistry();

        for (int i = 1; i <= 4; i++) {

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

        // 4. Create sample data
        Path source = root.resolve("sample.bin");

        Files.write(source, new byte[]{
                1, 2, 3, 4,
                5, 6, 7, 8
        });

        // 5. Upload with two parity shards
        var metadata = engine.uploadErasureCoded(
                source, keyManager, 2
        );

        String fileId = metadata.getFileId();

        MetadataManager manager = new MetadataManager(
                root.resolve("storage/metadata")
        );

        var manifest = manager.loadManifest(fileId);

        // Initialize V5 services
        StorageHealthScanner scanner =
                new StorageHealthScanner(registry);

        FileHealthAnalyzer analyzer =
                new FileHealthAnalyzer();

        ErasureRepairService repairService =
                new ErasureRepairService(registry);

        // 6. Initial health scan
        System.out.println("BEFORE FAILURE");

        var before = scanner.scan(manifest);

        for (var result : before) {

            System.out.println(
                    "Shard " + result.chunkIndex()
                            + " | " + result.nodeId()
                            + " | " + result.status()
            );
        }

        var initialHealth = analyzer.analyze(
                manifest, before
        );

        System.out.println("File health: " + initialHealth);

        check(
                initialHealth == StorageHealthStatus.HEALTHY,
                "Initial file health incorrect"
        );

        check(before.size() == 4, "Expected four shards");

        // 7. Delete first data shard
        var dataChunk = manifest.getChunks().get(0);

        var dataNode = registry.getNode(
                dataChunk.getNodeId());

        dataNode.deleteChunk(
                fileId,
                dataChunk.getChunkIndex()
        );

        // 8. Corrupt second parity shard
        var stripe = manifest.getStripes().get(0);

        var parity = stripe.parityChunks().get(1);

        var parityNode = registry.getNode(
                parity.getNodeId());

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

        // 9. Scan after failure
        System.out.println("\nAFTER FAILURE");

        var after = scanner.scan(manifest);

        for (var result : after) {

            System.out.println(
                    "Shard " + result.chunkIndex()
                            + " | " + result.nodeId()
                            + " | " + result.status()
            );
        }

        check(
                after.stream().anyMatch(r ->
                        r.chunkIndex() == dataChunk.getChunkIndex()
                                && r.status() == ChunkStatus.MISSING),
                "Missing data shard not detected"
        );

        check(
                after.stream().anyMatch(r ->
                        r.chunkIndex() == parity.getChunkIndex()
                                && r.status() == ChunkStatus.CORRUPTED),
                "Corrupted parity shard not detected"
        );

        var degradedHealth = analyzer.analyze(
                manifest, after
        );

        System.out.println("File health: " + degradedHealth);

        check(
                degradedHealth == StorageHealthStatus.DEGRADED,
                "File should be degraded"
        );

        // 10. Perform automatic repair
        System.out.println("\nSTARTING ERASURE REPAIR");

        int repairedCount = engine.repairFile(fileId);

        System.out.println(
                "Repaired shards: " + repairedCount);

        check(
                repairedCount == 2,
                "Expected two repaired shards"
        );

        // 11. Scan after repair
        System.out.println("\nAFTER REPAIR");

        var afterRepair = scanner.scan(manifest);

        for (var result : afterRepair) {

            System.out.println(
                    "Shard " + result.chunkIndex()
                            + " | " + result.nodeId()
                            + " | " + result.status()
            );
        }

        var repairedHealth = analyzer.analyze(
                manifest, afterRepair
        );

        System.out.println("File health: " + repairedHealth);

        check(
                repairedHealth == StorageHealthStatus.HEALTHY,
                "Repair did not restore file health"
        );

        check(
                afterRepair.stream().allMatch(r -> r.isHealthy()),
                "Some shards are still damaged"
        );

        // 12. Verify original file integrity
        boolean verified = engine.verifyEncrypted(
                fileId, keyManager
        );

        check(verified, "File integrity verification failed");

        System.out.println(
                "File integrity verified: " + verified);

        // 13. Download and compare original file
        Path destination = root.resolve("recovered.bin");

        engine.downloadEncrypted(
                fileId,
                destination,
                keyManager
        );

        boolean identical =
                Files.mismatch(source, destination) == -1;

        check(identical, "Recovered file mismatch");

        System.out.println("Files identical: " + identical);

        // 14. Test idempotency
        int secondRepair = engine.repairFile(fileId);

        check(
                secondRepair == 0,
                "Healthy shards should not be rewritten"
        );

        System.out.println(
                "Second repair count: " + secondRepair);

        // 15. Cleanup
        engine.deleteEncrypted(fileId, keyManager);

        System.out.println("\nERASURE SELF-HEALING TEST PASSED");
    }

    private static void check(
            boolean condition,
            String message) {

        if (!condition) {

            throw new AssertionError(message);
        }
    }
}
