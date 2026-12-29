package continuum.service;

import continuum.model.ChunkMetadata;
import continuum.model.FileManifest;
import continuum.model.StripeMetadata;
import continuum.node.NodeRegistry;
import continuum.node.StorageNode;
import continuum.util.HashUtils;

import java.io.IOException;
import java.io.InputStream;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;

public class RebalanceService {

    private final NodeRegistry registry;
    private final MetadataManager metadataManager;

    public RebalanceService(
            NodeRegistry registry,
            MetadataManager metadataManager) {

        this.registry = registry;
        this.metadataManager = metadataManager;
    }

    boolean moveShard(
            FileManifest manifest,
            int chunkIndex,
            String sourceNodeId,
            String destinationNodeId
    ) throws IOException, NoSuchAlgorithmException {

        if (sourceNodeId.equals(destinationNodeId)) {
            throw new IOException(
                    "Source and destination must differ");
        }

        String fileId =
                manifest.getFileMetadata().getFileId();

        StorageNode source =
                registry.getNode(sourceNodeId);

        StorageNode destination =
                registry.getNode(destinationNodeId);

        ChunkMetadata chunk =
                findShard(manifest, chunkIndex);

        if (!chunk.getAllNodeIds().contains(sourceNodeId)) {
            throw new IOException(
                    "Source does not contain this shard");
        }

        if (chunk.getAllNodeIds().contains(destinationNodeId)) {
            throw new IOException(
                    "Destination already contains this shard");
        }

        // Construct and validate new placement before copying
        FileManifest updatedManifest = updateManifest(
                manifest,
                chunk,
                sourceNodeId,
                destinationNodeId
        );

        if (!destination.getCapacity()
                .canStore(chunk.getChunkSize())) {

            throw new IOException(
                    "Insufficient destination capacity");
        }

        if (destination.chunkExists(fileId, chunkIndex)) {
            throw new IOException(
                    "Destination chunk already exists");
        }

        // Step 1: Read and verify original encrypted bytes
        byte[] data = readVerified(
                source, fileId, chunk
        );

        // Step 2: Copy encrypted bytes
        destination.storeChunk(
                fileId,
                chunkIndex,
                data,
                data.length
        );

        // Step 3: Verify destination copy
        try {

            readVerified(destination, fileId, chunk);

        } catch (IOException | NoSuchAlgorithmException e) {

            try {
                destination.deleteChunk(fileId, chunkIndex);
            } catch (IOException cleanupError) {
                e.addSuppressed(cleanupError);
            }

            throw e;
        }

        // Step 4: Atomically update metadata
        metadataManager.saveEncryptedManifest(
                updatedManifest
        );

        // Step 5: Delete old copy after metadata commit
        try {

            source.deleteChunk(fileId, chunkIndex);

        } catch (IOException e) {

            throw new IOException(
                    "Relocation committed, but old copy cleanup failed",
                    e
            );
        }

        return true;
    }

    private byte[] readVerified(
            StorageNode node,
            String fileId,
            ChunkMetadata chunk
    ) throws IOException, NoSuchAlgorithmException {

        int expectedSize = chunk.getChunkSize();

        if (expectedSize <= 0 ||
                expectedSize > 4 * 1024 * 1024) {

            throw new IOException("Invalid shard size");
        }

        byte[] data;

        try (InputStream input = node.openChunk(
                fileId,
                chunk.getChunkIndex())) {

            data = input.readNBytes(expectedSize + 1);
        }

        if (data.length != expectedSize) {

            throw new IOException("Shard size mismatch");
        }

        String hash = HashUtils.sha256(data);

        if (!hash.equalsIgnoreCase(chunk.getChunkHash())) {

            throw new IOException(
                    "Shard integrity verification failed");
        }

        return data;
    }

    private ChunkMetadata findShard(
            FileManifest manifest,
            int index
    ) throws IOException {

        for (ChunkMetadata chunk : manifest.getChunks()) {

            if (chunk.getChunkIndex() == index) {
                return chunk;
            }
        }

        for (StripeMetadata stripe : manifest.getStripes()) {

            for (ChunkMetadata parity : stripe.parityChunks()) {

                if (parity.getChunkIndex() == index) {
                    return parity;
                }
            }
        }

        throw new IOException("Shard not found: " + index);
    }

    private ChunkMetadata relocate(
            ChunkMetadata chunk,
            String sourceId,
            String destinationId) {

        String primary = chunk.getNodeId();

        List<String> replicas =
                new ArrayList<>(chunk.getReplicaNodeIds());

        if (primary.equals(sourceId)) {

            primary = destinationId;

        } else {

            int position = replicas.indexOf(sourceId);

            if (position < 0) {
                throw new IllegalArgumentException(
                        "Source replica not found");
            }

            replicas.set(position, destinationId);
        }

        return new ChunkMetadata(
                chunk.getChunkIndex(),
                chunk.getChunkSize(),
                chunk.getChunkHash(),
                primary,
                replicas
        );
    }

    private FileManifest updateManifest(
            FileManifest manifest,
            ChunkMetadata target,
            String sourceId,
            String destinationId
    ) throws IOException {

        try {

            List<ChunkMetadata> chunks = new ArrayList<>();

            for (ChunkMetadata chunk : manifest.getChunks()) {

                if (chunk.getChunkIndex() ==
                        target.getChunkIndex()) {

                    chunks.add(relocate(
                            chunk,
                            sourceId,
                            destinationId
                    ));

                } else {

                    chunks.add(chunk);
                }
            }

            List<StripeMetadata> stripes = new ArrayList<>();

            for (StripeMetadata stripe : manifest.getStripes()) {

                List<ChunkMetadata> parityChunks =
                        new ArrayList<>();

                for (ChunkMetadata parity :
                        stripe.parityChunks()) {

                    if (parity.getChunkIndex() ==
                            target.getChunkIndex()) {

                        parityChunks.add(relocate(
                                parity,
                                sourceId,
                                destinationId
                        ));

                    } else {

                        parityChunks.add(parity);
                    }
                }

                stripes.add(new StripeMetadata(
                        stripe.stripeIndex(),
                        stripe.dataChunkIndices(),
                        parityChunks
                ));
            }

            return new FileManifest(
                    manifest.getFileMetadata(),
                    chunks,
                    stripes
            );

        } catch (IllegalArgumentException e) {

            throw new IOException(
                    "Unsafe shard placement", e);
        }
    }
}
