package tests;

import continuum.allocation.RoundRobinAllocator;
import continuum.node.LocalStorageNode;
import continuum.node.NodeRegistry;
import continuum.service.KeyManager;
import continuum.service.MetadataManager;
import continuum.service.StorageEngine;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;

public class RebalanceServiceTest {

    public static void main(String[] args)
            throws Exception {

        Path root = Files.createTempDirectory(
                "continuum-rebalance-");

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

        // Upload with three copies
        var metadata = engine.uploadEncrypted(
                source,
                keyManager,
                3
        );

        String fileId = metadata.getFileId();

        var manifest = manager.loadManifest(fileId);

        var chunk = manifest.getChunks().get(0);

        String sourceId = chunk.getNodeId();

        String destinationId = registry.getAllNodes()
                .stream()
                .map(node -> node.getNodeId())
                .filter(id ->
                        !chunk.getAllNodeIds().contains(id))
                .findFirst()
                .orElseThrow();

        var sourceNode = registry.getNode(sourceId);

        var destinationNode =
                registry.getNode(destinationId);

        System.out.println("BEFORE REBALANCING");

        System.out.println("Primary: " +
                chunk.getNodeId());

        System.out.println("Replicas: " +
                chunk.getReplicaNodeIds());

        System.out.println("Source exists: " +
                sourceNode.chunkExists(fileId, 0));

        System.out.println("Destination exists: " +
                destinationNode.chunkExists(fileId, 0));

        check(sourceNode.chunkExists(fileId, 0),
                "Source chunk missing");

        check(!destinationNode.chunkExists(fileId, 0),
                "Destination already occupied");

        // Reject duplicate placement
        try {

            engine.rebalanceShard(
                    fileId,
                    0,
                    sourceId,
                    chunk.getReplicaNodeIds().get(0)
            );

            throw new AssertionError(
                    "Duplicate placement accepted");

        } catch (java.io.IOException e) {

            if (!"Destination already contains this shard"
                    .equals(e.getMessage())) {
                throw e;
            }

            System.out.println(
                    "\nDuplicate placement rejected: PASSED");
        }

        // Perform actual relocation
        System.out.println("\nSTARTING REBALANCING");

        System.out.println(
                sourceId + " -> " + destinationId);

        boolean moved = engine.rebalanceShard(
                fileId,
                0,
                sourceId,
                destinationId
        );

        check(moved, "Relocation failed");

        // Reload updated manifest
        var updatedManifest =
                manager.loadManifest(fileId);

        var updatedChunk =
                updatedManifest.getChunks().get(0);

        System.out.println("\nAFTER REBALANCING");

        System.out.println("Primary: " +
                updatedChunk.getNodeId());

        System.out.println("Replicas: " +
                updatedChunk.getReplicaNodeIds());

        System.out.println("Source exists: " +
                sourceNode.chunkExists(fileId, 0));

        System.out.println("Destination exists: " +
                destinationNode.chunkExists(fileId, 0));

        check(
                updatedChunk.getNodeId().equals(destinationId),
                "Manifest was not updated"
        );

        check(
                updatedChunk.getReplicationFactor() == 3,
                "Replication factor changed"
        );

        check(
                !sourceNode.chunkExists(fileId, 0),
                "Old chunk was not deleted"
        );

        check(
                destinationNode.chunkExists(fileId, 0),
                "New chunk missing"
        );

        check(
                updatedChunk.getChunkHash()
                        .equals(chunk.getChunkHash()),
                "Chunk hash changed"
        );

        // Verify complete file integrity
        boolean verified =
                engine.verifyEncrypted(fileId, keyManager);

        check(verified, "Integrity verification failed");

        System.out.println(
                "\nIntegrity verified: " + verified);

        // Download reconstructed file
        Path recovered = root.resolve("recovered.bin");

        engine.downloadEncrypted(
                fileId,
                recovered,
                keyManager
        );

        boolean identical =
                Files.mismatch(source, recovered) == -1;

        check(identical, "Recovered file mismatch");

        System.out.println("Files identical: " + identical);

        // Delete after relocation
        engine.deleteEncrypted(fileId, keyManager);

        check(engine.listFiles().isEmpty(),
                "Metadata deletion failed");

        check(!destinationNode.chunkExists(fileId, 0),
                "Relocated chunk was not deleted");

        System.out.println("Deletion successful");

        System.out.println(
                "\nREBALANCE SERVICE TEST PASSED");
    }

    private static void check(
            boolean condition,
            String message) {

        if (!condition) {
            throw new AssertionError(message);
        }
    }
}