package continuum.coordinator.dto;

import continuum.model.ProtectionPolicy;

import java.time.Instant;

public record FileResponse(

        String fileId,
        String fileName,
        long fileSize,
        ProtectionPolicy protectionPolicy,
        Instant uploadedAt

) {}
