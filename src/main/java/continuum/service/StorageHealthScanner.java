package continuum.service;

import continuum.model.ChunkMetadata;
import continuum.model.ChunkStatus;
import continuum.model.FileManifest;
import continuum.model.ShardHealth;
import continuum.node.NodeRegistry;
import continuum.node.StorageNode;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.NoSuchFileException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

public class StorageHealthScanner {

    private final NodeRegistry registry;

    public StorageHealthScanner(NodeRegistry registry) {

        this.registry = Objects.requireNonNull(registry);
    }

    public ShardHealth inspectShard(
            String fileId,
            ChunkMetadata chunk,
            String nodeId) {

        int index = chunk.getChunkIndex();

        try {

            StorageNode node = registry.getNode(nodeId);

            MessageDigest digest =
                    MessageDigest.getInstance("SHA-256");

            byte[] buffer = new byte[8192];

            long totalBytes = 0;

            try (InputStream input =
                         node.openChunk(fileId, index)) {

                int bytesRead;

                while ((bytesRead = input.read(buffer)) != -1) {

                    totalBytes += bytesRead;

                    if (totalBytes > chunk.getChunkSize()) {

                        return new ShardHealth(
                                index,
                                nodeId,
                                ChunkStatus.CORRUPTED,
                                "Chunk exceeds expected size"
                        );
                    }

                    digest.update(buffer, 0, bytesRead);
                }
            }

            if (totalBytes != chunk.getChunkSize()) {

                return new ShardHealth(
                        index,
                        nodeId,
                        ChunkStatus.CORRUPTED,
                        "Chunk size mismatch"
                );
            }

            String actualHash =
                    HexFormat.of().formatHex(digest.digest());

            if (!actualHash.equalsIgnoreCase(
                    chunk.getChunkHash())) {

                return new ShardHealth(
                        index,
                        nodeId,
                        ChunkStatus.CORRUPTED,
                        "Chunk hash mismatch"
                );
            }

            return new ShardHealth(
                    index,
                    nodeId,
                    ChunkStatus.HEALTHY,
                    "Integrity verified"
            );

        } catch (NoSuchFileException e) {

            return new ShardHealth(
                    index,
                    nodeId,
                    ChunkStatus.MISSING,
                    "Chunk missing"
            );

        } catch (IOException |
                 NoSuchAlgorithmException |
                 IllegalArgumentException e) {

            return new ShardHealth(
                    index,
                    nodeId,
                    ChunkStatus.ERROR,
                    e.toString()
            );
        }
    }

    public List<ShardHealth> scan(FileManifest manifest) {

        String fileId =
                manifest.getFileMetadata().getFileId();

        List<ShardHealth> results = new ArrayList<>();

        // Inspect primary and replica chunks
        for (ChunkMetadata chunk : manifest.getChunks()) {

            for (String nodeId : chunk.getAllNodeIds()) {

                results.add(
                        inspectShard(fileId, chunk, nodeId)
                );
            }
        }

        // Inspect parity chunks
        for (var stripe : manifest.getStripes()) {

            for (ChunkMetadata parity : stripe.parityChunks()) {

                results.add(
                        inspectShard(
                                fileId,
                                parity,
                                parity.getNodeId()
                        )
                );
            }
        }

        return List.copyOf(results);
    }
}