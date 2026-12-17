package continuum.model;

import java.time.Instant;

public final class FileMetaData {

    private final String fileId;
    private final String fileName;
    private final long fileSize;
    private final int chunkSize;
    private final int totalChunks;
    private final String fileHash;
    private final Instant uploadedAt;

    public FileMetaData(
            String fileId,
            String fileName,
            long fileSize,
            int chunkSize,
            int totalChunks,
            String fileHash,
            Instant uploadedAt) {

        this.fileId = fileId;
        this.fileName = fileName;
        this.fileSize = fileSize;
        this.chunkSize = chunkSize;
        this.totalChunks = totalChunks;
        this.fileHash = fileHash;
        this.uploadedAt = uploadedAt;
    }

    public String getFileId() {
        return fileId;
    }

    public String getFileName() {
        return fileName;
    }

    public long getFileSize() {
        return fileSize;
    }

    public int getChunkSize() {
        return chunkSize;
    }

    public int getTotalChunks() {
        return totalChunks;
    }

    public String getFileHash() {
        return fileHash;
    }

    public Instant getUploadedAt() {
        return uploadedAt;
    }
}