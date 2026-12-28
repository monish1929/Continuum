package continuum.service;

import continuum.model.ChunkMetadata;
import continuum.model.ChunkStatus;
import continuum.model.FileManifest;
import continuum.model.ShardHealth;
import continuum.model.StorageHealthStatus;
import continuum.model.StripeMetadata;

import java.util.List;
import java.util.Map;
import java.util.HashMap;

public class FileHealthAnalyzer {

    private record ShardKey(int index, String nodeId) {}

    public StorageHealthStatus analyze(
            FileManifest manifest,
            List<ShardHealth> results) {

        Map<ShardKey, ChunkStatus> statusMap = new HashMap<>();

        for (ShardHealth result : results) {

            statusMap.put(
                    new ShardKey(
                            result.chunkIndex(),
                            result.nodeId()
                    ),
                    result.status()
            );
        }

        if (manifest.getStripes().isEmpty()) {

            return analyzeReplication(manifest, statusMap);
        }

        return analyzeErasureCoding(manifest, statusMap);
    }

    // Analyze replicated and single-copy files
    private StorageHealthStatus analyzeReplication(
            FileManifest manifest,
            Map<ShardKey, ChunkStatus> statusMap) {

        boolean degraded = false;
        boolean unknown = false;

        for (ChunkMetadata chunk : manifest.getChunks()) {

            int healthyCopies = 0;
            int errorCopies = 0;

            if (chunk.getAllNodeIds().isEmpty()) {
                return StorageHealthStatus.UNKNOWN;
            }

            for (String nodeId : chunk.getAllNodeIds()) {

                ChunkStatus status = statusMap.getOrDefault(
                        new ShardKey(
                                chunk.getChunkIndex(),
                                nodeId
                        ),
                        ChunkStatus.ERROR
                );

                if (status == ChunkStatus.HEALTHY) {

                    healthyCopies++;

                } else if (status == ChunkStatus.ERROR) {

                    errorCopies++;
                }
            }

            // No healthy or potentially available copies
            if (healthyCopies == 0 && errorCopies == 0) {

                return StorageHealthStatus.UNRECOVERABLE;
            }

            if (healthyCopies == 0) {

                unknown = true;

            } else if (healthyCopies <
                    chunk.getReplicationFactor()) {

                degraded = true;
            }
        }

        if (unknown) {
            return StorageHealthStatus.UNKNOWN;
        }

        return degraded
                ? StorageHealthStatus.DEGRADED
                : StorageHealthStatus.HEALTHY;
    }

    // Analyze Reed-Solomon protected files
    private StorageHealthStatus analyzeErasureCoding(
            FileManifest manifest,
            Map<ShardKey, ChunkStatus> statusMap) {

        boolean degraded = false;
        boolean unknown = false;

        for (StripeMetadata stripe : manifest.getStripes()) {

            int healthy = 0;
            int errors = 0;

            // Check data shards
            for (int index : stripe.dataChunkIndices()) {

                ChunkMetadata chunk =
                        manifest.getChunks().get(index);

                ChunkStatus status = statusMap.getOrDefault(
                        new ShardKey(index, chunk.getNodeId()),
                        ChunkStatus.ERROR
                );

                if (status == ChunkStatus.HEALTHY) {
                    healthy++;
                } else if (status == ChunkStatus.ERROR) {
                    errors++;
                }
            }

            // Check parity shards
            for (ChunkMetadata parity : stripe.parityChunks()) {

                ChunkStatus status = statusMap.getOrDefault(
                        new ShardKey(
                                parity.getChunkIndex(),
                                parity.getNodeId()
                        ),
                        ChunkStatus.ERROR
                );

                if (status == ChunkStatus.HEALTHY) {
                    healthy++;
                } else if (status == ChunkStatus.ERROR) {
                    errors++;
                }
            }

            int required = stripe.dataShardCount();

            if (healthy + errors < required) {

                return StorageHealthStatus.UNRECOVERABLE;
            }

            if (healthy < required) {

                unknown = true;

            } else if (healthy < stripe.totalShards()) {

                degraded = true;
            }
        }

        if (unknown) {
            return StorageHealthStatus.UNKNOWN;
        }

        return degraded
                ? StorageHealthStatus.DEGRADED
                : StorageHealthStatus.HEALTHY;
    }
}
