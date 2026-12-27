package tests;

import continuum.node.StorageNode;
import continuum.node.LocalStorageNode;
import continuum.service.ChunkManager;
import continuum.service.EncryptionService;
import continuum.allocation.RoundRobinAllocator;
import continuum.util.HashUtils;
import continuum.node.NodeRegistry;
import javax.crypto.SecretKey;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import continuum.model.FileMetaData;
import continuum.model.FileManifest;
import continuum.service.MetadataManager;
import java.time.Instant;
public class EncryptedDistributionTest {

    public static void main(String[] args) throws Exception {

        Path root = Files.createTempDirectory(
                "continuum-encrypted-");

        List<StorageNode> nodes = List.of(
                new LocalStorageNode("node-1", root.resolve("node-1")),
                new LocalStorageNode("node-2", root.resolve("node-2")),
                new LocalStorageNode("node-3", root.resolve("node-3"))
        );

        ChunkManager manager = new ChunkManager(
                root.resolve("storage"), 4);

        EncryptionService encryption = new EncryptionService();

        SecretKey key = encryption.generateKey();

        String fileId = UUID.randomUUID().toString();

        Path source = root.resolve("sample.bin");

        Files.write(source, new byte[]{
                1, 2, 3, 4,
                5, 6, 7, 8,
                9, 10, 11, 12
        });

        var result = manager.splitFileEncrypted(
                source,
                fileId,
                nodes,
                new RoundRobinAllocator(),
                key,
                2
        );
        System.out.println("Original file size: " + result.fileSize());
        System.out.println("Total chunks: " + result.totalChunks());

        for (var chunk : result.chunks()) {

            StorageNode node = nodes.stream()
                    .filter(n -> n.getNodeId().equals(chunk.getNodeId()))
                    .findFirst()
                    .orElseThrow();

            byte[] encrypted;

            try (var input = node.openChunk(
                    fileId, chunk.getChunkIndex())) {

                encrypted = input.readAllBytes();
            }

            byte[] aad = (fileId + ":" + chunk.getChunkIndex())
                    .getBytes(StandardCharsets.UTF_8);

            byte[] decrypted = encryption.decrypt(
                    encrypted, key, aad);

            System.out.println("----------------------");

            System.out.println("Chunk: " + chunk.getChunkIndex());

            System.out.println("Node: " + chunk.getNodeId());

            System.out.println("Encrypted size: " + encrypted.length);

            System.out.println("Decrypted size: " + decrypted.length);

            System.out.println("Hash verified: " +
                    HashUtils.sha256(encrypted)
                            .equals(chunk.getChunkHash()));

            System.out.println("Decrypted data: " +
                    java.util.Arrays.toString(decrypted));
        }
        FileMetaData metadata = new FileMetaData(
                fileId,
                source.getFileName().toString(),
                result.fileSize(),
                4,
                result.totalChunks(),
                result.fileHash(),
                Instant.now()
        );

        FileManifest manifest = new FileManifest(
                metadata,
                result.chunks()
        );

        MetadataManager metadataManager =
                new MetadataManager(root.resolve("metadata"));

// Save V4 metadata
        metadataManager.saveEncryptedManifest(manifest);

        System.out.println("\nManifest saved successfully");

// Create a new manager to test persistence
        MetadataManager reader =
                new MetadataManager(root.resolve("metadata"));

// Reload metadata from disk
        FileManifest loaded = reader.loadManifest(fileId);

        System.out.println("Version: " +
                reader.getMetadataVersion(fileId));

        System.out.println("File name: " +
                loaded.getFileMetadata().getFileName());

        System.out.println("Original size: " +
                loaded.getFileMetadata().getFileSize());

        for (var chunk : loaded.getChunks()) {

            System.out.println(
                    "Chunk " + chunk.getChunkIndex()
                            + " | Node: " + chunk.getNodeId()
                            + " | Encrypted size: " + chunk.getChunkSize()
            );
        }

        System.out.println("Metadata location: " +
                root.resolve("metadata"));
        System.out.println("\nReplicated storage:");

        for (var chunk : result.chunks()) {

            System.out.println("----------------------");

            System.out.println("Chunk: " + chunk.getChunkIndex());

            for (String nodeId : chunk.getAllNodeIds()) {

                StorageNode node = nodes.stream()
                        .filter(n -> n.getNodeId().equals(nodeId))
                        .findFirst()
                        .orElseThrow();

                byte[] stored;

                try (var input = node.openChunk(
                        fileId, chunk.getChunkIndex())) {

                    stored = input.readAllBytes();
                }

                System.out.println(
                        "Node: " + nodeId
                                + " | Exists: " + node.chunkExists(
                                fileId, chunk.getChunkIndex())
                                + " | Hash verified: "
                                + HashUtils.sha256(stored)
                                .equals(chunk.getChunkHash())
                );
            }
        }
        NodeRegistry registry = new NodeRegistry();

        for (StorageNode node : nodes) {
            registry.registerNode(node);
        }

// Simulate node-1 becoming unavailable
        registry.removeNode("node-1");

        System.out.println("\nNode-1 unavailable");

// Reconstruct using loaded manifest
        Path destination = root.resolve("fallback-recovered.bin");

        manager.reconstructFileEncrypted(
                loaded,
                registry,
                destination,
                key
        );

        System.out.println("Replica fallback successful");

        System.out.println("Files identical: " +
                (Files.mismatch(source, destination) == -1));
    }


}