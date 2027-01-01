package continuum.coordinator.entity;

import jakarta.persistence.*;

import java.time.Instant;

@Entity
@Table(name = "users")
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(nullable = false, unique = true, length = 254)
    private String email;

    @Column(name = "password_hash", nullable = false)
    private String passwordHash;

    @Column(name = "storage_quota", nullable = false)
    private long storageQuota = 5L * 1024 * 1024 * 1024;

    @Column(name = "storage_used", nullable = false)
    private long storageUsed = 0;

    @Column(name = "created_at",
            nullable = false,
            updatable = false)
    private Instant createdAt;

    protected User() {
    }

    public User(String name,
                String email,
                String passwordHash) {

        this.name = name;
        this.email = email;
        this.passwordHash = passwordHash;
    }

    @PrePersist
    protected void onCreate() {
        this.createdAt = Instant.now();
    }

    public Long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getEmail() {
        return email;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public long getStorageQuota() {
        return storageQuota;
    }

    public long getStorageUsed() {
        return storageUsed;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
    public boolean hasAvailableStorage(long bytes) {

        return bytes >= 0 &&
                bytes <= storageQuota - storageUsed;
    }

    public void increaseStorageUsed(long bytes) {

        if (!hasAvailableStorage(bytes)) {

            throw new IllegalArgumentException(
                    "Storage quota exceeded");
        }

        this.storageUsed += bytes;
    }

    public void decreaseStorageUsed(long bytes) {

        if (bytes < 0 || bytes > storageUsed) {

            throw new IllegalArgumentException(
                    "Invalid storage reduction");
        }

        this.storageUsed -= bytes;
    }
}
