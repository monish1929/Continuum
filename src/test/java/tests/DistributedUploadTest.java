package tests;

import continuum.node.NodeRegistry;
import continuum.node.LocalStorageNode;
import continuum.allocation.RoundRobinAllocator;
import continuum.service.StorageEngine;
import continuum.service.MetadataManager;

import java.nio.file.Files;
import java.nio.file.Path;

public class DistributedUploadTest {

        public static void main(String[] args) throws Exception {

                Path root = Files.createTempDirectory(
                                "continuum-distributed-");

                NodeRegistry registry = new NodeRegistry();

                for (int i = 1; i <= 3; i++) {

                        registry.registerNode(
                                        new LocalStorageNode(
                                                        "node-" + i,
                                                        root.resolve("nodes/node-" + i)));
                }

                StorageEngine engine = new StorageEngine(
                                root.resolve("storage"),
                                4,
                                registry,
                                new RoundRobinAllocator());

                Path source = root.resolve("sample.bin");

                Files.write(source, new byte[] {
                                1, 2, 3, 4,
                                5, 6, 7, 8,
                                9, 10, 11, 12
                });

                var metadata = engine.uploadDistributed(source);

                MetadataManager manager = new MetadataManager(
                                root.resolve("storage/metadata"));

                var manifest = manager.loadManifest(metadata.getFileId());

                System.out.println(
                                "File ID: " + metadata.getFileId());

                System.out.println(
                                "Manifest version: " +
                                                manager.getMetadataVersion(metadata.getFileId()));

                System.out.println(
                                "Total chunks: " + metadata.getTotalChunks());

                for (var chunk : manifest.getChunks()) {

                        var node = registry.getNode(chunk.getNodeId());

                        boolean exists = node.chunkExists(
                                        metadata.getFileId(),
                                        chunk.getChunkIndex());

                        System.out.println(
                                        "Chunk " + chunk.getChunkIndex()
                                                        + " -> " + chunk.getNodeId()
                                                        + " | Exists: " + exists);
                }

                System.out.println("Test storage: " + root);
                System.out.println("\nBefore failure:");

                var healthyReport = engine.verifyFileParallel(metadata.getFileId());

                System.out.println("Healthy: " + healthyReport.isHealthy());
                System.out.println(
                                "Whole-file integrity: " +
                                                engine.verify(metadata.getFileId()));

                // Corrupt chunk 1
                Files.write(
                                root.resolve("nodes/node-2")
                                                .resolve(metadata.getFileId())
                                                .resolve("chunk_1.bin"),

                                new byte[] { 0, 0, 0, 0 });

                // Delete chunk 2
                registry.getNode("node-3").deleteChunk(
                                metadata.getFileId(),
                                2);

                System.out.println("\nAfter failure:");

                var report = engine.verifyFileParallel(metadata.getFileId());

                for (var result : report.getResults()) {

                        System.out.println(
                                        "Chunk " + result.chunkIndex()
                                                        + " | " + result.status()
                                                        + " | " + result.message());
                }

                System.out.println(
                                "Overall healthy: " + report.isHealthy());
                try {

                        System.out.println(
                                        "Whole-file integrity: " +
                                                        engine.verify(metadata.getFileId()));

                } catch (java.nio.file.NoSuchFileException e) {

                        System.out.println(
                                        "Whole-file verification failed: Missing chunk");
                }
                engine.delete(metadata.getFileId());

                System.out.println("Distributed deletion successful");

                System.out.println(
                                "Remaining files: " + engine.listFiles().size());

                for (var chunk : manifest.getChunks()) {

                        var node = registry.getNode(chunk.getNodeId());

                        System.out.println(
                                        "Chunk " + chunk.getChunkIndex() +
                                                        " exists: " +
                                                        node.chunkExists(
                                                                        metadata.getFileId(),
                                                                        chunk.getChunkIndex()));
                }
        }

}
