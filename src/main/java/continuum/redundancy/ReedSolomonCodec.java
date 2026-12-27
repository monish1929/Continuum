package continuum.redundancy;

import java.util.Arrays;

public final class ReedSolomonCodec {

    private ReedSolomonCodec() {
    }

    // Multiplication in GF(256)
    private static int multiply(int a, int b) {

        int result = 0;

        while (b != 0) {

            if ((b & 1) != 0) {
                result ^= a;
            }

            a <<= 1;

            if ((a & 0x100) != 0) {
                a ^= 0x11D;
            }

            b >>>= 1;
        }

        return result;
    }

    // Multiplicative inverse
    private static int inverse(int value) {

        if (value == 0) {
            throw new IllegalArgumentException(
                    "Cannot invert zero");
        }

        int result = 1;

        int base = value;

        int power = 254;

        while (power > 0) {

            if ((power & 1) != 0) {
                result = multiply(result, base);
            }

            base = multiply(base, base);

            power >>>= 1;
        }

        return result;
    }

    // Generate two data shards and parity shards
    public static byte[][] encode(
            byte[] dataA,
            byte[] dataB,
            int parityCount) {

        if (dataA == null || dataB == null ||
                parityCount < 1 || parityCount > 2) {

            throw new IllegalArgumentException(
                    "Invalid encoding input");
        }

        int size = Math.max(dataA.length, dataB.length);

        byte[][] shards = new byte[2 + parityCount][size];

        shards[0] = Arrays.copyOf(dataA, size);

        shards[1] = Arrays.copyOf(dataB, size);

        for (int index = 2; index < shards.length; index++) {

            for (int i = 0; i < size; i++) {

                int a = shards[0][i] & 0xFF;

                int b = shards[1][i] & 0xFF;

                int value =
                        multiply(1 ^ index, a) ^
                                multiply(index, b);

                shards[index][i] = (byte) value;
            }
        }

        return shards;
    }

    // Recover all missing shards
    public static byte[][] recover(byte[][] shards) {

        if (shards == null ||
                shards.length < 3 ||
                shards.length > 4) {

            throw new IllegalArgumentException(
                    "Invalid shard configuration");
        }

        int first = -1;

        int second = -1;

        int shardSize = -1;

        // Find two surviving shards
        for (int i = 0; i < shards.length; i++) {

            if (shards[i] != null) {

                if (shardSize == -1) {
                    shardSize = shards[i].length;
                }

                if (shards[i].length != shardSize) {

                    throw new IllegalArgumentException(
                            "Shard size mismatch");
                }

                if (first == -1) {

                    first = i;

                } else if (second == -1) {

                    second = i;
                }
            }
        }

        if (second == -1) {

            throw new IllegalArgumentException(
                    "Not enough surviving shards");
        }

        byte[][] recovered = new byte[shards.length][];

        int divisorInverse = inverse(first ^ second);

        for (int index = 0; index < shards.length; index++) {

            if (shards[index] != null) {

                recovered[index] = shards[index].clone();

                continue;
            }

            recovered[index] = new byte[shardSize];

            for (int i = 0; i < shardSize; i++) {

                int y1 = shards[first][i] & 0xFF;

                int y2 = shards[second][i] & 0xFF;

                int slope = multiply(
                        y1 ^ y2, divisorInverse
                );

                recovered[index][i] = (byte) (
                        y1 ^ multiply(slope, first ^ index)
                );
            }
        }

        return recovered;
    }
}