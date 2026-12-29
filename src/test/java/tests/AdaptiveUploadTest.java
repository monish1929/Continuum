package tests;

import continuum.allocation.RoundRobinAllocator;
import continuum.model.ProtectionPolicy;
import continuum.node.LocalStorageNode;
import continuum.node.NodeRegistry;
import continuum.service.KeyManager;
import continuum.service.MetadataManager;
import continuum.service.StorageEngine;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;

public class AdaptiveUploadTest {

    public static void main(String[] args)
            throws Exception {

        Path root = Files.createTempDirectory(
                "continuum-adaptive-");

        NodeRegistry registry = new NodeRegistry();

        for (int i = 1; i <= 4; i++) {

            registry.registerNode(
                    new LocalStorageNode(
                            "node-" + i,
                            root.resolve("node-" + i)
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

        MetadataManager manager = new MetadataManager(
                root.resolve("storage/metadata")
        );

        Path source = root.resolve("sample.bin");

        byte[] data = new byte[2 * 1024 * 1024];

        new Random(42).nextBytes(data);

        Files.write(source, data);

        // Test all protection policies
        for (ProtectionPolicy policy :
                ProtectionPolicy.values()) {

            System.out.println(
                    "\n==========================");

            System.out.println("Testing: " + policy);

            var metadata = engine.uploadAdaptive(
                    source,
                    keyManager,
                    policy
            );

            String fileId = metadata.getFileId();

            var manifest = manager.loadManifest(fileId);

            System.out.println("Upload successful");

            System.out.println("File ID: " + fileId);

            System.out.println("Data chunks: " +
                    manifest.getChunks().size());

            System.out.println("Stripes: " +
                    manifest.getStripes().size());

            switch (policy) {

                case HIGH -> {

                    check(
                            manifest.getStripes().isEmpty(),
                            "Unexpected parity stripes"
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
                                    .parityChunks()
                                    .size() == 2,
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
                                    .parityChunks()
                                    .size() == 1,
                            "Expected one parity shard"
                    );
                }
            }

            // Verify integrity
            check(
                    engine.verifyEncrypted(fileId, keyManager),
                    "Integrity verification failed"
            );

            System.out.println("Integrity verified: true");

            // Download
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

            // Delete
            engine.deleteEncrypted(fileId, keyManager);

            System.out.println("Deletion successful");

            System.out.println(policy + " TEST PASSED");
        }

        // Insufficient nodes test
        System.out.println(
                "\nTESTING INSUFFICIENT NODES");

        registry.removeNode("node-4");

        try {

            engine.uploadAdaptive(
                    source,
                    keyManager,
                    ProtectionPolicy.MEDIUM
            );

            throw new AssertionError(
                    "Upload should have been rejected");

        } catch (java.io.IOException e) {

            if (!"Insufficient eligible storage nodes"
                    .equals(e.getMessage())) {
                throw e;
            }

            System.out.println("Expected error: " +
                    e.getMessage());

            System.out.println(
                    "Insufficient nodes test: PASSED");
        }

        check(
                engine.listFiles().isEmpty(),
                "Unexpected remaining files"
        );

        System.out.println("\nRemaining files: 0");

        System.out.println(
                "ALL ADAPTIVE UPLOAD TESTS PASSED");
    }

    private static void check(
            boolean condition,
            String message) {

        if (!condition) {
            throw new AssertionError(message);
        }
    }
}