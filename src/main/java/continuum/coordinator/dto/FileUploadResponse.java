package continuum.coordinator.dto;

import continuum.model.ProtectionPolicy;

import java.time.Instant;

public record FileUploadResponse(

        String fileId,
        String fileName,
        long fileSize,
        ProtectionPolicy protectionPolicy,
        int totalChunks,
        long storageUsed,
        long storageQuota,
        Instant uploadedAt,
        String message

) {}
