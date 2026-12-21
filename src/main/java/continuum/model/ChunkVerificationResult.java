package continuum.model;

public record ChunkVerificationResult(
    int chunkIndex,
    ChunkStatus status,
    String message
) {

    public ChunkVerificationResult {

        if (chunkIndex < 0) {
            throw new IllegalArgumentException(
                "Chunk index cannot be negative"
            );
        }

        if (status == null) {
            throw new IllegalArgumentException(
                "Chunk status cannot be null"
            );
        }

        if (message == null || message.isBlank()) {
            throw new IllegalArgumentException(
                "Message cannot be null or blank"
            );
        }
    }
}