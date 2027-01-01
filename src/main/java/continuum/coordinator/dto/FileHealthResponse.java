package continuum.coordinator.dto;

import continuum.model.StorageHealthStatus;

public record FileHealthResponse(

        String fileId,
        String fileName,
        StorageHealthStatus health

) {}