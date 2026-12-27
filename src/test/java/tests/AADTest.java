package tests;

import continuum.service.EncryptionService;
import javax.crypto.SecretKey;
import javax.crypto.AEADBadTagException;
import java.nio.charset.StandardCharsets;

public class AADTest {

    public static void main(String[] args) throws Exception {

        EncryptionService service = new EncryptionService();

        SecretKey key = service.generateKey();

        byte[] data = "Hello Continuum"
                .getBytes(StandardCharsets.UTF_8);

        byte[] aad = "file-1:chunk-0"
                .getBytes(StandardCharsets.UTF_8);

        byte[] encrypted = service.encrypt(data, key, aad);

        byte[] decrypted = service.decrypt(encrypted, key, aad);

        System.out.println("Decrypted: " +
                new String(decrypted, StandardCharsets.UTF_8));

        byte[] wrongAAD = "file-1:chunk-1"
                .getBytes(StandardCharsets.UTF_8);

        try {

            service.decrypt(encrypted, key, wrongAAD);

            throw new AssertionError("Wrong AAD accepted");

        } catch (AEADBadTagException e) {

            System.out.println("Wrong AAD test: PASSED");
        }
    }
}