package tests;

import continuum.service.StorageEngine;
import continuum.model.IntegrityReport;

import java.nio.file.Files;
import java.nio.file.Path;

public class ParallelFailureTest {

    public static void main(String[] args) throws Exception {

        Path root = Files.createTempDirectory(
            "continuum-failure-test-"
        );

        StorageEngine engine =
            new StorageEngine(root, 4);

        Path source = root.resolve("sample.bin");

        Files.write(source, new byte[]{
            1, 2, 3, 4,
            5, 6, 7, 8,
            9, 10, 11, 12
        });

        var metadata = engine.upload(source);

        String fileId = metadata.getFileId();

        Path chunks = root.resolve("chunks")
                          .resolve(fileId);

        // Intentionally corrupt chunk 1
        Files.write(
            chunks.resolve("chunk_1.bin"),
            new byte[]{0, 0, 0, 0}
        );

        // Intentionally delete chunk 2
        Files.delete(
            chunks.resolve("chunk_2.bin")
        );

        IntegrityReport report =
            engine.verifyFileParallel(fileId);

        for (var result : report.getResults()) {

            System.out.println(
                "Chunk " + result.chunkIndex()
                + ": " + result.status()
            );
        }

        System.out.println(
            "Overall healthy: " + report.isHealthy()
        );
    }
}