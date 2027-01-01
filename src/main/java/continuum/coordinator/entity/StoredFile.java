package continuum.coordinator.entity;

import continuum.model.ProtectionPolicy;

import jakarta.persistence.*;

import java.time.Instant;

@Entity
@Table(
        name = "stored_files",
        indexes = {
                @Index(
                        name = "idx_stored_files_user",
                        columnList = "user_id"
                )
        }
)
public class StoredFile {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(
            name = "file_id",
            nullable = false,
            unique = true,
            length = 36
    )
    private String fileId;

    @Column(name = "file_name", nullable = false)
    private String fileName;

    @Column(name = "file_size", nullable = false)
    private long fileSize;

    @Enumerated(EnumType.STRING)
    @Column(name = "protection_policy", nullable = false)
    private ProtectionPolicy protectionPolicy;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User owner;

    @Column(
            name = "uploaded_at",
            nullable = false,
            updatable = false
    )
    private Instant uploadedAt;

    protected StoredFile() {
    }

    public StoredFile(
            String fileId,
            String fileName,
            long fileSize,
            ProtectionPolicy protectionPolicy,
            User owner,
            Instant uploadedAt) {

        this.fileId = fileId;
        this.fileName = fileName;
        this.fileSize = fileSize;
        this.protectionPolicy = protectionPolicy;
        this.owner = owner;
        this.uploadedAt = uploadedAt;
    }

    public Long getId() {
        return id;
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

    public ProtectionPolicy getProtectionPolicy() {
        return protectionPolicy;
    }

    public User getOwner() {
        return owner;
    }

    public Instant getUploadedAt() {
        return uploadedAt;
    }
}