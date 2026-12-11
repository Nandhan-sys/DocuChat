
package src.java.com.docuchat;

import java.util.Scanner;

public class Main {

    public static void main(String[] args) {

        Scanner scanner = new Scanner(System.in);

        try {
            RAGPipeline pipeline = new RAGPipeline();

            System.out.println("===== DocuChat AI =====");
            System.out.print("Enter PDF file path: ");

            String filePath = scanner.nextLine();

            // Load the PDF
            pipeline.loadDocument(filePath);

            // Ask questions
            while (true) {

                System.out.print("\nAsk a question (type exit to quit): ");

                String question = scanner.nextLine();

                if (question.equalsIgnoreCase("exit")) {
                    break;
                }

                if (question.isBlank()) {
                    System.out.println("Please enter a question.");
                    continue;
                }

                String answer = pipeline.askQuestion(question);

                System.out.println("\nDocuChat AI: " + answer);
            }

        } catch (Exception e) {
            System.out.println("Error: " + e.getMessage());
            e.printStackTrace();
        } finally {
            scanner.close();
        }
    }
}
