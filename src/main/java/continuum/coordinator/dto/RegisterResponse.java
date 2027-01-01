package continuum.coordinator.dto;

import java.time.Instant;

public record RegisterResponse(

        Long id,
        String name,
        String email,
        long storageQuota,
        long storageUsed,
        Instant createdAt,
        String message

) {}
