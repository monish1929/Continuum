package continuum.service;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

public class ChunkManager {

    private final Path storageRoot;
    private final int chunkSize;

    public ChunkManager(Path storageRoot, int chunkSize) {

        if (chunkSize <= 0) {
            throw new IllegalArgumentException(
                    "Chunk size must be positive");
        }

        this.storageRoot = storageRoot;
        this.chunkSize = chunkSize;
    }

    public int splitFile(Path source, String fileId)
            throws IOException {

        Path storage = storageRoot.resolve(fileId);

        Files.createDirectories(storage);

        byte[] buffer = new byte[chunkSize];

        int chunkIndex = 0;

        try (InputStream fis = Files.newInputStream(source)) {

            while (true) {

                int data = fis.readNBytes(
                        buffer, 0, chunkSize);

                if (data == 0) {
                    break;
                }

                Path destination = storage.resolve(
                        "chunk_" + chunkIndex + ".bin");

                try (OutputStream fos = Files.newOutputStream(destination)) {

                    fos.write(buffer, 0, data);
                }

                chunkIndex++;
            }
        }

        return chunkIndex;
    }

    public void reconstructFile(String fileId, int totalChunks, Path destination) throws IOException {

        Path storage = storageRoot.resolve(fileId);

        byte[] buffer = new byte[8192];

        try (OutputStream fos = Files.newOutputStream(destination)) {
            for (int i = 0; i < totalChunks; i++) {
                Path chunkPath = storage.resolve("chunk_" + i + ".bin");
                int bytesRead;
                try (InputStream fis = Files.newInputStream(chunkPath)) {
                    while ((bytesRead = fis.read(buffer)) != -1) {
                        fos.write(buffer, 0, bytesRead);
                    }
                }
            }
        }

    }

    public void deleteChunks(String fileId)
            throws IOException {

        Path storage = storageRoot.resolve(fileId);

        if (!Files.exists(storage)) {
            return;
        }

        try (var files = Files.list(storage)) {

            for (Path path : files.toList()) {
                Files.delete(path);
            }
        }

        Files.delete(storage);
    }
}