package tests;

import continuum.node.NodeRegistry;
import continuum.node.LocalStorageNode;
import continuum.allocation.RoundRobinAllocator;
import continuum.service.StorageEngine;
import continuum.service.KeyManager;
import continuum.service.MetadataManager;

import java.nio.file.Files;
import java.nio.file.Path;

public class EncryptedUploadTest {

    public static void main(String[] args) throws Exception {

        Path root = Files.createTempDirectory(
                "continuum-encrypted-upload-");

        // Register storage nodes
        NodeRegistry registry = new NodeRegistry();

        for (int i = 1; i <= 3; i++) {

            registry.registerNode(
                    new LocalStorageNode(
                            "node-" + i,
                            root.resolve("nodes/node-" + i)
                    )
            );
        }

        // Initialize storage engine
        StorageEngine engine = new StorageEngine(
                root.resolve("storage"),
                4,
                registry,
                new RoundRobinAllocator()
        );

        // Initialize KeyManager
        Path keyStorePath = root.resolve("keys/continuum.p12");

        char[] password = "test-password".toCharArray();

        KeyManager keyManager = new KeyManager(
                keyStorePath, password
        );

        keyManager.initialize();

        // Create sample file
        Path source = root.resolve("sample.bin");

        Files.write(source, new byte[]{
                1, 2, 3, 4,
                5, 6, 7, 8,
                9, 10, 11, 12
        });

        // Perform encrypted upload
        var metadata = engine.uploadEncrypted(
                source, keyManager
        );

        System.out.println("Encrypted upload successful");

        System.out.println("File ID: " + metadata.getFileId());

        // Verify metadata
        MetadataManager manager = new MetadataManager(
                root.resolve("storage/metadata")
        );

        System.out.println("Metadata version: " +
                manager.getMetadataVersion(metadata.getFileId()));

        var manifest = manager.loadManifest(
                metadata.getFileId()
        );

        for (var chunk : manifest.getChunks()) {

            var node = registry.getNode(chunk.getNodeId());

            System.out.println(
                    "Chunk " + chunk.getChunkIndex()
                            + " -> " + chunk.getNodeId()
                            + " | Stored size: " +
                            node.getChunkSize(
                                    metadata.getFileId(),
                                    chunk.getChunkIndex()
                            )
            );
        }

        // Verify key persistence using a new KeyManager
        KeyManager reader = new KeyManager(
                keyStorePath, password
        );

        var key = reader.getKey(metadata.getFileId());

        System.out.println("Key persisted: " + (key != null));

        System.out.println("Key algorithm: " + key.getAlgorithm());

        System.out.println("Key size: " +
                key.getEncoded().length * 8 + " bits");

        System.out.println("Test location: " + root);
        Path destination = root.resolve("recovered.bin");

        engine.downloadEncrypted(
                metadata.getFileId(),
                destination,
                reader
        );

        System.out.println("\nEncrypted download successful");

        System.out.println("Original size: " + Files.size(source));

        System.out.println("Recovered size: " + Files.size(destination));

        System.out.println("Files identical: " +
                (Files.mismatch(source, destination) == -1));
        var chunk = manifest.getChunks().get(0);

        var node = registry.getNode(chunk.getNodeId());

// Backup original encrypted chunk
        byte[] original;

        try (var input = node.openChunk(metadata.getFileId(), 0)) {

            original = input.readAllBytes();
        }

// Corrupt encrypted chunk
        byte[] corrupted = original.clone();

        corrupted[12] ^= 1;

        node.deleteChunk(metadata.getFileId(), 0);

        node.storeChunk(
                metadata.getFileId(),
                0,
                corrupted,
                corrupted.length
        );

        Path failedDestination = root.resolve("failed.bin");

        try {

            engine.downloadEncrypted(
                    metadata.getFileId(),
                    failedDestination,
                    reader
            );

            System.out.println("Corruption test: FAILED");

        } catch (java.io.IOException |
                 java.security.GeneralSecurityException e) {

            System.out.println("Error: " + e.getMessage());

            System.out.println("Corruption test: PASSED");
        }

        System.out.println("Incomplete file created: " +
                Files.exists(failedDestination));

        // Restore original encrypted chunk
        node.deleteChunk(metadata.getFileId(), 0);

        node.storeChunk(
                metadata.getFileId(),
                0,
                original,
                original.length
        );
        System.out.println("\nEncrypted verification: " +
                engine.verifyEncrypted(metadata.getFileId(), reader));

        engine.deleteEncrypted(metadata.getFileId(), reader);

        System.out.println("Encrypted deletion successful");

        System.out.println("Remaining files: " +
                engine.listFiles().size());

        for (var item : manifest.getChunks()) {

            var storageNode = registry.getNode(item.getNodeId());

            System.out.println(
                    "Chunk " + item.getChunkIndex()
                            + " exists: "
                            + storageNode.chunkExists(
                            metadata.getFileId(),
                            item.getChunkIndex()
                    )
            );
        }
    }


}