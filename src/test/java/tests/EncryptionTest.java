package tests;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import java.security.SecureRandom;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

public class EncryptionTest {

    public static void main(String[] args) throws Exception {

        String original = "Hello Continuum";

        // 1. Generate a secret key
        KeyGenerator generator = KeyGenerator.getInstance("AES");
        generator.init(256);

        SecretKey key = generator.generateKey();

        // 2. Generate a random initialization vector
        byte[] iv = new byte[12];
        new SecureRandom().nextBytes(iv);

        // 3. Initialize encryption
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");

        GCMParameterSpec spec = new GCMParameterSpec(128, iv);

        cipher.init(Cipher.ENCRYPT_MODE, key, spec);

        // 4. Encrypt
        byte[] encrypted = cipher.doFinal(
                original.getBytes(StandardCharsets.UTF_8)
        );
        encrypted[0] = (byte) (encrypted[0] ^ 1); //modifiing data
        // 5. Initialize decryption
        cipher.init(Cipher.DECRYPT_MODE, key, spec);

        // 6. Decrypt
        byte[] decrypted = cipher.doFinal(encrypted);

        System.out.println("Original: " + original);

        System.out.println("Encrypted: " +
                Base64.getEncoder().encodeToString(encrypted));

        System.out.println("Decrypted: " +
                new String(decrypted, StandardCharsets.UTF_8));
    }
}