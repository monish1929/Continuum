package tests;

import continuum.node.NodeRegistry;
import continuum.node.LocalStorageNode;
import continuum.allocation.RoundRobinAllocator;
import continuum.service.StorageEngine;
import continuum.service.KeyManager;
import continuum.service.MetadataManager;
import continuum.util.HashUtils;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public class ReplicatedUploadTest {

    public static void main(String[] args) throws Exception {

        Path root = Files.createTempDirectory(
                "continuum-replicated-upload-");

        // 1. Register storage nodes
        NodeRegistry registry = new NodeRegistry();

        for (int i = 1; i <= 3; i++) {

            registry.registerNode(
                    new LocalStorageNode(
                            "node-" + i,
                            root.resolve("nodes/node-" + i)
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
                9, 10, 11, 12
        });

        // 5. Perform replicated encrypted upload
        var metadata = engine.uploadEncrypted(
                source,
                keyManager,
                2
        );

        String fileId = metadata.getFileId();

        System.out.println("Replicated upload successful");

        System.out.println("File ID: " + fileId);

        // 6. Verify metadata
        MetadataManager manager = new MetadataManager(
                root.resolve("storage/metadata")
        );

        System.out.println("Metadata version: " +
                manager.getMetadataVersion(fileId));

        var manifest = manager.loadManifest(fileId);

        for (var chunk : manifest.getChunks()) {

            System.out.println("----------------------");

            System.out.println(
                    "Chunk: " + chunk.getChunkIndex());

            System.out.println(
                    "Primary: " + chunk.getNodeId());

            System.out.println(
                    "Replicas: " + chunk.getReplicaNodeIds());

            check(
                    chunk.getReplicationFactor() == 2,
                    "Incorrect replication factor"
            );

            for (String nodeId : chunk.getAllNodeIds()) {

                var node = registry.getNode(nodeId);

                byte[] stored;

                try (var input = node.openChunk(
                        fileId, chunk.getChunkIndex())) {

                    stored = input.readAllBytes();
                }

                check(
                        HashUtils.sha256(stored)
                                .equalsIgnoreCase(chunk.getChunkHash()),
                        "Stored chunk hash mismatch"
                );

                System.out.println(
                        nodeId + " | Stored size: " + stored.length
                );
            }
        }

        // 7. Verify key persistence
        KeyManager reader = new KeyManager(
                keyStorePath, password
        );

        var key = reader.getKey(fileId);

        check(key != null, "Encryption key missing");

        System.out.println("\nKey persisted: true");

        System.out.println("Key algorithm: " +
                key.getAlgorithm());

        System.out.println("Key size: " +
                key.getEncoded().length * 8 + " bits");

        // 8. Normal encrypted download
        Path destination =
                root.resolve("recovered.bin");

        engine.downloadEncrypted(
                fileId,
                destination,
                reader
        );

        check(
                Files.mismatch(source, destination) == -1,
                "Normal download data mismatch"
        );

        System.out.println("\nNormal download successful");

        System.out.println("Files identical: true");

        // 9. Simulate primary node failure
        var failedNode = registry.getNode("node-1");

        registry.removeNode("node-1");

        System.out.println("\nNode-1 unavailable");

        try {

            Path fallbackDestination =
                    root.resolve("replica-recovered.bin");

            engine.downloadEncrypted(
                    fileId,
                    fallbackDestination,
                    reader
            );

            check(
                    Files.mismatch(source, fallbackDestination) == -1,
                    "Fallback download data mismatch"
            );

            System.out.println("Fallback download successful");

            System.out.println("Files identical: true");

        } finally {

            registry.registerNode(failedNode);
        }

        System.out.println("Node-1 restored");

        // 10. Simulate primary chunk corruption
        var chunk = manifest.getChunks().get(0);

        var primary = registry.getNode(chunk.getNodeId());

        byte[] original;

        try (var input = primary.openChunk(
                fileId, chunk.getChunkIndex())) {

            original = input.readAllBytes();
        }

        byte[] corrupted = original.clone();

        corrupted[12] ^= 1;

        primary.deleteChunk(fileId, chunk.getChunkIndex());

        primary.storeChunk(
                fileId,
                chunk.getChunkIndex(),
                corrupted,
                corrupted.length
        );

        System.out.println("\nPrimary chunk corrupted");

        try {

            Path corruptionDestination =
                    root.resolve("corruption-recovered.bin");

            engine.downloadEncrypted(
                    fileId,
                    corruptionDestination,
                    reader
            );

            check(
                    Files.mismatch(source, corruptionDestination) == -1,
                    "Corruption fallback data mismatch"
            );

            System.out.println("Corruption fallback successful");

            System.out.println("Files identical: true");

            // 11. Make replica unavailable as well
            String replicaId =
                    chunk.getReplicaNodeIds().get(0);

            var replica = registry.getNode(replicaId);

            registry.removeNode(replicaId);

            Path failedDestination =
                    root.resolve("failed.bin");

            try {

                boolean rejected = false;

                try {

                    engine.downloadEncrypted(
                            fileId,
                            failedDestination,
                            reader
                    );

                } catch (IOException e) {

                    rejected = true;

                    System.out.println(
                            "\nError: " + e.getMessage());
                }

                check(rejected, "Download should have failed");

                check(
                        !Files.exists(failedDestination),
                        "Incomplete file was published"
                );

                System.out.println(
                        "All copies unavailable or corrupted test: PASSED");

                System.out.println(
                        "Incomplete file created: false");

            } finally {

                registry.registerNode(replica);
            }

        } finally {

            // Restore original encrypted chunk
            primary.deleteChunk(
                    fileId, chunk.getChunkIndex()
            );

            primary.storeChunk(
                    fileId,
                    chunk.getChunkIndex(),
                    original,
                    original.length
            );
        }

        // 12. Verify complete file
        boolean healthy =
                engine.verifyEncrypted(fileId, reader);

        check(healthy, "Encrypted verification failed");

        System.out.println(
                "\nEncrypted verification: " + healthy);

        // 13. Delete replicated encrypted file
        engine.deleteEncrypted(fileId, reader);

        System.out.println(
                "Encrypted deletion successful");

        System.out.println(
                "Remaining files: " + engine.listFiles().size());

        check(
                engine.listFiles().isEmpty(),
                "Metadata not deleted"
        );

        // 14. Verify deletion of all physical copies
        for (var item : manifest.getChunks()) {

            for (String nodeId : item.getAllNodeIds()) {

                var storageNode = registry.getNode(nodeId);

                boolean exists = storageNode.chunkExists(
                        fileId,
                        item.getChunkIndex()
                );

                check(!exists, "Chunk copy not deleted");

                System.out.println(
                        "Chunk " + item.getChunkIndex()
                                + " | Node: " + nodeId
                                + " | Exists: " + exists
                );
            }
        }

        System.out.println("\nALL REPLICATION TESTS PASSED");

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