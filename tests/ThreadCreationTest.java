package tests;

class ChunkTask implements Runnable {

    private final int chunkIndex;

    public ChunkTask(int chunkIndex) {
        this.chunkIndex = chunkIndex;
    }

    @Override
    public void run() {

        System.out.println(
            "Verifying chunk " + chunkIndex +
            " using " + Thread.currentThread().getName()
        );
    }
}

public class ThreadCreationTest {

    public static void main(String[] args) {

        Thread t1 = new Thread(new ChunkTask(0));
        Thread t2 = new Thread(new ChunkTask(1));
        Thread t3 = new Thread(new ChunkTask(2));

        t1.start();
        t2.start();
        t3.start();

        System.out.println("Main thread finished");
    }
}