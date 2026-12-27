package tests;

import continuum.service.EncryptionService;

import javax.crypto.SecretKey;
import javax.crypto.AEADBadTagException;
import java.security.SecureRandom;
import java.util.Arrays;

public class EncryptionServiceTest {

    public static void main(String[] args) throws Exception {

        EncryptionService service = new EncryptionService();

        SecretKey key = service.generateKey();

        byte[] original = new byte[1024 * 1024];

        new SecureRandom().nextBytes(original);

        // Test 1: Encryption and decryption
        byte[] encrypted = service.encrypt(original, key);

        byte[] decrypted = service.decrypt(encrypted, key);

        System.out.println("Original size: " + original.length);

        System.out.println("Encrypted size: " + encrypted.length);

        System.out.println("Encryption overhead: " +
                (encrypted.length - original.length));

        System.out.println("Data identical: " +
                Arrays.equals(original, decrypted));

        // Test 2: Encrypt the same data again
        byte[] encryptedAgain = service.encrypt(original, key);

        System.out.println("Different ciphertexts: " +
                !Arrays.equals(encrypted, encryptedAgain));

        // Test 3: Wrong key
        SecretKey wrongKey = service.generateKey();

        try {

            service.decrypt(encrypted, wrongKey);

            System.out.println("Wrong key test: FAILED");

        } catch (AEADBadTagException e) {

            System.out.println("Wrong key test: PASSED");
        }

        // Test 4: Corrupted data
        encrypted[12] ^= 1;

        try {

            service.decrypt(encrypted, key);

            System.out.println("Corruption test: FAILED");

        } catch (AEADBadTagException e) {

            System.out.println("Corruption test: PASSED");
        }
    }
}