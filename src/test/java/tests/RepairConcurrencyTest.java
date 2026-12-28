package tests;

import continuum.node.NodeRegistry;
import continuum.node.LocalStorageNode;
import continuum.allocation.RoundRobinAllocator;

import continuum.service.StorageEngine;
import continuum.service.KeyManager;
import continuum.service.MetadataManager;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

public class RepairConcurrencyTest {

    // A test node that temporarily pauses repair
    private static class BlockingStorageNode
            extends LocalStorageNode {

        private volatile boolean blockWrites = false;

        private final CountDownLatch repairStarted =
                new CountDownLatch(1);

        private final CountDownLatch allowRepair =
                new CountDownLatch(1);

        public BlockingStorageNode(
                String nodeId,
                Path root) throws IOException {

            super(nodeId, root);
        }

        @Override
        public void storeChunk(
                String fileId,
                int chunkIndex,
                byte[] data,
                int length
        ) throws IOException {

            if (blockWrites) {

                repairStarted.countDown();

                try {

                    if (!allowRepair.await(
                            10, TimeUnit.SECONDS)) {

                        throw new IOException(
                                "Repair wait timed out");
                    }

                } catch (InterruptedException e) {

                    Thread.currentThread().interrupt();

                    throw new IOException(
                            "Repair interrupted", e);
                }
            }

            super.storeChunk(
                    fileId, chunkIndex, data, length);
        }
    }

    public static void main(String[] args) throws Exception {

        Path root = Files.createTempDirectory(
                "continuum-concurrency-");

        NodeRegistry registry = new NodeRegistry();

        BlockingStorageNode node1 =
                new BlockingStorageNode(
                        "node-1", root.resolve("node-1"));

        registry.registerNode(node1);

        registry.registerNode(
                new LocalStorageNode(
                        "node-2", root.resolve("node-2")));

        registry.registerNode(
                new LocalStorageNode(
                        "node-3", root.resolve("node-3")));

        StorageEngine engine = new StorageEngine(
                root.resolve("storage"),
                4,
                registry,
                new RoundRobinAllocator()
        );

        KeyManager keyManager = new KeyManager(
                root.resolve("keys/continuum.p12"),
                "test-password".toCharArray()
        );

        keyManager.initialize();

        Path source = root.resolve("sample.bin");

        Files.write(source, new byte[]{
                1, 2, 3, 4,
                5, 6, 7, 8,
                9, 10, 11, 12
        });

        var metadata = engine.uploadEncrypted(
                source, keyManager, 2);

        String fileId = metadata.getFileId();

        MetadataManager manager = new MetadataManager(
                root.resolve("storage/metadata"));

        var manifest = manager.loadManifest(fileId);

        System.out.println("Upload successful");

        // Simulate missing chunk
        node1.deleteChunk(fileId, 0);

        node1.blockWrites = true;

        System.out.println("Chunk 0 deleted");

        CountDownLatch deletionStarted =
                new CountDownLatch(1);

        try (ExecutorService executor =
                     Executors.newFixedThreadPool(2)) {

            try {

                // Thread 1: Repair file
                Future<Integer> repairFuture =
                        executor.submit(() -> {

                            System.out.println(
                                    "Repair thread started");

                            return engine.repairFile(fileId);
                        });

                // Wait until repair reaches storage write
                check(
                        node1.repairStarted.await(
                                5, TimeUnit.SECONDS),
                        "Repair did not start"
                );

                System.out.println(
                        "Repair temporarily paused");

                // Thread 2: Attempt deletion
                Future<Void> deleteFuture =
                        executor.submit(() -> {

                            System.out.println(
                                    "Delete thread started");

                            deletionStarted.countDown();

                            engine.deleteEncrypted(
                                    fileId, keyManager);

                            return null;
                        });

                check(
                        deletionStarted.await(
                                5, TimeUnit.SECONDS),
                        "Deletion did not start"
                );

                // Deletion should wait for repair
                try {

                    deleteFuture.get(
                            500, TimeUnit.MILLISECONDS);

                    throw new AssertionError(
                            "Deletion completed during repair");

                } catch (TimeoutException expected) {

                    System.out.println(
                            "Deletion waiting for repair");
                }

                // Allow repair to complete
                node1.allowRepair.countDown();

                int repaired = repairFuture.get(
                        5, TimeUnit.SECONDS);

                check(repaired == 1,
                        "Incorrect repair count");

                System.out.println("Repair completed");

                deleteFuture.get(5, TimeUnit.SECONDS);

                System.out.println("Deletion completed");

            } finally {

                node1.allowRepair.countDown();
            }
        }

        // Verify metadata deletion
        check(
                engine.listFiles().isEmpty(),
                "Metadata still exists"
        );

        // Verify no orphaned chunks remain
        for (var chunk : manifest.getChunks()) {

            for (String nodeId : chunk.getAllNodeIds()) {

                var node = registry.getNode(nodeId);

                boolean exists = node.chunkExists(
                        fileId, chunk.getChunkIndex());

                check(!exists,
                        "Orphaned chunk detected on " + nodeId);
            }
        }

        System.out.println("Remaining files: 0");

        System.out.println("Orphaned chunks: 0");

        System.out.println(
                "\nREPAIR CONCURRENCY TEST PASSED");
    }

    private static void check(
            boolean condition,
            String message) {

        if (!condition) {

            throw new AssertionError(message);
        }
    }
}
