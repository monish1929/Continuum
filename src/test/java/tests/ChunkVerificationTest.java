package tests;

import continuum.service.ChunkManager;
import continuum.model.ChunkMetadata;
import continuum.model.ChunkStatus;
import continuum.util.HashUtils;

import java.nio.file.Files;
import java.nio.file.Path;

public class ChunkVerificationTest {

    public static void main(String[] args) throws Exception {

        Path storageRoot = Files.createTempDirectory(
            "continuum-test-"
        );

        ChunkManager manager = new ChunkManager(
            storageRoot, 4194304
        );

        String fileId = "test-file";

        Path fileDir = storageRoot.resolve(fileId);

        Files.createDirectories(fileDir);

        Path chunkPath = fileDir.resolve("chunk_0.bin");

        byte[] originalData = {10, 20, 30, 40, 50};

        Files.write(chunkPath, originalData);

        ChunkMetadata metadata = new ChunkMetadata(
            0,
            originalData.length,
            HashUtils.sha256(originalData)
        );

        try {

            // Test 1: Healthy chunk
            System.out.println("Test 1: " +
                manager.verifyChunk(fileId, metadata));

            // Test 2: Same size, different content
            Files.write(chunkPath,
                new byte[]{10, 20, 99, 40, 50});

            System.out.println("Test 2: " +
                manager.verifyChunk(fileId, metadata));

            // Test 3: Different size
            Files.write(chunkPath,
                new byte[]{10, 20, 30});

            System.out.println("Test 3: " +
                manager.verifyChunk(fileId, metadata));

            // Test 4: Missing chunk
            Files.delete(chunkPath);

            System.out.println("Test 4: " +
                manager.verifyChunk(fileId, metadata));

        } finally {

            Files.deleteIfExists(chunkPath);
            Files.deleteIfExists(fileDir);
            Files.deleteIfExists(storageRoot);
        }
    }
}