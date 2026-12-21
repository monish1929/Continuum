package tests;

import continuum.node.HttpStorageNode;
import continuum.node.NodeRegistry;
import continuum.allocation.RoundRobinAllocator;
import continuum.service.StorageEngine;
import continuum.service.MetadataManager;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Scanner;

public class NetworkDistributedTest {

    public static void main(String[] args) throws Exception {

        NodeRegistry registry = new NodeRegistry();

        registry.registerNode(
                new HttpStorageNode(
                        "node-1",
                        "http://localhost:8081"
                )
        );

        registry.registerNode(
                new HttpStorageNode(
                        "node-2",
                        "http://localhost:8082"
                )
        );

        registry.registerNode(
                new HttpStorageNode(
                        "node-3",
                        "http://localhost:8083"
                )
        );

        Path root = Files.createTempDirectory(
                "continuum-network-"
        );

        StorageEngine engine = new StorageEngine(
                root.resolve("storage"),
                4,
                registry,
                new RoundRobinAllocator()
        );

        Path source = root.resolve("sample.bin");

        Files.write(source, new byte[]{
                1, 2, 3, 4,
                5, 6, 7, 8,
                9, 10, 11, 12
        });

        // Test 1: Distributed upload

        var metadata = engine.uploadDistributed(source);

        System.out.println("Distributed upload successful");

        System.out.println(
                "File ID: " + metadata.getFileId()
        );

        MetadataManager manager = new MetadataManager(
                root.resolve("storage/metadata")
        );

        var manifest =
                manager.loadManifest(metadata.getFileId());

        for (var chunk : manifest.getChunks()) {

            System.out.println(
                    "Chunk " + chunk.getChunkIndex()
                            + " -> " + chunk.getNodeId()
            );
        }

        // Test 2: Integrity verification

        var report =
                engine.verifyFileParallel(metadata.getFileId());

        System.out.println(
                "All chunks healthy: " + report.isHealthy()
        );

        System.out.println(
                "Whole-file integrity: " +
                        engine.verify(metadata.getFileId())
        );

        // Test 3: Distributed download

        Path destination = root.resolve("recovered.bin");

        engine.download(
                metadata.getFileId(),
                destination
        );

        System.out.println(
                "Files identical: " +
                        (Files.mismatch(source, destination) == -1)
        );

        // Test 4: Node failure simulation

        try (Scanner scanner = new Scanner(System.in)) {

            System.out.println(
                    "\nStop Storage Node 2 in IntelliJ."
            );

            System.out.println(
                    "Press Enter after stopping the node."
            );

            scanner.nextLine();

            var failureReport =
                    engine.verifyFileParallel(metadata.getFileId());

            System.out.println("\nFailure report:");

            for (var result : failureReport.getResults()) {

                System.out.println(
                        "Chunk " + result.chunkIndex()
                                + " | " + result.status()
                                + " | " + result.message()
                );
            }

            System.out.println(
                    "Overall healthy: " +
                            failureReport.isHealthy()
            );

            // Test 5: Restart node

            System.out.println("\nRestart Storage Node 2.");

            System.out.println(
                    "Press Enter when the node is UP."
            );

            scanner.nextLine();

            var recoveredReport =
                    engine.verifyFileParallel(metadata.getFileId());

            System.out.println(
                    "Healthy after node restart: " +
                            recoveredReport.isHealthy()
            );

            if (!recoveredReport.isHealthy()) {

                throw new IllegalStateException(
                        "Node restart verification failed"
                );
            }

            // Test 6: Distributed deletion

            engine.delete(metadata.getFileId());

            System.out.println(
                    "Distributed deletion successful"
            );

            System.out.println(
                    "Remaining files: " +
                            engine.listFiles().size()
            );
        }
    }
}