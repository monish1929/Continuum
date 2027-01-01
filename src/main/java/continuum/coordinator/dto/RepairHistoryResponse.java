package continuum.coordinator.dto;

import continuum.model.StorageHealthStatus;

import java.time.Instant;

public record RepairHistoryResponse(

        Instant timestamp,
        StorageHealthStatus healthBefore,
        StorageHealthStatus healthAfter,
        int repairedShards,
        boolean successful

) {}
