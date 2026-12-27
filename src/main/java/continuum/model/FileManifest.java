package continuum.model;

import java.util.List;
import java.util.Set;
import java.util.HashSet;

public final class FileManifest {

    private final FileMetaData fileMetadata;

    private final List<ChunkMetadata> chunks;

    private final List<StripeMetadata> stripes;

    // Existing constructor for non-erasure-coded files
    public FileManifest(
            FileMetaData fileMetadata,
            List<ChunkMetadata> chunks) {

        this(fileMetadata, chunks, List.of());
    }

    // Constructor for erasure-coded files
    public FileManifest(
            FileMetaData fileMetadata,
            List<ChunkMetadata> chunks,
            List<StripeMetadata> stripes) {

        if (fileMetadata == null ||
                chunks == null ||
                stripes == null) {

            throw new IllegalArgumentException(
                    "Manifest fields cannot be null");
        }

        this.fileMetadata = fileMetadata;

        this.chunks = List.copyOf(chunks);

        this.stripes = List.copyOf(stripes);

        if (this.chunks.size() != fileMetadata.getTotalChunks()) {

            throw new IllegalArgumentException(
                    "Chunk count mismatch");
        }

        validateStripes();
    }

    private void validateStripes() {

        // Previous versions do not contain stripes
        if (stripes.isEmpty()) {
            return;
        }

        int expectedDataIndex = 0;

        int expectedStripeIndex = 0;

        Set<Integer> parityIndices = new HashSet<>();

        for (StripeMetadata stripe : stripes) {

            // Validate stripe order
            if (stripe.stripeIndex() != expectedStripeIndex++) {

                throw new IllegalArgumentException(
                        "Invalid stripe sequence");
            }

            Set<String> nodes = new HashSet<>();

            int maxSize = 0;

            // Validate data chunks
            for (int index : stripe.dataChunkIndices()) {

                if (index != expectedDataIndex++ ||
                        index >= chunks.size()) {

                    throw new IllegalArgumentException(
                            "Invalid data chunk index");
                }

                ChunkMetadata data = chunks.get(index);

                if (data.getChunkIndex() != index ||
                        data.getReplicationFactor() != 1 ||
                        ChunkMetadata.LEGACY_NODE_ID.equals(
                                data.getNodeId()) ||
                        !nodes.add(data.getNodeId())) {

                    throw new IllegalArgumentException(
                            "Invalid data shard placement");
                }

                maxSize = Math.max(
                        maxSize, data.getChunkSize());
            }

            // Validate parity chunks
            for (ChunkMetadata parity : stripe.parityChunks()) {

                if (!parityIndices.add(parity.getChunkIndex()) ||
                        parity.getChunkSize() != maxSize ||
                        !nodes.add(parity.getNodeId())) {

                    throw new IllegalArgumentException(
                            "Invalid parity shard placement");
                }
            }
        }

        // Verify that all data chunks belong to stripes
        if (expectedDataIndex != chunks.size()) {

            throw new IllegalArgumentException(
                    "Incomplete stripe coverage");
        }
    }

    public FileMetaData getFileMetadata() {

        return fileMetadata;
    }

    public List<ChunkMetadata> getChunks() {

        return chunks;
    }

    public List<StripeMetadata> getStripes() {

        return stripes;
    }
}