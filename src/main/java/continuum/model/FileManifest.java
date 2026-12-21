package continuum.model;

import java.util.List;
import java.util.Objects;

public final class FileManifest {

    private final FileMetaData fileMetadata;
    private final List<ChunkMetadata> chunks;

    public FileManifest(
            FileMetaData fileMetadata,
            List<ChunkMetadata> chunks) {

        this.fileMetadata = Objects.requireNonNull(
            fileMetadata, "File metadata cannot be null"
        );

        Objects.requireNonNull(
            chunks, "Chunk list cannot be null"
        );

        this.chunks = List.copyOf(chunks);

        if (this.chunks.size() != fileMetadata.getTotalChunks()) {
            throw new IllegalArgumentException(
                "Expected " + fileMetadata.getTotalChunks()
                + " chunks, got " + this.chunks.size()
            );
        }
    }

    public FileMetaData getFileMetadata() {
        return fileMetadata;
    }

    public List<ChunkMetadata> getChunks() {
        return chunks;
    }
}