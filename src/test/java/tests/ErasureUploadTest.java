package tests;

import continuum.node.NodeRegistry;
import continuum.node.LocalStorageNode;
import continuum.allocation.RoundRobinAllocator;
import continuum.service.StorageEngine;
import continuum.service.KeyManager;
import continuum.service.MetadataManager;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public class ErasureUploadTest {

    public static void main(String[] args) throws Exception {

        Path root = Files.createTempDirectory(
                "continuum-erasure-");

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
        Path keyStorePath =
                root.resolve("keys/continuum.p12");

        char[] password = "test-password".toCharArray();

        KeyManager keyManager = new KeyManager(
                keyStorePath, password
        );

        keyManager.initialize();

        // 4. Create sample file
        Path source = root.resolve("sample.bin");

        Files.write(source, new byte[]{
                1, 2, 3, 4,
                5, 6, 7, 8,
                9, 10
        });

        // 5. Upload with two parity shards
        var metadata = engine.uploadErasureCoded(
                source,
                keyManager,
                2
        );

        String fileId = metadata.getFileId();

        System.out.println("Erasure-coded upload successful");

        System.out.println("File ID: " + fileId);

        System.out.println("Original size: " +
                metadata.getFileSize());

        System.out.println("Total data chunks: " +
                metadata.getTotalChunks());

        // 6. Reload persistent metadata
        MetadataManager manager = new MetadataManager(
                root.resolve("storage/metadata")
        );

        var manifest = manager.loadManifest(fileId);

        System.out.println("Metadata version: " +
                manager.getMetadataVersion(fileId));

        System.out.println("Total stripes: " +
                manifest.getStripes().size());

        check(
                manifest.getStripes().size() == 2,
                "Incorrect stripe count"
        );

        for (var stripe : manifest.getStripes()) {

            System.out.println("\n-----------------------");

            System.out.println("Stripe: " +
                    stripe.stripeIndex());

            System.out.println("Data chunks: " +
                    stripe.dataChunkIndices());

            for (int index : stripe.dataChunkIndices()) {

                var chunk = manifest.getChunks().get(index);

                System.out.println(
                        "Data " + index
                                + " -> " + chunk.getNodeId()
                );
            }

            check(
                    stripe.parityShardCount() == 2,
                    "Incorrect parity count"
            );

            for (var parity : stripe.parityChunks()) {

                var node = registry.getNode(
                        parity.getNodeId());

                check(
                        node.chunkExists(
                                fileId,
                                parity.getChunkIndex()),
                        "Parity chunk missing"
                );

                System.out.println(
                        "Parity " + parity.getChunkIndex()
                                + " -> " + parity.getNodeId()
                );
            }
        }

        // 7. Reload encryption key
        KeyManager reader = new KeyManager(
                keyStorePath, password
        );

        check(
                reader.getKey(fileId) != null,
                "Encryption key missing"
        );

        System.out.println("\nKey persisted: true");

        // 8. Normal download
        Path normal = root.resolve("normal.bin");

        engine.downloadEncrypted(
                fileId,
                normal,
                reader
        );

        check(
                Files.mismatch(source, normal) == -1,
                "Normal download failed"
        );

        System.out.println("Normal download: PASSED");

        // 9. Simulate two storage node failures
        var node1 = registry.getNode("node-1");

        var node2 = registry.getNode("node-2");

        registry.removeNode("node-1");

        registry.removeNode("node-2");

        System.out.println(
                "\nNode-1 and Node-2 unavailable");

        try {

            Path recovered =
                    root.resolve("recovered.bin");

            engine.downloadEncrypted(
                    fileId,
                    recovered,
                    reader
            );

            check(
                    Files.mismatch(source, recovered) == -1,
                    "Two-node recovery failed"
            );

            System.out.println("Two-node recovery: PASSED");

            System.out.println("Original size: " +
                    Files.size(source));

            System.out.println("Recovered size: " +
                    Files.size(recovered));

            System.out.println("Files identical: true");

            // Verify file while nodes are unavailable
            boolean healthy =
                    engine.verifyEncrypted(fileId, reader);

            check(
                    healthy,
                    "Recovered file verification failed"
            );

            System.out.println(
                    "Recovered file verified: " + healthy);

            // 10. Simulate a third node failure
            var node3 = registry.getNode("node-3");

            registry.removeNode("node-3");

            System.out.println("\nNode-3 also unavailable");

            Path failed = root.resolve("failed.bin");

            try {

                boolean rejected = false;

                try {

                    engine.downloadEncrypted(
                            fileId,
                            failed,
                            reader
                    );

                } catch (IOException e) {

                    rejected = true;

                    System.out.println(
                            "Error: " + e.getMessage());
                }

                check(
                        rejected,
                        "Unrecoverable download was not rejected"
                );

                check(
                        !Files.exists(failed),
                        "Incomplete file was published"
                );

                System.out.println(
                        "Three-node failure rejected: PASSED");

                System.out.println(
                        "Incomplete file created: false");

            } finally {

                registry.registerNode(node3);
            }

        } finally {

            registry.registerNode(node1);

            registry.registerNode(node2);
        }

        System.out.println("\nAll nodes restored");

        // 11. Delete data and parity shards
        engine.deleteEncrypted(fileId, reader);

        for (var chunk : manifest.getChunks()) {

            var node = registry.getNode(chunk.getNodeId());

            check(
                    !node.chunkExists(
                            fileId,
                            chunk.getChunkIndex()),
                    "Data chunk not deleted"
            );
        }

        for (var stripe : manifest.getStripes()) {

            for (var parity : stripe.parityChunks()) {

                var node = registry.getNode(
                        parity.getNodeId());

                check(
                        !node.chunkExists(
                                fileId,
                                parity.getChunkIndex()),
                        "Parity chunk not deleted"
                );
            }
        }

        check(
                engine.listFiles().isEmpty(),
                "Metadata not deleted"
        );

        System.out.println(
                "Data and parity deletion: PASSED");

        System.out.println(
                "Remaining files: " + engine.listFiles().size());

        System.out.println(
                "\nALL ERASURE CODING TESTS PASSED");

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
