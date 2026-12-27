package tests;

import continuum.redundancy.XorParity;
import continuum.service.EncryptionService;
import continuum.node.LocalStorageNode;
import continuum.util.HashUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Arrays;
import java.util.UUID;

public class EncryptedParityTest {

    public static void main(String[] args) throws Exception {

        Path root = Files.createTempDirectory(
                "continuum-parity-");

        var node1 = new LocalStorageNode(
                "node-1", root.resolve("node-1"));

        var node2 = new LocalStorageNode(
                "node-2", root.resolve("node-2"));

        var node3 = new LocalStorageNode(
                "node-3", root.resolve("node-3"));

        String fileId = UUID.randomUUID().toString();

        EncryptionService encryption =
                new EncryptionService();

        var key = encryption.generateKey();

        byte[] chunkA = {1, 2, 3, 4};

        byte[] chunkB = {5, 6};

        byte[] aadA = (fileId + ":0")
                .getBytes(StandardCharsets.UTF_8);

        byte[] aadB = (fileId + ":1")
                .getBytes(StandardCharsets.UTF_8);

        // Encrypt both chunks
        byte[] encryptedA = encryption.encrypt(
                chunkA, key, aadA
        );

        byte[] encryptedB = encryption.encrypt(
                chunkB, key, aadB
        );

        String hashA = HashUtils.sha256(encryptedA);

        String hashB = HashUtils.sha256(encryptedB);

        // Generate parity from ciphertext
        byte[] parity = XorParity.generatePaddedParity(
                List.of(encryptedA, encryptedB)
        );

        String parityHash = HashUtils.sha256(parity);

        // Distribute data and parity
        node1.storeChunk(fileId, 0,
                encryptedA, encryptedA.length);

        node2.storeChunk(fileId, 1,
                encryptedB, encryptedB.length);

        node3.storeChunk(fileId, 2,
                parity, parity.length);

        System.out.println("Encrypted A size: " +
                encryptedA.length);

        System.out.println("Encrypted B size: " +
                encryptedB.length);

        System.out.println("Parity size: " + parity.length);

        // Simulate missing encrypted chunk B
        node2.deleteChunk(fileId, 1);

        System.out.println("\nChunk B deleted");

        byte[] availableA;

        try (var input = node1.openChunk(fileId, 0)) {

            availableA = input.readAllBytes();
        }

        byte[] availableParity;

        try (var input = node3.openChunk(fileId, 2)) {

            availableParity = input.readAllBytes();
        }

        // Verify surviving inputs
        if (!HashUtils.sha256(availableA).equals(hashA) ||
                !HashUtils.sha256(availableParity).equals(parityHash)) {

            throw new IllegalStateException(
                    "Recovery data corrupted");
        }

        // Recover original encrypted chunk
        byte[] recoveredB =
                XorParity.recoverPaddedMissing(
                        availableParity,
                        List.of(availableA),
                        encryptedB.length
                );

        boolean hashVerified =
                HashUtils.sha256(recoveredB).equals(hashB);

        System.out.println("Recovered encrypted size: " +
                recoveredB.length);

        System.out.println("Recovered hash verified: " +
                hashVerified);

        if (!hashVerified) {

            throw new IllegalStateException("Recovery failed");
        }

        // Decrypt recovered chunk
        byte[] decryptedB = encryption.decrypt(
                recoveredB, key, aadB
        );

        System.out.println("Recovered data: " +
                Arrays.toString(decryptedB));

        System.out.println("Recovery successful: " +
                Arrays.equals(chunkB, decryptedB));
    }
}
