package tests;
import continuum.util.HashUtils;

public class HashUtilsTest {

    public static void main(String[] args) throws Exception {

        byte[] data1 = {65, 66, 67, 68, 69};

        byte[] data2 = {65, 66, 67};

        String hash1 = HashUtils.sha256(data1, 3);

        String hash2 = HashUtils.sha256(data2);

        System.out.println("Hash 1: " + hash1);
        System.out.println("Hash 2: " + hash2);

        System.out.println("Match: " + hash1.equals(hash2));
    }
}