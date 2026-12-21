package tests;

public class ThreadJoinTest {

    public static void main(String[] args)
            throws InterruptedException {

        Thread t1 = new Thread(() -> {

            System.out.println("Verifying chunk 0");

            try {
                Thread.sleep(2000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }

            System.out.println("Chunk 0 verified");
        });

        t1.start();

        t1.join();

        System.out.println("Integrity report generated");
    }
}