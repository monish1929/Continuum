package continuum.model;

import java.util.List;

public record ChunkingResult(
        String fileHash,
        long fileSize,
        List<ChunkMetadata> chunks
) {

    public ChunkingResult {

        // TODO 1: Validate fileHash
         if (fileHash == null ||
                !fileHash.matches("[0-9a-fA-F]{64}")) {

            throw new IllegalArgumentException(
                    "Invalid SHA-256 file hash");
        }
        // TODO 2: Validate fileSize
        if (fileSize < 0) {
            throw new IllegalArgumentException(
                    "Chunk size cannot be negative");
        }
        // TODO 3: Create a defensive copy of chunks
        chunks = List.copyOf(chunks);
    }

    public int totalChunks() {

        // TODO 4: Return the number of chunks
        return chunks.size();
    }
}