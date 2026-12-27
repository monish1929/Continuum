package tests;

import continuum.redundancy.ReedSolomonCodec;

import java.util.Arrays;

public class ReedSolomonTest {

    public static void main(String[] args) {

        byte[] dataA = {1, 2, 3, 4};

        byte[] dataB = {5, 6, 7, 8};

        byte[][] original = ReedSolomonCodec.encode(
                dataA,
                dataB,
                2
        );

        System.out.println("Data A: " +
                Arrays.toString(original[0]));

        System.out.println("Data B: " +
                Arrays.toString(original[1]));

        System.out.println("Parity 1: " +
                Arrays.toString(original[2]));

        System.out.println("Parity 2: " +
                Arrays.toString(original[3]));

        int passed = 0;

        // Test every possible two-shard failure
        for (int i = 0; i < original.length; i++) {

            for (int j = i + 1; j < original.length; j++) {

                byte[][] damaged = original.clone();

                damaged[i] = null;

                damaged[j] = null;

                byte[][] recovered =
                        ReedSolomonCodec.recover(damaged);

                boolean success =
                        Arrays.deepEquals(original, recovered);

                System.out.println(
                        "Missing shards " + i + ", " + j
                                + " | Recovery: " + success
                );

                if (!success) {

                    throw new AssertionError(
                            "Recovery failed");
                }

                passed++;
            }
        }

        System.out.println("\nTests passed: " + passed + "/6");

        // Test unrecoverable failure
        byte[][] damaged = original.clone();

        damaged[0] = null;
        damaged[1] = null;
        damaged[2] = null;

        boolean rejected = false;

        try {

            ReedSolomonCodec.recover(damaged);

        } catch (IllegalArgumentException e) {

            rejected = true;
        }

        if (!rejected) {

            throw new AssertionError(
                    "Unrecoverable failure was not rejected");
        }

        System.out.println("Three-shard failure test: PASSED");
    }
}