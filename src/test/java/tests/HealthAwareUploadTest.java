package tests;

import continuum.node.*;
import continuum.allocation.RoundRobinAllocator;
import continuum.service.StorageEngine;
import continuum.service.MetadataManager;

import java.nio.file.Files;
import java.nio.file.Path;

public class HealthAwareUploadTest {

    public static void main(String[] args) throws Exception {

        NodeRegistry registry = new NodeRegistry();

        for (int i = 1; i <= 3; i++) {

            registry.registerNode(
                    new HttpStorageNode(
                            "node-" + i,
                            "http://localhost:" + (8080 + i)
                    )
            );
        }

        Path root = Files.createTempDirectory(
                "continuum-health-aware-"
        );

        StorageEngine engine = new StorageEngine(
                root.resolve("storage"),
                4,
                registry,
                new RoundRobinAllocator()
        );

        Path source = root.resolve("sample.bin");

        Files.write(source, new byte[12]);

        try (NodeHealthMonitor monitor =
                     new NodeHealthMonitor(registry)) {

            monitor.start();

            // Wait for initial health checks
            long deadline = System.nanoTime()
                    + 20_000_000_000L;

            while (registry.getAllNodes().stream().anyMatch(
                    node -> monitor.getStatus(node.getNodeId())
                            == NodeHealthStatus.UNKNOWN)) {

                if (System.nanoTime() >= deadline) {
                    throw new IllegalStateException(
                            "Health check timed out"
                    );
                }

                Thread.sleep(200);
            }

            for (var node : registry.getAllNodes()) {

                System.out.println(
                        node.getNodeId() + " : " +
                                monitor.getStatus(node.getNodeId())
                );
            }

            var metadata =
                    engine.uploadDistributed(source, monitor);

            MetadataManager manager = new MetadataManager(
                    root.resolve("storage/metadata")
            );

            var manifest =
                    manager.loadManifest(metadata.getFileId());

            System.out.println("\nStorage allocation:");

            for (var chunk : manifest.getChunks()) {

                System.out.println(
                        "Chunk " + chunk.getChunkIndex()
                                + " -> " + chunk.getNodeId()
                );
            }

            engine.delete(metadata.getFileId());
        }
    }
}