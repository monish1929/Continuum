package continuum.model;

import java.util.List;
import java.util.HashSet;
import java.util.Set;

public record StripeMetadata(
        int stripeIndex,
        List<Integer> dataChunkIndices,
        List<ChunkMetadata> parityChunks
) {

    public StripeMetadata {

        if (stripeIndex < 0) {

            throw new IllegalArgumentException(
                    "Invalid stripe index");
        }

        // Validate data shard count
        if (dataChunkIndices == null ||
                dataChunkIndices.isEmpty() ||
                dataChunkIndices.size() > 2) {

            throw new IllegalArgumentException(
                    "Stripe requires one or two data chunks");
        }

        // Validate parity shard count
        if (parityChunks == null ||
                parityChunks.isEmpty() ||
                parityChunks.size() > 2) {

            throw new IllegalArgumentException(
                    "Stripe requires one or two parity chunks");
        }

        Set<Integer> uniqueIndices = new HashSet<>();

        Set<String> parityNodes = new HashSet<>();

        // Validate data chunk indices
        for (Integer index : dataChunkIndices) {

            if (index == null ||
                    index < 0 ||
                    index >= 1_000_000 ||
                    !uniqueIndices.add(index)) {

                throw new IllegalArgumentException(
                        "Invalid or duplicate data chunk index");
            }
        }

        // Validate parity chunks
        for (ChunkMetadata parity : parityChunks) {

            if (parity == null ||
                    parity.getChunkIndex() < 1_000_000 ||
                    !uniqueIndices.add(parity.getChunkIndex())) {

                throw new IllegalArgumentException(
                        "Invalid or duplicate parity chunk");
            }

            if (ChunkMetadata.LEGACY_NODE_ID.equals(
                    parity.getNodeId())) {

                throw new IllegalArgumentException(
                        "Parity requires a storage node");
            }

            if (parity.getReplicationFactor() != 1) {

                throw new IllegalArgumentException(
                        "Parity chunk cannot have replicas");
            }

            if (!parityNodes.add(parity.getNodeId())) {

                throw new IllegalArgumentException(
                        "Parity chunks require distinct nodes");
            }
        }

        // Defensive copying
        dataChunkIndices = List.copyOf(dataChunkIndices);

        parityChunks = List.copyOf(parityChunks);
    }

    public int dataShardCount() {

        return dataChunkIndices.size();
    }

    public int parityShardCount() {

        return parityChunks.size();
    }

    public int totalShards() {

        return dataShardCount() + parityShardCount();
    }
}