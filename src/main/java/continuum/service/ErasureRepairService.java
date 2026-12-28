package continuum.service;

import continuum.model.ChunkMetadata;
import continuum.model.ChunkStatus;
import continuum.model.FileManifest;
import continuum.model.ShardHealth;
import continuum.model.StripeMetadata;

import continuum.node.NodeRegistry;
import continuum.node.StorageNode;

import continuum.redundancy.ReedSolomonCodec;
import continuum.util.HashUtils;

import java.io.IOException;
import java.io.InputStream;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Objects;

public class ErasureRepairService {

    private final NodeRegistry registry;

    private final StorageHealthScanner scanner;

    public ErasureRepairService(NodeRegistry registry) {

        this.registry = Objects.requireNonNull(registry);

        this.scanner = new StorageHealthScanner(registry);
    }

    // Retrieve and verify surviving shard
    private byte[] readHealthyShard(
            String fileId,
            ChunkMetadata chunk
    ) throws IOException, NoSuchAlgorithmException {

        StorageNode node =
                registry.getNode(chunk.getNodeId());

        int expectedSize = chunk.getChunkSize();

        if (expectedSize <= 28 ||
                expectedSize > 4 * 1024 * 1024) {

            throw new IOException("Invalid shard size");
        }

        byte[] data;

        try (InputStream input =
                     node.openChunk(
                             fileId,
                             chunk.getChunkIndex())) {

            data = input.readNBytes(expectedSize + 1);
        }

        if (data.length != expectedSize) {

            throw new IOException("Shard size mismatch");
        }

        String hash = HashUtils.sha256(data);

        if (!hash.equalsIgnoreCase(chunk.getChunkHash())) {

            throw new IOException("Shard hash mismatch");
        }

        return data;
    }

    // Repair an individual stripe
    private int repairStripe(
            FileManifest manifest,
            StripeMetadata stripe
    ) throws IOException, NoSuchAlgorithmException {

        String fileId =
                manifest.getFileMetadata().getFileId();

        int shardSize =
                stripe.parityChunks().get(0).getChunkSize();

        if (shardSize <= 28 ||
                shardSize > 4 * 1024 * 1024) {

            throw new IOException("Invalid stripe size");
        }

        int total = 2 + stripe.parityShardCount();

        byte[][] shards = new byte[total][];

        ChunkMetadata[] metadata =
                new ChunkMetadata[total];

        boolean[] needsRepair = new boolean[total];

        int available = 0;

        // Load data shard metadata
        for (int i = 0; i < stripe.dataShardCount(); i++) {

            int index = stripe.dataChunkIndices().get(i);

            metadata[i] = manifest.getChunks().get(index);
        }

        // Handle final stripe with one data chunk
        if (stripe.dataShardCount() == 1) {

            shards[1] = new byte[shardSize];

            available++;
        }

        // Load parity shard metadata
        for (int i = 0; i < stripe.parityShardCount(); i++) {

            metadata[2 + i] = stripe.parityChunks().get(i);
        }

        // Inspect all physical shards
        for (int i = 0; i < total; i++) {

            if (metadata[i] == null) {
                continue;
            }

            ChunkMetadata chunk = metadata[i];

            ShardHealth health = scanner.inspectShard(
                    fileId,
                    chunk,
                    chunk.getNodeId()
            );

            if (health.isHealthy()) {

                byte[] data = readHealthyShard(
                        fileId, chunk);

                shards[i] = Arrays.copyOf(data, shardSize);

                available++;

            } else if (health.needsRepair()) {

                needsRepair[i] = true;
            }
        }

        boolean damaged = false;

        for (boolean repair : needsRepair) {

            if (repair) {
                damaged = true;
                break;
            }
        }

        if (!damaged) {
            return 0;
        }

        // At least two codec inputs must survive
        if (available < 2) {

            throw new IOException(
                    "Insufficient healthy shards for stripe "
                            + stripe.stripeIndex());
        }

        // Reconstruct missing shards
        byte[][] recovered =
                ReedSolomonCodec.recover(shards);

        // Verify all reconstructed bytes before writing
        for (int i = 0; i < total; i++) {

            if (!needsRepair[i]) {
                continue;
            }

            ChunkMetadata chunk = metadata[i];

            byte[] restored = Arrays.copyOf(
                    recovered[i],
                    chunk.getChunkSize()
            );

            if (!HashUtils.sha256(restored)
                    .equalsIgnoreCase(chunk.getChunkHash())) {

                throw new IOException(
                        "Recovered shard hash mismatch");
            }

            recovered[i] = restored;
        }

        int repairedCount = 0;

        // Store recovered shards
        for (int i = 0; i < total; i++) {

            if (!needsRepair[i]) {
                continue;
            }

            ChunkMetadata chunk = metadata[i];

            StorageNode node =
                    registry.getNode(chunk.getNodeId());

            int index = chunk.getChunkIndex();

            ShardHealth current = scanner.inspectShard(
                    fileId,
                    chunk,
                    chunk.getNodeId()
            );

            if (!current.needsRepair()) {
                continue;
            }

            if (current.status() == ChunkStatus.CORRUPTED) {

                node.deleteChunk(fileId, index);
            }

            node.storeChunk(
                    fileId,
                    index,
                    recovered[i],
                    recovered[i].length
            );

            // Verify repaired shard
            ShardHealth repaired = scanner.inspectShard(
                    fileId,
                    chunk,
                    chunk.getNodeId()
            );

            if (!repaired.isHealthy()) {

                throw new IOException(
                        "Shard repair verification failed");
            }

            repairedCount++;

            System.out.println(
                    "Repaired shard " + index
                            + " on " + node.getNodeId()
            );
        }

        return repairedCount;
    }

    // Repair all stripes belonging to a file
    public int repair(FileManifest manifest)
            throws IOException, NoSuchAlgorithmException {

        if (manifest.getStripes().isEmpty()) {

            throw new IllegalArgumentException(
                    "File does not contain erasure stripes");
        }

        int repairedCount = 0;

        for (StripeMetadata stripe : manifest.getStripes()) {

            repairedCount += repairStripe(
                    manifest, stripe);
        }

        return repairedCount;
    }
}
