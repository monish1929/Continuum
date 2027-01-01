package continuum.coordinator.repository;

import continuum.coordinator.entity.StoredFile;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface StoredFileRepository
        extends JpaRepository<StoredFile, Long> {

    List<StoredFile> findByOwnerIdOrderByUploadedAtDesc(
            Long ownerId
    );

    Optional<StoredFile> findByFileIdAndOwnerId(
            String fileId,
            Long ownerId
    );

    boolean existsByFileIdAndOwnerId(
            String fileId,
            Long ownerId
    );

    long countByOwnerId(Long ownerId);
}
