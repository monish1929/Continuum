package continuum.model;

import java.util.List;

public final class IntegrityReport {

    private final String fileId;

    private final List<ChunkVerificationResult> results;

    public IntegrityReport(
        String fileId,
        List<ChunkVerificationResult> results
    ) {

        if (fileId == null || fileId.isBlank()) {
            throw new IllegalArgumentException(
                "File ID cannot be null or blank"
            );
        }

        if (results == null) {
            throw new IllegalArgumentException(
                "Results cannot be null"
            );
        }

        this.fileId = fileId;
        this.results = List.copyOf(results);
    }

    public String getFileId() {
        return fileId;
    }

    public List<ChunkVerificationResult> getResults() {
        return results;
    }

    public int getTotalChunks() {
        return results.size();
    }

    private int countByStatus(ChunkStatus status) {

        int count = 0;

        for (ChunkVerificationResult result : results) {

            if (result.status() == status) {
                count++;
            }
        }

        return count;
    }

    public int getHealthyChunks() {
        return countByStatus(ChunkStatus.HEALTHY);
    }

    public int getCorruptedChunks() {
        return countByStatus(ChunkStatus.CORRUPTED);
    }

    public int getMissingChunks() {
        return countByStatus(ChunkStatus.MISSING);
    }

    public int getErrorChunks() {
        return countByStatus(ChunkStatus.ERROR);
    }

    public boolean isHealthy() {
        return getHealthyChunks() == getTotalChunks();
    }

    public double getHealthPercentage() {

        if (getTotalChunks() == 0) {
            return 100.0;
        }

        return (getHealthyChunks() * 100.0)
                / getTotalChunks();
    }
}