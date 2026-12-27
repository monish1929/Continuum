package tests;

import continuum.service.EncryptionService;
import continuum.service.KeyManager;

import javax.crypto.SecretKey;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.UUID;

public class KeyManagerTest {

    public static void main(String[] args) throws Exception {

        Path root = Files.createTempDirectory(
                "continuum-keystore-");

        Path keyStorePath = root.resolve("continuum.p12");

        // Random password for this temporary test only
        char[] password = UUID.randomUUID()
                .toString().toCharArray();

        try {

            EncryptionService encryptionService =
                    new EncryptionService();

            // First application instance
            KeyManager manager1 =
                    new KeyManager(keyStorePath, password);

            manager1.initialize();

            String fileId = UUID.randomUUID().toString();

            SecretKey originalKey =
                    encryptionService.generateKey();

            manager1.saveKey(fileId, originalKey);

            byte[] original = "Hello Continuum V4"
                    .getBytes(StandardCharsets.UTF_8);

            byte[] encrypted = encryptionService.encrypt(
                    original, originalKey);

            System.out.println("Key saved successfully");

            // Simulate application restart
            KeyManager manager2 =
                    new KeyManager(keyStorePath, password);

            SecretKey recoveredKey =
                    manager2.getKey(fileId);

            byte[] decrypted = encryptionService.decrypt(
                    encrypted, recoveredKey);

            boolean identical =
                    Arrays.equals(original, decrypted);

            System.out.println("Key loaded successfully");

            System.out.println("Decrypted data: " +
                    new String(decrypted, StandardCharsets.UTF_8));

            System.out.println("Data identical: " + identical);

            if (!identical) {
                throw new AssertionError("Recovery failed");
            }

        } finally {

            Arrays.fill(password, '\0');

            Files.deleteIfExists(keyStorePath);
            Files.deleteIfExists(root);
        }
    }
}