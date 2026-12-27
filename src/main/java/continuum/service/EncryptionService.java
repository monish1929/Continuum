package continuum.service;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import java.security.SecureRandom;
import java.security.GeneralSecurityException;
import java.nio.ByteBuffer;

public class EncryptionService {

    private static final int KEY_SIZE = 256;
    private static final int IV_SIZE = 12;
    private static final int TAG_SIZE = 128;

    public static final int ENCRYPTION_OVERHEAD =
            IV_SIZE + TAG_SIZE / 8;

    private static final String ALGORITHM =
            "AES/GCM/NoPadding";

    private final SecureRandom random = new SecureRandom();

    public SecretKey generateKey()
            throws GeneralSecurityException {

        KeyGenerator generator =
                KeyGenerator.getInstance("AES");

        generator.init(KEY_SIZE);

        return generator.generateKey();
    }

    // Encryption without AAD
    public byte[] encrypt(byte[] data, SecretKey key)
            throws GeneralSecurityException {

        return encrypt(data, key, new byte[0]);
    }

    // Encryption with AAD
    public byte[] encrypt(
            byte[] data,
            SecretKey key,
            byte[] aad)
            throws GeneralSecurityException {

        byte[] iv = new byte[IV_SIZE];

        random.nextBytes(iv);

        Cipher cipher = Cipher.getInstance(ALGORITHM);

        GCMParameterSpec spec =
                new GCMParameterSpec(TAG_SIZE, iv);

        cipher.init(Cipher.ENCRYPT_MODE, key, spec);

        cipher.updateAAD(aad);

        byte[] encrypted = cipher.doFinal(data);

        ByteBuffer buffer = ByteBuffer.allocate(
                IV_SIZE + encrypted.length
        );

        buffer.put(iv);
        buffer.put(encrypted);

        return buffer.array();
    }

    // Decryption without AAD
    public byte[] decrypt(byte[] encryptedData, SecretKey key)
            throws GeneralSecurityException {

        return decrypt(encryptedData, key, new byte[0]);
    }

    // Decryption with AAD
    public byte[] decrypt(
            byte[] encryptedData,
            SecretKey key,
            byte[] aad)
            throws GeneralSecurityException {

        if (encryptedData == null ||
                encryptedData.length < ENCRYPTION_OVERHEAD) {

            throw new GeneralSecurityException(
                    "Invalid encrypted data");
        }

        ByteBuffer buffer = ByteBuffer.wrap(encryptedData);

        byte[] iv = new byte[IV_SIZE];

        buffer.get(iv);

        byte[] ciphertext = new byte[buffer.remaining()];

        buffer.get(ciphertext);

        Cipher cipher = Cipher.getInstance(ALGORITHM);

        GCMParameterSpec spec =
                new GCMParameterSpec(TAG_SIZE, iv);

        cipher.init(Cipher.DECRYPT_MODE, key, spec);

        cipher.updateAAD(aad);

        return cipher.doFinal(ciphertext);
    }
}