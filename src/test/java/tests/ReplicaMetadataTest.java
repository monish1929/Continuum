package tests;

import continuum.model.ChunkMetadata;
import continuum.util.HashUtils;
import continuum.model.FileMetaData;
import continuum.model.FileManifest;
import continuum.service.MetadataManager;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;
import java.util.List;

public class ReplicaMetadataTest {

    public static void main(String[] args) throws Exception {

        String hash = HashUtils.sha256(
                new byte[]{1, 2, 3, 4}
        );

        ChunkMetadata chunk = new ChunkMetadata(
                0,
                32,
                hash,
                "node-1",
                List.of("node-2")
        );

        System.out.println("Primary: " + chunk.getNodeId());

        System.out.println("Replicas: " + chunk.getReplicaNodeIds());

        System.out.println("All nodes: " + chunk.getAllNodeIds());

        System.out.println("Replication factor: " +
                chunk.getReplicationFactor());
        Path root = Files.createTempDirectory(
                "continuum-replica-metadata-");

        String fileId = UUID.randomUUID().toString();

        FileMetaData metadata = new FileMetaData(
                fileId,
                "sample.bin",
                4,
                4,
                1,
                hash,
                Instant.now()
        );

        FileManifest manifest = new FileManifest(
                metadata,
                List.of(chunk)
        );

        MetadataManager manager = new MetadataManager(root);

        manager.saveEncryptedManifest(manifest);

        MetadataManager reader = new MetadataManager(root);

        FileManifest loaded = reader.loadManifest(fileId);

        ChunkMetadata recovered = loaded.getChunks().get(0);

        System.out.println("\nMetadata persisted successfully");

        System.out.println("Primary: " + recovered.getNodeId());

        System.out.println("Replicas: " + recovered.getReplicaNodeIds());

        System.out.println("Replication factor: " +
                recovered.getReplicationFactor());
    }
}