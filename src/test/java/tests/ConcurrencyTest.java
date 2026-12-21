package tests;

import continuum.service.StorageEngine;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.NoSuchFileException;

import java.util.concurrent.Executors;
import java.util.concurrent.CountDownLatch;

public class ConcurrencyTest {

    public static void main(String[] args) throws Exception {

        Path root = Files.createTempDirectory(
                "continuum-concurrency-"
        );

        StorageEngine engine =
                new StorageEngine(root, 1024 * 1024);

        Path source = root.resolve("sample.bin");

        Files.write(source, new byte[10 * 1024 * 1024]);

        String fileId = engine.upload(source).getFileId();

        CountDownLatch startSignal = new CountDownLatch(1);

        try (var executor = Executors.newFixedThreadPool(2)) {

            var verification = executor.submit(() -> {

                startSignal.await();

                try {

                    var report =
                            engine.verifyFileParallel(fileId);

                    if (!report.isHealthy()) {
                        throw new IllegalStateException(
                                "Inconsistent verification report"
                        );
                    }

                    System.out.println("Verification: HEALTHY");

                } catch (NoSuchFileException e) {

                    System.out.println(
                            "Verification: File already deleted"
                    );
                }

                return null;
            });

            var deletion = executor.submit(() -> {

                startSignal.await();

                engine.delete(fileId);

                System.out.println("Deletion completed");

                return null;
            });

            startSignal.countDown();

            verification.get();
            deletion.get();
        }

        if (!engine.listFiles().isEmpty()) {
            throw new IllegalStateException(
                    "Deletion failed"
            );
        }

        System.out.println("Concurrency test PASSED");
    }
}