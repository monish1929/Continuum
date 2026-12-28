package continuum.model;

import java.time.Instant;

public record RepairReport(
        String fileId,
        Instant timestamp,
        StorageHealthStatus healthBefore,
        StorageHealthStatus healthAfter,
        int repairedShards,
        boolean successful,
        String message
) {

    public RepairReport {

        if (fileId == null || fileId.isBlank()) {

            throw new IllegalArgumentException(
                    "Invalid file ID");
        }

        if (timestamp == null) {

            throw new IllegalArgumentException(
                    "Timestamp is required");
        }

        if (healthBefore == null || healthAfter == null) {

            throw new IllegalArgumentException(
                    "Health status is required");
        }

        if (repairedShards < -1) {

            throw new IllegalArgumentException(
                    "Invalid repair count");
        }

        if (successful && repairedShards < 0) {

            throw new IllegalArgumentException(
                    "Successful repair requires a known count");
        }

        if (message == null) {
            message = "";
        }
    }
}