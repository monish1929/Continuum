package tests;

import continuum.service.StorageEngine;
import continuum.service.MetadataManager;

import java.nio.file.Files;
import java.nio.file.Path;
import java.io.IOException;

public class MigrationTest {

    public static void main(String[] args) throws Exception {

        Path root = Files.createTempDirectory(
                "continuum-migration-"
        );

        StorageEngine engine =
                new StorageEngine(root, 4);

        MetadataManager manager =
                new MetadataManager(root.resolve("metadata"));

        Path source = root.resolve("sample.bin");

        Files.write(source, new byte[]{
                1, 2, 3, 4,
                5, 6, 7, 8,
                9, 10
        });

        var metadata = engine.upload(source);

        String fileId = metadata.getFileId();

        // Simulate metadata created by V1
        manager.saveMetadata(metadata);

        System.out.println(
                "Before migration: V" +
                manager.getMetadataVersion(fileId)
        );

        boolean migrated = engine.migrateFile(fileId);

        System.out.println("Migrated: " + migrated);

        System.out.println(
                "After migration: V" +
                manager.getMetadataVersion(fileId)
        );

        System.out.println(
                "File healthy: " +
                engine.verifyFileParallel(fileId).isHealthy()
        );

        System.out.println(
                "Second migration: " +
                engine.migrateFile(fileId)
        );

        // Simulate corrupted V1 file
        manager.saveMetadata(metadata);

        Files.write(
                root.resolve("chunks")
                    .resolve(fileId)
                    .resolve("chunk_0.bin"),
                new byte[]{0, 0, 0, 0}
        );

        try {

            engine.migrateFile(fileId);

            throw new IllegalStateException(
                    "Corrupted migration should have failed"
            );

        } catch (IOException e) {

            System.out.println(
                    "Corrupted migration rejected: " +
                    e.getMessage()
            );
        }

        System.out.println(
                "Metadata remains: V" +
                manager.getMetadataVersion(fileId)
        );
    }
}