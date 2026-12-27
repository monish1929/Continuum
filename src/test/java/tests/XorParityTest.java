package tests;

import continuum.redundancy.XorParity;

import java.util.List;
import java.util.Arrays;

public class XorParityTest {

    public static void main(String[] args) {

        byte[] chunkA = {1, 2, 3, 4};

        byte[] chunkB = {5, 6, 7, 8};

        // Generate parity
        byte[] parity = XorParity.generateParity(
                List.of(chunkA, chunkB)
        );

        System.out.println(
                "Chunk A: " + Arrays.toString(chunkA));

        System.out.println(
                "Chunk B: " + Arrays.toString(chunkB));

        System.out.println(
                "Parity: " + Arrays.toString(parity));

        // Recover missing chunk A
        byte[] recoveredA = XorParity.recoverMissing(
                parity,
                List.of(chunkB)
        );

        System.out.println("\nRecovered A: " +
                Arrays.toString(recoveredA));

        System.out.println("Recovery A successful: " +
                Arrays.equals(chunkA, recoveredA));

        // Recover missing chunk B
        byte[] recoveredB = XorParity.recoverMissing(
                parity,
                List.of(chunkA)
        );

        System.out.println("\nRecovered B: " +
                Arrays.toString(recoveredB));

        System.out.println("Recovery B successful: " +
                Arrays.equals(chunkB, recoveredB));
    }
}
