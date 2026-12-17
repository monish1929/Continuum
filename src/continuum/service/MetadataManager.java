package continuum.service;

import continuum.model.FileMetaData;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.stream.Stream;

public class MetadataManager {

    private final Path metadataRoot;

    public MetadataManager(Path metadataRoot)
            throws IOException {

        this.metadataRoot = metadataRoot;

        Files.createDirectories(metadataRoot);
    }

    // Save metadata using atomic move
    public void saveMetadata(FileMetaData metadata)
            throws IOException {

        Properties props = new Properties();

        props.setProperty(
            "fileId", metadata.getFileId()
        );

        props.setProperty(
            "fileName", metadata.getFileName()
        );

        props.setProperty(
            "fileSize", String.valueOf(metadata.getFileSize())
        );

        props.setProperty(
            "chunkSize", String.valueOf(metadata.getChunkSize())
        );

        props.setProperty(
            "totalChunks", String.valueOf(metadata.getTotalChunks())
        );

        props.setProperty(
            "fileHash", metadata.getFileHash()
        );

        props.setProperty(
            "uploadedAt", metadata.getUploadedAt().toString()
        );

        Path path = metadataRoot.resolve(
            metadata.getFileId() + ".properties"
        );

        Path temporary = Files.createTempFile(
            metadataRoot, "metadata-", ".tmp"
        );

        try {

            try (OutputStream fos =
                    Files.newOutputStream(temporary)) {

                props.store(fos, "Continuum File Metadata");
            }

            Files.move(
                temporary,
                path,
                StandardCopyOption.ATOMIC_MOVE
            );

        } finally {

            Files.deleteIfExists(temporary);
        }
    }

    // Load metadata
    public FileMetaData loadMetadata(String fileId)
            throws IOException {

        Path path = metadataRoot.resolve(
            fileId + ".properties"
        );

        Properties props = new Properties();

        try (InputStream fis = Files.newInputStream(path)) {

            props.load(fis);
        }

        return new FileMetaData(
            props.getProperty("fileId"),
            props.getProperty("fileName"),
            Long.parseLong(props.getProperty("fileSize")),
            Integer.parseInt(props.getProperty("chunkSize")),
            Integer.parseInt(props.getProperty("totalChunks")),
            props.getProperty("fileHash"),
            Instant.parse(props.getProperty("uploadedAt"))
        );
    }

    // List all stored metadata
    public List<FileMetaData> listMetadata()
            throws IOException {

        List<FileMetaData> result = new ArrayList<>();

        try (Stream<Path> files = Files.list(metadataRoot)) {

            List<Path> paths = files
                .filter(Files::isRegularFile)
                .filter(path -> path.toString()
                    .endsWith(".properties"))
                .toList();

            for (Path path : paths) {

                String name = path.getFileName().toString();

                String fileId = name.substring(
                    0, name.length() - ".properties".length()
                );

                result.add(loadMetadata(fileId));
            }
        }

        return result;
    }

    // Delete metadata
    public boolean deleteMetadata(String fileId)
            throws IOException {

        Path path = metadataRoot.resolve(
            fileId + ".properties"
        );

        return Files.deleteIfExists(path);
    }
}