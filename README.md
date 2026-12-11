# DocuChat AI

DocuChat AI is a PDF question-answering web application built with **Java 21**, **Apache PDFBox**, **Gson**, and **Google Gemini** (`gemini-embedding-001` & `gemini-3.8-flash`), paired with a responsive dark-mode HTML/CSS/JavaScript interface.

## Features

- **PDF Upload & Processing**: Drag-and-drop or browse to upload `.pdf` files (up to 20 MB) with client- and server-side validation for invalid or oversized files.
- **Retrieval-Augmented Generation (RAG)**:
  - Extracts PDF text with Apache PDFBox (`PDFReader`).
  - Splits text into 1,000-character chunks (`TextChunker`).
  - Generates vector embeddings via Gemini (`EmbeddingService`).
  - Finds the best matching context using cosine similarity (`Retriever` + `VectorStore`).
  - Generates grounded answers using Gemini (`GeminiService`).
- **Clean Session Switching**: Uploading a new PDF clears the previous document and stored embeddings.
- **Secure API Key Handling**: `GEMINI_API_KEY` is read strictly on the Java backend and never exposed to the browser.
- **CLI Support Preserved**: You can still run the original terminal version via `Main.java`.

## Prerequisites

- **Java 21** (JDK 21)
- **Maven** (or IntelliJ IDEA with built-in Maven)
- A **Google Gemini API key** set as an environment variable named `GEMINI_API_KEY`

## Setup & Run

1. **Set your Gemini API key** (never commit your key):

   On Windows PowerShell:
   ```powershell
   $env:GEMINI_API_KEY = "your-api-key-here"
   ```

2. **Compile the project**:
   ```powershell
   mvn compile
   ```

3. **Start the Web Application**:
   - **In IntelliJ IDEA**: Open `src/java/com/docuchat/WebServer.java` and click **Run** (make sure `GEMINI_API_KEY` is configured in your environment or Run Configuration).
   - **From terminal** (build classpath and launch):
     ```powershell
     mvn dependency:build-classpath -Dmdep.outputFile=target/cp.txt
     $cp = "target/classes;" + (Get-Content target/cp.txt)
     java -cp $cp src.java.com.docuchat.WebServer
     ```

4. **Open in your browser**:
   Visit `http://localhost:8080` (you can override the port with the `PORT` environment variable).

5. **Optional — Run the original terminal version**:
   Run `src/java/com/docuchat/Main.java`.

## Project Structure

```text
DocuChat/
├── pom.xml
├── sample.pdf
├── web/
│   ├── index.html
│   ├── styles.css
│   └── app.js
└── src/java/com/docuchat/
    ├── WebServer.java        # Built-in Java HTTP server & REST endpoints
    ├── Main.java             # Original terminal CLI entry point
    ├── RAGPipeline.java      # Coordinates PDF loading, retrieval & answering
    ├── PDFReader.java        # PDFBox text extraction
    ├── TextChunker.java      # Splits PDF text into chunks
    ├── EmbeddingService.java # Gemini embedding generation
    ├── VectorStore.java      # In-memory chunk & vector storage
    ├── Retriever.java        # Cosine-similarity search
    └── GeminiService.java    # Gemini answer generation with retries
```
