package continuum;

import continuum.model.FileMetaData;
import continuum.service.StorageEngine;
import java.nio.file.Path;
import java.util.List;
import java.util.Scanner;

public class Main {

    private static final int CHUNK_SIZE = 4 * 1024 * 1024;

    public static void main(String[] args) throws Exception {

        StorageEngine engine = new StorageEngine(
            Path.of("storage"),
            CHUNK_SIZE
        );

        try (Scanner scanner = new Scanner(System.in)) {

            System.out.println("==============================");
            System.out.println("      CONTINUUM V1.0.0");
            System.out.println("      Local Storage Engine");
            System.out.println("==============================");

            while (true) {

                printMenu();

                if (!scanner.hasNextLine()) {
                    return;
                }

                String choice = scanner.nextLine().trim();

                try {

                    switch (choice) {

                        case "1":
                            upload(engine, scanner);
                            break;

                        case "2":
                            download(engine, scanner);
                            break;

                        case "3":
                            listFiles(engine);
                            break;

                        case "4":
                            delete(engine, scanner);
                            break;

                        case "5":
                            verify(engine, scanner);
                            break;

                        case "6":
                            System.out.println(
                                "Thank you for using Continuum!"
                            );
                            return;

                        default:
                            System.out.println("Invalid choice");
                    }

                } catch (Exception e) {

                    System.out.println(
                        "Operation failed: " + e.getMessage()
                    );
                }
            }
        }
    }

    private static void printMenu() {

        System.out.println("\n------------------------------");
        System.out.println("1. Upload file");
        System.out.println("2. Download file");
        System.out.println("3. List stored files");
        System.out.println("4. Delete file");
        System.out.println("5. Verify file integrity");
        System.out.println("6. Exit");
        System.out.print("Enter your choice: ");
    }

    private static void upload(
            StorageEngine engine,
            Scanner scanner
    ) throws Exception {

        System.out.print("Enter source file path: ");

        Path source = Path.of(scanner.nextLine().trim());

        FileMetaData metadata = engine.upload(source);

        System.out.println("\nUpload successful!");
        printMetadata(metadata);
    }

    private static void download(
            StorageEngine engine,
            Scanner scanner
    ) throws Exception {

        System.out.print("Enter file ID: ");

        String fileId = scanner.nextLine().trim();

        System.out.print("Enter destination file path: ");

        Path destination = Path.of(
            scanner.nextLine().trim()
        );

        engine.download(fileId, destination);

        System.out.println("Download successful!");
        System.out.println(
            "Saved to: " + destination.toAbsolutePath()
        );
    }

    private static void listFiles(
            StorageEngine engine
    ) throws Exception {

        List<FileMetaData> files = engine.listFiles();

        if (files.isEmpty()) {

            System.out.println("No files stored.");
            return;
        }

        System.out.println(
            "\nTotal stored files: " + files.size()
        );

        for (FileMetaData metadata : files) {

            System.out.println("------------------------------");
            printMetadata(metadata);
        }
    }

    private static void delete(
            StorageEngine engine,
            Scanner scanner
    ) throws Exception {

        System.out.print("Enter file ID: ");

        String fileId = scanner.nextLine().trim();

        System.out.print("Confirm deletion (yes/no): ");

        String confirmation = scanner.nextLine().trim();

        if (!confirmation.equalsIgnoreCase("yes")) {

            System.out.println("Deletion cancelled.");
            return;
        }

        engine.delete(fileId);

        System.out.println("File deleted successfully!");
    }

    private static void verify(
            StorageEngine engine,
            Scanner scanner
    ) throws Exception {

        System.out.print("Enter file ID: ");

        String fileId = scanner.nextLine().trim();

        boolean valid = engine.verify(fileId);

        if (valid) {

            System.out.println(
                "Integrity verified: File is healthy."
            );

        } else {

            System.out.println(
                "Integrity verification failed: File is corrupted."
            );
        }
    }

    private static void printMetadata(
            FileMetaData metadata
    ) {

        System.out.println(
            "File ID: " + metadata.getFileId()
        );

        System.out.println(
            "File name: " + metadata.getFileName()
        );

        System.out.println(
            "File size: " + metadata.getFileSize() + " bytes"
        );

        System.out.println(
            "Total chunks: " + metadata.getTotalChunks()
        );

        System.out.println(
            "Chunk size: " + metadata.getChunkSize() + " bytes"
        );

        System.out.println(
            "SHA-256: " + metadata.getFileHash()
        );

        System.out.println(
            "Uploaded at: " + metadata.getUploadedAt()
        );
    }
}