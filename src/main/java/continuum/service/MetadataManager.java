package continuum.service;

import continuum.model.FileMetaData;
import continuum.model.ChunkMetadata;
import continuum.model.FileManifest;
import continuum.model.StripeMetadata;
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

    public void saveEncryptedManifest(FileManifest manifest)
            throws IOException {

        saveManifest(manifest, "4");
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

        if (version.equals("4")) {

            props.setProperty("encryption", "AES-256-GCM");
        }

        for (ChunkMetadata chunk : manifest.getChunks()) {

            int index = chunk.getChunkIndex();

            String prefix = "chunk." + index + ".";

            // Save chunk size
            props.setProperty(
                    prefix + "size",
                    String.valueOf(chunk.getChunkSize())
            );

            // Save chunk hash
            props.setProperty(
                    prefix + "hash",
                    chunk.getChunkHash()
            );

            // Save primary node
            if (version.equals("3") || version.equals("4")) {

                if (ChunkMetadata.LEGACY_NODE_ID.equals(chunk.getNodeId())) {

                    throw new IOException(
                            "Distributed chunk requires a storage node");
                }

                props.setProperty(
                        prefix + "nodeId",
                        chunk.getNodeId()
                );

            } else if (!ChunkMetadata.LEGACY_NODE_ID.equals(chunk.getNodeId())) {

                throw new IOException(
                        "Cannot save distributed chunk as V2 metadata");
            }

            // V4: Save replica nodes
            if (version.equals("4")) {

                List<String> replicas = chunk.getReplicaNodeIds();

                props.setProperty(
                        prefix + "replicaCount",
                        String.valueOf(replicas.size())
                );

                for (int i = 0; i < replicas.size(); i++) {

                    props.setProperty(
                            prefix + "replica." + i,
                            replicas.get(i)
                    );
                }

            } else if (!chunk.getReplicaNodeIds().isEmpty()) {

                throw new IOException(
                        "Older metadata versions do not support replicas");
            }
        }

        // Persist complete metadata
        writeStripes(manifest, props, version);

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

        if (!version.equals("2") &&
                !version.equals("3") &&
                !version.equals("4")) {

            throw new IOException(
                    "Unsupported manifest version: " + version);
        }

        if (version.equals("4") &&
                !"AES-256-GCM".equals(props.getProperty("encryption"))) {

            throw new IOException("Unsupported encryption algorithm");
        }

        FileMetaData metadata = fromProperties(props);

        List<ChunkMetadata> chunks = new ArrayList<>();

        for (int i = 0; i < metadata.getTotalChunks(); i++) {

            String prefix = "chunk." + i + ".";

            int size = Integer.parseInt(
                    props.getProperty(prefix + "size"));

            String hash = props.getProperty(prefix + "hash");

            ChunkMetadata chunk;

            if (version.equals("3") || version.equals("4")) {

                String nodeId = props.getProperty(prefix + "nodeId");

                if (nodeId == null || nodeId.isBlank() ||
                        ChunkMetadata.LEGACY_NODE_ID.equals(nodeId)) {
                    throw new IOException("Invalid storage node ID");
                }

                List<String> replicas = new ArrayList<>();

                if (version.equals("4")) {

                    int replicaCount;

                    try {

                        replicaCount = Integer.parseInt(
                                props.getProperty(prefix + "replicaCount", "0")
                        );

                    } catch (NumberFormatException e) {

                        throw new IOException("Invalid replica count", e);
                    }

                    if (replicaCount < 0 || replicaCount > props.size()) {

                        throw new IOException("Invalid replica count");
                    }

                    for (int j = 0; j < replicaCount; j++) {

                        String replicaId = props.getProperty(
                                prefix + "replica." + j
                        );

                        if (replicaId == null || replicaId.isBlank()) {

                            throw new IOException("Missing replica node ID");
                        }

                        replicas.add(replicaId);
                    }
                }

                chunk = new ChunkMetadata(
                        i,
                        size,
                        hash,
                        nodeId,
                        replicas
                );

            } else {

                chunk = new ChunkMetadata(i, size, hash);
            }

            chunks.add(chunk);
        }

        return new FileManifest(
                metadata,
                chunks,
                readStripes(props, version)
        );
    }
    private void writeStripes(
            FileManifest manifest,
            Properties props,
            String version
    ) throws IOException {

        List<StripeMetadata> stripes = manifest.getStripes();

        if (stripes.isEmpty()) {
            return;
        }

        if (!version.equals("4")) {

            throw new IOException(
                    "Erasure coding requires V4 metadata");
        }

        props.setProperty("erasure", "RS-2");

        props.setProperty(
                "stripeCount",
                String.valueOf(stripes.size())
        );

        for (StripeMetadata stripe : stripes) {

            String prefix =
                    "stripe." + stripe.stripeIndex() + ".";

            props.setProperty(
                    prefix + "dataCount",
                    String.valueOf(stripe.dataShardCount())
            );

            for (int i = 0; i < stripe.dataShardCount(); i++) {

                props.setProperty(
                        prefix + "data." + i,
                        String.valueOf(
                                stripe.dataChunkIndices().get(i))
                );
            }

            props.setProperty(
                    prefix + "parityCount",
                    String.valueOf(stripe.parityShardCount())
            );

            for (int i = 0; i < stripe.parityShardCount(); i++) {

                ChunkMetadata parity =
                        stripe.parityChunks().get(i);

                String p = prefix + "parity." + i + ".";

                props.setProperty(
                        p + "index",
                        String.valueOf(parity.getChunkIndex())
                );

                props.setProperty(
                        p + "size",
                        String.valueOf(parity.getChunkSize())
                );

                props.setProperty(
                        p + "hash",
                        parity.getChunkHash()
                );

                props.setProperty(
                        p + "nodeId",
                        parity.getNodeId()
                );
            }
        }
    }
    private List<StripeMetadata> readStripes(
            Properties props,
            String version
    ) throws IOException {

        List<StripeMetadata> stripes = new ArrayList<>();

        try {

            int count = Integer.parseInt(
                    props.getProperty("stripeCount", "0")
            );

            if (count < 0 || count > props.size()) {

                throw new IOException("Invalid stripe count");
            }

            if (count > 0 &&
                    (!version.equals("4") ||
                            !"RS-2".equals(props.getProperty("erasure")))) {

                throw new IOException("Unsupported erasure format");
            }

            for (int i = 0; i < count; i++) {

                String prefix = "stripe." + i + ".";

                int dataCount = Integer.parseInt(
                        props.getProperty(prefix + "dataCount"));

                int parityCount = Integer.parseInt(
                        props.getProperty(prefix + "parityCount"));

                if (dataCount < 1 || dataCount > 2 ||
                        parityCount < 1 || parityCount > 2) {

                    throw new IOException("Invalid shard count");
                }

                List<Integer> dataIndices = new ArrayList<>();

                List<ChunkMetadata> parityChunks =
                        new ArrayList<>();

                // Load data chunk indices
                for (int j = 0; j < dataCount; j++) {

                    dataIndices.add(
                            Integer.parseInt(
                                    props.getProperty(prefix + "data." + j)
                            )
                    );
                }

                // Load parity chunk metadata
                for (int j = 0; j < parityCount; j++) {

                    String p = prefix + "parity." + j + ".";

                    ChunkMetadata parity = new ChunkMetadata(
                            Integer.parseInt(
                                    props.getProperty(p + "index")),
                            Integer.parseInt(
                                    props.getProperty(p + "size")),
                            props.getProperty(p + "hash"),
                            props.getProperty(p + "nodeId")
                    );

                    parityChunks.add(parity);
                }

                stripes.add(new StripeMetadata(
                        i,
                        dataIndices,
                        parityChunks
                ));
            }

            return stripes;

        } catch (IllegalArgumentException e) {

            throw new IOException("Invalid stripe metadata", e);
        }
    }
}