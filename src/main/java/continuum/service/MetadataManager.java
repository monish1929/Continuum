package continuum.service;

import continuum.model.FileMetaData;
import continuum.model.ChunkMetadata;
import continuum.model.FileManifest;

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

    public String getMetadataVersion(String fileId)
            throws IOException {

        Properties props = readProperties(fileId);

        return props.getProperty("version", "1");
    }

    // Convert FileMetaData into Properties
    private Properties toProperties(FileMetaData metadata) {

        Properties props = new Properties();

        props.setProperty(
                "fileId", metadata.getFileId());

        props.setProperty(
                "fileName", metadata.getFileName());

        props.setProperty(
                "fileSize", String.valueOf(metadata.getFileSize()));

        props.setProperty(
                "chunkSize", String.valueOf(metadata.getChunkSize()));

        props.setProperty(
                "totalChunks", String.valueOf(metadata.getTotalChunks()));

        props.setProperty(
                "fileHash", metadata.getFileHash());

        props.setProperty(
                "uploadedAt", metadata.getUploadedAt().toString());

        return props;
    }

    private Properties readProperties(String fileId)
            throws IOException {

        Path path = metadataRoot.resolve(
                fileId + ".properties");

        Properties props = new Properties();

        try (InputStream fis = Files.newInputStream(path)) {
            props.load(fis);
        }

        return props;
    }

    private FileMetaData fromProperties(Properties props) {

        return new FileMetaData(
                props.getProperty("fileId"),
                props.getProperty("fileName"),
                Long.parseLong(props.getProperty("fileSize")),
                Integer.parseInt(props.getProperty("chunkSize")),
                Integer.parseInt(props.getProperty("totalChunks")),
                props.getProperty("fileHash"),
                Instant.parse(props.getProperty("uploadedAt")));
    }

    // Write properties to disk using atomic move
    private void writeProperties(
            String fileId,
            Properties props) throws IOException {

        Path path = metadataRoot.resolve(
                fileId + ".properties");

        Path temporary = Files.createTempFile(
                metadataRoot, "metadata-", ".tmp");

        try {

            try (OutputStream fos = Files.newOutputStream(temporary)) {

                props.store(fos, "Continuum File Metadata");
            }

            Files.move(
                    temporary,
                    path,
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);

        } finally {

            Files.deleteIfExists(temporary);
        }
    }

    // V1: Save file metadata
    public void saveMetadata(FileMetaData metadata)
            throws IOException {

        Properties props = toProperties(metadata);

        writeProperties(metadata.getFileId(), props);
    }
    // V2: Save local file manifest
public void saveManifest(FileManifest manifest)
        throws IOException {

    saveManifest(manifest, "2");
}

// V3: Save distributed file manifest
public void saveDistributedManifest(FileManifest manifest)
        throws IOException {

    saveManifest(manifest, "3");
}
    // V2: Save file metadata and individual chunk metadata
    private void saveManifest(
        FileManifest manifest,
        String version
) throws IOException {

    FileMetaData metadata = manifest.getFileMetadata();

    Properties props = toProperties(metadata);

    props.setProperty("version", version);

    for (ChunkMetadata chunk : manifest.getChunks()) {

        int index = chunk.getChunkIndex();

        String prefix = "chunk." + index + ".";

        props.setProperty(
                prefix + "size",
                String.valueOf(chunk.getChunkSize())
        );

        props.setProperty(
                prefix + "hash",
                chunk.getChunkHash()
        );

        if (version.equals("3")) {

            if (ChunkMetadata.LEGACY_NODE_ID.equals(chunk.getNodeId())) {
                throw new IOException(
                    "Distributed chunk requires a storage node"
                );
            }

            props.setProperty(
                    prefix + "nodeId",
                    chunk.getNodeId()
            );

        } else if (!ChunkMetadata.LEGACY_NODE_ID.equals(chunk.getNodeId())) {

            throw new IOException(
                "Cannot save distributed chunk as V2 metadata"
            );
        }
    }

    writeProperties(metadata.getFileId(), props);
}

    // Load file metadata
    public FileMetaData loadMetadata(String fileId)
            throws IOException {

        Properties props = readProperties(fileId);

        return fromProperties(props);
    }

    // List all stored file metadata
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
                        0, name.length() - ".properties".length());

                result.add(loadMetadata(fileId));
            }
        }

        return result;
    }

    // Delete file metadata
    public boolean deleteMetadata(String fileId)
            throws IOException {

        Path path = metadataRoot.resolve(
                fileId + ".properties");

        return Files.deleteIfExists(path);
    }

    public FileManifest loadManifest(String fileId)
        throws IOException {

    Properties props = readProperties(fileId);

    String version = props.getProperty("version", "1");

    if (!version.equals("2") && !version.equals("3")) {

        throw new IOException(
                "Unsupported manifest version: " + version
        );
    }

    FileMetaData metadata = fromProperties(props);

    List<ChunkMetadata> chunks = new ArrayList<>();

    for (int i = 0; i < metadata.getTotalChunks(); i++) {

        String prefix = "chunk." + i + ".";

        int size = Integer.parseInt(
                props.getProperty(prefix + "size")
        );

        String hash = props.getProperty(prefix + "hash");

        String nodeId = ChunkMetadata.LEGACY_NODE_ID;

        if (version.equals("3")) {

            nodeId = props.getProperty(prefix + "nodeId");

            if (nodeId == null || nodeId.isBlank() ||
                    nodeId.equals(ChunkMetadata.LEGACY_NODE_ID)) {

                throw new IOException(
                        "Invalid node ID for chunk " + i
                );
            }
        }

        ChunkMetadata chunk = new ChunkMetadata(
                i,
                size,
                hash,
                nodeId
        );

        chunks.add(chunk);
    }

    return new FileManifest(metadata, chunks);
}
}