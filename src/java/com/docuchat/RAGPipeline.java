
package src.java.com.docuchat;



import java.util.List;

public class RAGPipeline{

    private PDFReader pdfReader = new PDFReader();
    private TextChunker textChunker = new TextChunker();
    private EmbeddingService embeddingService = new EmbeddingService();
    private VectorStore vectorStore = new VectorStore();
    private Retriever retriever = new Retriever();
    private GeminiService geminiService = new GeminiService();

    public void loadDocument(String filePath) throws Exception {

        System.out.println("Reading PDF...");

        String text = pdfReader.readPDF(filePath);

        if (text.isBlank()) {
            throw new RuntimeException("PDF contains no readable text.");
        }

        System.out.println("Splitting PDF...");

        List<String> chunks = textChunker.splitText(text, 1000);

        System.out.println("Total chunks: " + chunks.size());

        System.out.println("Generating embeddings...");

        for (String chunk : chunks) {

            List<Double> vector =
                    embeddingService.getEmbedding(chunk);

            vectorStore.addData(chunk, vector);
        }

        System.out.println("PDF loaded successfully!");
    }

    public String askQuestion(String question) throws Exception {

        System.out.println("Generating question embedding...");

        List<Double> queryVector =
                embeddingService.getEmbedding(question);

        System.out.println("Finding relevant PDF content...");

        String context = retriever.retrieve(
                queryVector, vectorStore
        );

        if (context == null || context.isBlank()) {
            return "No relevant content found in the PDF.";
        }

        System.out.println("Generating answer using Gemini...");

        return geminiService.generateAnswer(question, context);
    }

    /**
     * Returns the number of text chunks stored for the currently loaded PDF.
     */
    public int getChunkCount() {
        return vectorStore.getChunks().size();
    }

    /**
     * Clears the vector store so previous document chunks and embeddings are removed.
     */
    public void reset() {
        this.vectorStore = new VectorStore();
    }
}
