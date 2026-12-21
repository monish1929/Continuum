package tests;

import continuum.node.LocalStorageNode;

import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

public class StorageNodeTest {

    public static void main(String[] args) throws Exception {

        LocalStorageNode node1 = new LocalStorageNode(
                "node-1", Path.of("nodes/node-1")
        );

        LocalStorageNode node2 = new LocalStorageNode(
                "node-2", Path.of("nodes/node-2")
        );

        LocalStorageNode node3 = new LocalStorageNode(
                "node-3", Path.of("nodes/node-3")
        );

        String fileId = UUID.randomUUID().toString();

        byte[] chunk0 = "Hello ".getBytes(StandardCharsets.UTF_8);
        byte[] chunk1 = "World ".getBytes(StandardCharsets.UTF_8);
        byte[] chunk2 = "Continuum".getBytes(StandardCharsets.UTF_8);

        node1.storeChunk(fileId, 0, chunk0, chunk0.length);
        node2.storeChunk(fileId, 1, chunk1, chunk1.length);
        node3.storeChunk(fileId, 2, chunk2, chunk2.length);

        System.out.println("File ID: " + fileId);

        System.out.println("Node 1 has chunk 0: " +
                node1.chunkExists(fileId, 0));

        System.out.println("Node 2 has chunk 1: " +
                node2.chunkExists(fileId, 1));

        System.out.println("Node 3 has chunk 2: " +
                node3.chunkExists(fileId, 2));

        System.out.println("Node 1 has chunk 1: " +
                node1.chunkExists(fileId, 1));

        try (var stream = node1.openChunk(fileId, 0)) {

            System.out.println("Retrieved: " +
                    new String(
                            stream.readAllBytes(),
                            StandardCharsets.UTF_8
                    ));
        }
    }
}