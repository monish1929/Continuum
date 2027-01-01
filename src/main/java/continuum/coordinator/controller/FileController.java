package continuum.coordinator.controller;

import continuum.coordinator.dto.FileResponse;
import continuum.coordinator.dto.FileUploadResponse;
import continuum.coordinator.service.FileService;
import continuum.model.ProtectionPolicy;

import jakarta.servlet.http.HttpServletResponse;
import continuum.coordinator.dto.FileHealthResponse;
import continuum.coordinator.dto.RepairResponse;
import continuum.coordinator.dto.RepairHistoryResponse;

import java.security.NoSuchAlgorithmException;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.util.List;

@RestController
@RequestMapping("/api/files")
public class FileController {

    private final FileService fileService;

    public FileController(FileService fileService) {

        this.fileService = fileService;
    }

    // ====================================
    // UPLOAD FILE
    // ====================================

    @PostMapping(
            value = "/upload",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE
    )
    public ResponseEntity<FileUploadResponse> uploadFile(

            @AuthenticationPrincipal Jwt jwt,

            @RequestParam("file")
            MultipartFile file,

            @RequestParam("policy")
            ProtectionPolicy policy

    ) throws IOException, GeneralSecurityException {

        Long userId = Long.valueOf(jwt.getSubject());

        FileUploadResponse response =
                fileService.uploadFile(
                        userId,
                        file,
                        policy
                );

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(response);
    }

    // ====================================
    // LIST FILES
    // ====================================

    @GetMapping
    public ResponseEntity<List<FileResponse>> listFiles(
            @AuthenticationPrincipal Jwt jwt) {

        Long userId = Long.valueOf(jwt.getSubject());

        return ResponseEntity.ok(
                fileService.listFiles(userId)
        );
    }

    // ====================================
    // DOWNLOAD FILE
    // ====================================

    @GetMapping("/{fileId}/download")
    public void downloadFile(

            @AuthenticationPrincipal Jwt jwt,

            @PathVariable("fileId")
            String fileId,

            HttpServletResponse response

    ) throws IOException, GeneralSecurityException {

        Long userId = Long.valueOf(jwt.getSubject());

        Path tempDirectory = Files.createTempDirectory(
                "continuum-download-"
        );

        Path destination =
                tempDirectory.resolve("recovered.bin");

        try {

            FileResponse file = fileService.downloadFile(
                    userId,
                    fileId,
                    destination
            );

            // Set binary content type
            response.setContentType(
                    MediaType.APPLICATION_OCTET_STREAM_VALUE
            );

            response.setContentLengthLong(
                    Files.size(destination)
            );

            // Preserve original filename
            String disposition = ContentDisposition
                    .attachment()
                    .filename(
                            file.fileName(),
                            StandardCharsets.UTF_8
                    )
                    .build()
                    .toString();

            response.setHeader(
                    HttpHeaders.CONTENT_DISPOSITION,
                    disposition
            );

            response.setHeader(
                    HttpHeaders.CACHE_CONTROL,
                    "no-store"
            );

            // Stream file directly to client
            Files.copy(
                    destination,
                    response.getOutputStream()
            );

            response.flushBuffer();

        } finally {

            // Remove temporary decrypted file
            Files.deleteIfExists(destination);

            Files.deleteIfExists(tempDirectory);
        }
    }

    // ====================================
    // DELETE FILE
    // ====================================

    @DeleteMapping("/{fileId}")
    public ResponseEntity<Void> deleteFile(

            @AuthenticationPrincipal Jwt jwt,

            @PathVariable("fileId")
            String fileId

    ) throws IOException, GeneralSecurityException {

        Long userId = Long.valueOf(jwt.getSubject());

        fileService.deleteFile(
                userId,
                fileId
        );

        return ResponseEntity.noContent().build();
    }
    // ====================================
// CHECK FILE HEALTH
// ====================================

    @GetMapping("/{fileId}/health")
    public ResponseEntity<FileHealthResponse> checkFileHealth(

            @AuthenticationPrincipal Jwt jwt,

            @PathVariable("fileId") String fileId

    ) throws IOException {

        Long userId = Long.valueOf(jwt.getSubject());

        return ResponseEntity.ok(
                fileService.checkFileHealth(userId, fileId)
        );
    }


// ====================================
// MANUAL FILE REPAIR
// ====================================

    @PostMapping("/{fileId}/repair")
    public ResponseEntity<RepairResponse> repairFile(

            @AuthenticationPrincipal Jwt jwt,

            @PathVariable("fileId") String fileId

    ) throws IOException, NoSuchAlgorithmException {

        Long userId = Long.valueOf(jwt.getSubject());

        return ResponseEntity.ok(
                fileService.repairFile(userId, fileId)
        );
    }


// ====================================
// REPAIR HISTORY
// ====================================

    @GetMapping("/{fileId}/repairs")
    public ResponseEntity<List<RepairHistoryResponse>>
    getRepairHistory(

            @AuthenticationPrincipal Jwt jwt,

            @PathVariable("fileId") String fileId) {

        Long userId = Long.valueOf(jwt.getSubject());

        return ResponseEntity.ok(
                fileService.getRepairHistory(userId, fileId)
        );
    }
}