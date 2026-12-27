package tests;

import continuum.node.NodeRegistry;
import continuum.node.HttpStorageNode;
import continuum.allocation.RoundRobinAllocator;
import continuum.service.StorageEngine;
import continuum.service.KeyManager;
import continuum.service.MetadataManager;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;
import java.util.Scanner;

public class NetworkErasureTest {

    public static void main(String[] args) throws Exception {

        Path root = Files.createTempDirectory(
                "continuum-network-erasure-");

        // 1. Register actual HTTP storage nodes
        NodeRegistry registry = new NodeRegistry();

        for (int i = 1; i <= 4; i++) {

            registry.registerNode(
                    new HttpStorageNode(
                            "node-" + i,
                            "http://127.0.0.1:" + (19080 + i)
                    )
            );
        }

        // 2. Initialize storage engine
        StorageEngine engine = new StorageEngine(
                root.resolve("storage"),
                4 * 1024 * 1024,
                registry,
                new RoundRobinAllocator()
        );

        // 3. Initialize KeyManager
        KeyManager keyManager = new KeyManager(
                root.resolve("keys/continuum.p12"),
                "test-password".toCharArray()
        );

        keyManager.initialize();

        // 4. Generate a sample file larger than 4 MiB
        byte[] data = new byte[4 * 1024 * 1024 + 123];

        new Random(42).nextBytes(data);

        Path source = root.resolve("sample.bin");

        Files.write(source, data);

        // 5. Upload using two parity shards
        var metadata = engine.uploadErasureCoded(
                source,
                keyManager,
                2
        );

        String fileId = metadata.getFileId();

        System.out.println(
                "Network erasure upload successful");

        System.out.println("File ID: " + fileId);

        System.out.println("File size: " +
                metadata.getFileSize());

        MetadataManager manager = new MetadataManager(
                root.resolve("storage/metadata")
        );

        var manifest = manager.loadManifest(fileId);

        // Display data and parity placement
        for (var chunk : manifest.getChunks()) {

            System.out.println(
                    "Data " + chunk.getChunkIndex()
                            + " -> " + chunk.getNodeId()
            );
        }

        for (var stripe : manifest.getStripes()) {

            for (var parity : stripe.parityChunks()) {

                System.out.println(
                        "Parity " + parity.getChunkIndex()
                                + " -> " + parity.getNodeId()
                );
            }
        }

        // 6. Normal download
        Path normal = root.resolve("normal.bin");

        engine.downloadEncrypted(
                fileId,
                normal,
                keyManager
        );

        check(
                Files.mismatch(source, normal) == -1,
                "Normal network download failed"
        );

        System.out.println("Normal download: PASSED");

        try (Scanner scanner = new Scanner(System.in)) {

            // 7. Actual network failure
            System.out.println(
                    "\nStop Docker nodes 1 and 2.");

            System.out.println(
                    "Press Enter after stopping both containers.");

            scanner.nextLine();

            Path recovered = root.resolve("recovered.bin");

            long start = System.nanoTime();

            engine.downloadEncrypted(
                    fileId,
                    recovered,
                    keyManager
            );

            long end = System.nanoTime();

            check(
                    Files.mismatch(source, recovered) == -1,
                    "Network erasure recovery failed"
            );

            System.out.println(
                    "Two-node network recovery: PASSED");

            System.out.println(
                    "Original size: " + Files.size(source));

            System.out.println(
                    "Recovered size: " + Files.size(recovered));

            System.out.println("Files identical: true");

            System.out.printf(
                    "Recovery download time: %.2f ms%n",
                    (end - start) / 1_000_000.0
            );

            check(
                    engine.verifyEncrypted(fileId, keyManager),
                    "Recovery verification failed"
            );

            System.out.println(
                    "Recovered file verified: true");

            // 8. Restore storage nodes
            System.out.println(
                    "\nRestart Docker nodes 1 and 2.");

            System.out.println(
                    "Press Enter when both nodes are UP.");

            scanner.nextLine();

            // 9. Delete data and parity
            engine.deleteEncrypted(
                    fileId, keyManager);

            check(
                    engine.listFiles().isEmpty(),
                    "Metadata deletion failed"
            );

            for (var chunk : manifest.getChunks()) {

                check(
                        !registry.getNode(chunk.getNodeId())
                                .chunkExists(
                                        fileId,
                                        chunk.getChunkIndex()),
                        "Data chunk not deleted"
                );
            }

            for (var stripe : manifest.getStripes()) {

                for (var parity : stripe.parityChunks()) {

                    check(
                            !registry.getNode(parity.getNodeId())
                                    .chunkExists(
                                            fileId,
                                            parity.getChunkIndex()),
                            "Parity chunk not deleted"
                    );
                }
            }

            System.out.println(
                    "Network deletion successful");

            System.out.println(
                    "ALL NETWORK ERASURE TESTS PASSED");
        }
    }

    private static void check(
            boolean condition,
            String message) {

        if (!condition) {

            throw new AssertionError(message);
        }
    }
}