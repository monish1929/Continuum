package continuum.coordinator.dto;

import continuum.model.StorageHealthStatus;

public record RepairResponse(

        String fileId,
        int repairedShards,
        StorageHealthStatus health,
        String message

) {}
