package src.java.com.docuchat;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Built-in HTTP web server for DocuChat AI.
 * Serves the web interface and connects frontend requests to the existing RAGPipeline.
 */
public class WebServer {

    private static final int DEFAULT_PORT = 8080;
    private static final long MAX_PDF_SIZE_BYTES = 20L * 1024 * 1024; // 20 MB limit
    private static final long MAX_REQUEST_SIZE_BYTES = MAX_PDF_SIZE_BYTES + (256L * 1024);

    private static final Path WEB_DIR = Paths.get("web");
    private static final Path UPLOAD_DIR = Paths.get("uploads");

    private static final Gson GSON = new Gson();
    private static final Pattern FILENAME_PATTERN = Pattern.compile("filename=\"([^\"]*)\"");

    // Shared RAG pipeline and document state (guarded by stateLock / busy flag)
    private final Object stateLock = new Object();
    private RAGPipeline pipeline = new RAGPipeline();
    private String status = "idle"; // idle | processing | ready | error
    private String currentFileName = null;
    private long currentFileSize = 0;
    private int currentChunkCount = 0;
    private String errorMessage = null;
    private boolean busy = false;

    public static void main(String[] args) throws IOException {
        int port = resolvePort();
        WebServer app = new WebServer();
        app.start(port);
    }

    private static int resolvePort() {
        String envPort = System.getenv("PORT");
        if (envPort != null && !envPort.isBlank()) {
            try {
                return Integer.parseInt(envPort.trim());
            } catch (NumberFormatException ignored) {
                System.out.println("Invalid PORT value '" + envPort + "', falling back to " + DEFAULT_PORT);
            }
        }
        return DEFAULT_PORT;
    }

    public void start(int port) throws IOException {
        Files.createDirectories(UPLOAD_DIR);

        HttpServer server = HttpServer.create(new InetSocketAddress(port), 0);
        server.createContext("/api/status", this::handleStatus);
        server.createContext("/api/upload", this::handleUpload);
        server.createContext("/api/ask", this::handleAsk);
        server.createContext("/api/clear", this::handleClear);
        server.createContext("/", this::handleStatic);

        server.setExecutor(Executors.newFixedThreadPool(4));
        server.start();

        System.out.println("===========================================");
        System.out.println(" DocuChat AI Web Server is running!");
        System.out.println(" Open in browser: http://localhost:" + port);
        System.out.println("===========================================");
    }

    private void handleStatus(HttpExchange exchange) throws IOException {
        if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendError(exchange, 405, "Method not allowed.");
            return;
        }

        JsonObject payload = buildStatusJson();
        sendJson(exchange, 200, payload);
    }

    private void handleClear(HttpExchange exchange) throws IOException {
        if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendError(exchange, 405, "Method not allowed.");
            return;
        }

        synchronized (stateLock) {
            if (busy) {
                sendError(exchange, 409, "A request is currently in progress. Please wait a moment.");
                return;
            }
            pipeline.reset();
            pipeline = new RAGPipeline();
            status = "idle";
            currentFileName = null;
            currentFileSize = 0;
            currentChunkCount = 0;
            errorMessage = null;
        }

        sendJson(exchange, 200, buildStatusJson());
    }

    private void handleUpload(HttpExchange exchange) throws IOException {
        if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendError(exchange, 405, "Method not allowed.");
            return;
        }

        if (!isApiKeyConfigured()) {
            sendError(exchange, 500, "Gemini API key is not configured on the server. Set GEMINI_API_KEY and restart.");
            return;
        }

        // Check Content-Length header early to reject huge files immediately
        String contentLengthHeader = exchange.getRequestHeaders().getFirst("Content-Length");
        if (contentLengthHeader != null) {
            try {
                long contentLength = Long.parseLong(contentLengthHeader.trim());
                if (contentLength > MAX_REQUEST_SIZE_BYTES) {
                    sendError(exchange, 413, "File is too large. Maximum allowed PDF size is 20 MB.");
                    return;
                }
            } catch (NumberFormatException ignored) {
                // Fall back to streaming byte limit check below
            }
        }

        String contentType = exchange.getRequestHeaders().getFirst("Content-Type");
        if (contentType == null || !contentType.toLowerCase().contains("multipart/form-data")) {
            sendError(exchange, 400, "Invalid upload format. Please upload a PDF using multipart/form-data.");
            return;
        }

        String boundary = extractBoundary(contentType);
        if (boundary == null || boundary.isBlank()) {
            sendError(exchange, 400, "Missing multipart boundary in upload request.");
            return;
        }

        UploadedFile uploaded;
        try {
            byte[] rawBody = readRequestBytesWithLimit(exchange.getRequestBody(), MAX_REQUEST_SIZE_BYTES);
            uploaded = parseMultipartPdf(rawBody, boundary);
        } catch (PayloadTooLargeException e) {
            sendError(exchange, 413, e.getMessage());
            return;
        } catch (IllegalArgumentException e) {
            sendError(exchange, 400, e.getMessage());
            return;
        }

        // Validate PDF file extension, size, non-emptiness, and PDF signature
        if (uploaded == null || uploaded.bytes.length == 0) {
            sendError(exchange, 400, "Uploaded file is empty. Please select a valid PDF.");
            return;
        }
        if (uploaded.bytes.length > MAX_PDF_SIZE_BYTES) {
            sendError(exchange, 413, "File is too large. Maximum allowed PDF size is 20 MB.");
            return;
        }
        if (!uploaded.fileName.toLowerCase().endsWith(".pdf") || !hasPdfSignature(uploaded.bytes)) {
            sendError(exchange, 400, "Invalid PDF file. Please upload a valid .pdf document.");
            return;
        }

        RAGPipeline newPipeline;
        synchronized (stateLock) {
            if (busy) {
                sendError(exchange, 409, "Another document or question is currently being processed. Please wait.");
                return;
            }
            // Clear the previous document and its stored embeddings before loading the new PDF
            pipeline.reset();
            newPipeline = new RAGPipeline();
            pipeline = newPipeline;
            busy = true;
            status = "processing";
            currentFileName = uploaded.fileName;
            currentFileSize = uploaded.bytes.length;
            currentChunkCount = 0;
            errorMessage = null;
        }

        Path tempFile = null;
        try {
            Files.createDirectories(UPLOAD_DIR);
            tempFile = Files.createTempFile(UPLOAD_DIR, "docuchat-", ".pdf");
            Files.write(tempFile, uploaded.bytes);

            newPipeline.loadDocument(tempFile.toString());

            int chunkCount = newPipeline.getChunkCount();
            synchronized (stateLock) {
                status = "ready";
                currentChunkCount = chunkCount;
                errorMessage = null;
                busy = false;
            }

            sendJson(exchange, 200, buildStatusJson());
        } catch (Exception e) {
            String friendlyError = toFriendlyPdfError(e);
            synchronized (stateLock) {
                pipeline.reset();
                pipeline = new RAGPipeline();
                status = "error";
                currentChunkCount = 0;
                errorMessage = friendlyError;
                busy = false;
            }
            int code = friendlyError.contains("API key") ? 500 : 400;
            sendError(exchange, code, friendlyError);
        } finally {
            if (tempFile != null) {
                try {
                    Files.deleteIfExists(tempFile);
                } catch (IOException ignored) {
                    // Best-effort cleanup of temporary upload file
                }
            }
        }
    }

    private void handleAsk(HttpExchange exchange) throws IOException {
        if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendError(exchange, 405, "Method not allowed.");
            return;
        }

        if (!isApiKeyConfigured()) {
            sendError(exchange, 500, "Gemini API key is not configured on the server. Set GEMINI_API_KEY and restart.");
            return;
        }

        String question;
        try {
            byte[] bodyBytes = readRequestBytesWithLimit(exchange.getRequestBody(), 64 * 1024);
            String bodyText = new String(bodyBytes, StandardCharsets.UTF_8);
            JsonObject json = JsonParser.parseString(bodyText).getAsJsonObject();
            question = json.has("question") && !json.get("question").isJsonNull()
                    ? json.get("question").getAsString().trim()
                    : "";
        } catch (Exception e) {
            sendError(exchange, 400, "Invalid JSON request body.");
            return;
        }

        if (question.isBlank()) {
            sendError(exchange, 400, "Please enter a question.");
            return;
        }

        RAGPipeline activePipeline;
        String activeFileName;
        synchronized (stateLock) {
            if (busy) {
                sendError(exchange, 409, "Please wait for the current operation to finish.");
                return;
            }
            if (!"ready".equals(status) || pipeline.getChunkCount() == 0) {
                sendError(exchange, 400, "Please upload and process a PDF document before asking questions.");
                return;
            }
            busy = true;
            activePipeline = pipeline;
            activeFileName = currentFileName;
        }

        try {
            String answer = activePipeline.askQuestion(question);
            JsonObject response = new JsonObject();
            response.addProperty("answer", answer);
            response.addProperty("fileName", activeFileName);
            sendJson(exchange, 200, response);
        } catch (Exception e) {
            String message = e.getMessage() != null && !e.getMessage().isBlank()
                    ? e.getMessage()
                    : "Failed to generate an answer from Gemini.";
            sendError(exchange, 500, message);
        } finally {
            synchronized (stateLock) {
                busy = false;
            }
        }
    }

    private void handleStatic(HttpExchange exchange) throws IOException {
        if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendError(exchange, 405, "Method not allowed.");
            return;
        }

        String requestPath = exchange.getRequestURI().getPath();
        if (requestPath == null || requestPath.equals("/")) {
            requestPath = "/index.html";
        }

        // Prevent directory traversal outside web/
        Path resolved = WEB_DIR.resolve(requestPath.substring(1)).normalize();
        if (!resolved.startsWith(WEB_DIR.normalize()) || !Files.exists(resolved) || Files.isDirectory(resolved)) {
            sendError(exchange, 404, "Page not found.");
            return;
        }

        byte[] content = Files.readAllBytes(resolved);
        Headers headers = exchange.getResponseHeaders();
        headers.set("Content-Type", guessContentType(resolved.toString()));
        headers.set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(200, content.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(content);
        }
    }

    private JsonObject buildStatusJson() {
        JsonObject obj = new JsonObject();
        synchronized (stateLock) {
            obj.addProperty("status", status);
            obj.addProperty("fileName", currentFileName);
            obj.addProperty("fileSize", currentFileSize);
            obj.addProperty("chunkCount", currentChunkCount);
            obj.addProperty("errorMessage", errorMessage);
        }
        obj.addProperty("apiKeyConfigured", isApiKeyConfigured());
        obj.addProperty("maxFileSizeMb", MAX_PDF_SIZE_BYTES / (1024 * 1024));
        return obj;
    }

    private boolean isApiKeyConfigured() {
        String key = System.getenv("GEMINI_API_KEY");
        return key != null && !key.isBlank();
    }

    private String toFriendlyPdfError(Exception e) {
        String msg = e.getMessage() != null ? e.getMessage().trim() : "";
        String type = e.getClass().getSimpleName();
        if (msg.contains("no readable text")) {
            return "This PDF contains no readable text (it may be empty or scanned images).";
        }
        if (msg.contains("Gemini API key")) {
            return "Gemini API key is not configured on the server. Set GEMINI_API_KEY and restart.";
        }
        if (msg.contains("Gemini API error")) {
            return msg;
        }
        if (e instanceof java.net.ConnectException
                || e instanceof java.net.UnknownHostException
                || e instanceof java.nio.channels.UnresolvedAddressException
                || e instanceof java.net.http.HttpTimeoutException
                || e instanceof javax.net.ssl.SSLException) {
            return "Unable to reach the Gemini API (" + type + "). Check your internet connection and try again.";
        }
        String detail = msg.isBlank() ? type : msg;
        return "Could not process the PDF file: " + detail;
    }

    private void sendJson(HttpExchange exchange, int statusCode, JsonObject json) throws IOException {
        byte[] bytes = GSON.toJson(json).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(statusCode, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }

    private void sendError(HttpExchange exchange, int statusCode, String message) throws IOException {
        JsonObject error = new JsonObject();
        error.addProperty("error", message);
        sendJson(exchange, statusCode, error);
    }

    private static String guessContentType(String fileName) {
        String lower = fileName.toLowerCase();
        if (lower.endsWith(".html")) return "text/html; charset=utf-8";
        if (lower.endsWith(".css")) return "text/css; charset=utf-8";
        if (lower.endsWith(".js")) return "application/javascript; charset=utf-8";
        if (lower.endsWith(".svg")) return "image/svg+xml";
        if (lower.endsWith(".png")) return "image/png";
        return "application/octet-stream";
    }

    private static byte[] readRequestBytesWithLimit(InputStream input, long maxBytes)
            throws IOException, PayloadTooLargeException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] chunk = new byte[8192];
        long total = 0;
        int read;
        while ((read = input.read(chunk)) != -1) {
            total += read;
            if (total > maxBytes) {
                throw new PayloadTooLargeException("File is too large. Maximum allowed PDF size is 20 MB.");
            }
            buffer.write(chunk, 0, read);
        }
        return buffer.toByteArray();
    }

    private static String extractBoundary(String contentType) {
        for (String part : contentType.split(";")) {
            String trimmed = part.trim();
            if (trimmed.toLowerCase().startsWith("boundary=")) {
                String value = trimmed.substring("boundary=".length()).trim();
                if (value.startsWith("\"") && value.endsWith("\"") && value.length() >= 2) {
                    value = value.substring(1, value.length() - 1);
                }
                return value;
            }
        }
        return null;
    }

    /**
     * Parses a multipart/form-data payload on raw bytes so binary PDF data is never corrupted.
     */
    private static UploadedFile parseMultipartPdf(byte[] body, String boundary) {
        byte[] boundaryMarker = ("--" + boundary).getBytes(StandardCharsets.ISO_8859_1);
        byte[] headerSeparator = "\r\n\r\n".getBytes(StandardCharsets.ISO_8859_1);
        byte[] crlfBoundary = ("\r\n--" + boundary).getBytes(StandardCharsets.ISO_8859_1);

        int searchFrom = 0;
        while (true) {
            int partMarker = indexOf(body, boundaryMarker, searchFrom);
            if (partMarker == -1) {
                break;
            }

            int afterMarker = partMarker + boundaryMarker.length;
            // End boundary "--<boundary>--"
            if (afterMarker + 1 < body.length && body[afterMarker] == '-' && body[afterMarker + 1] == '-') {
                break;
            }

            // Skip CRLF after boundary marker
            int headersStart = afterMarker;
            if (headersStart + 1 < body.length && body[headersStart] == '\r' && body[headersStart + 1] == '\n') {
                headersStart += 2;
            }

            int headersEnd = indexOf(body, headerSeparator, headersStart);
            if (headersEnd == -1) {
                break;
            }

            String partHeaders = new String(body, headersStart, headersEnd - headersStart, StandardCharsets.UTF_8);
            int contentStart = headersEnd + headerSeparator.length;

            int nextBoundary = indexOf(body, crlfBoundary, contentStart);
            if (nextBoundary == -1) {
                throw new IllegalArgumentException("Malformed multipart upload data.");
            }

            Matcher matcher = FILENAME_PATTERN.matcher(partHeaders);
            if (matcher.find()) {
                String rawName = matcher.group(1);
                String safeName = sanitizeFileName(rawName);
                byte[] fileBytes = Arrays.copyOfRange(body, contentStart, nextBoundary);
                return new UploadedFile(safeName, fileBytes);
            }

            searchFrom = nextBoundary + 2; // move past \r\n to next --boundary
        }

        throw new IllegalArgumentException("No PDF file found in upload request.");
    }

    private static String sanitizeFileName(String rawName) {
        if (rawName == null || rawName.isBlank()) {
            return "document.pdf";
        }
        String normalized = rawName.replace('\\', '/');
        int lastSlash = normalized.lastIndexOf('/');
        String baseName = lastSlash >= 0 ? normalized.substring(lastSlash + 1) : normalized;
        return baseName.isBlank() ? "document.pdf" : baseName;
    }

    private static boolean hasPdfSignature(byte[] bytes) {
        int checkLen = Math.min(bytes.length, 1024);
        String header = new String(bytes, 0, checkLen, StandardCharsets.ISO_8859_1);
        return header.contains("%PDF-");
    }

    private static int indexOf(byte[] haystack, byte[] needle, int fromIndex) {
        if (needle.length == 0 || haystack.length < needle.length) {
            return -1;
        }
        int max = haystack.length - needle.length;
        for (int i = fromIndex; i <= max; i++) {
            boolean matched = true;
            for (int j = 0; j < needle.length; j++) {
                if (haystack[i + j] != needle[j]) {
                    matched = false;
                    break;
                }
            }
            if (matched) {
                return i;
            }
        }
        return -1;
    }

    private record UploadedFile(String fileName, byte[] bytes) {}

    private static class PayloadTooLargeException extends Exception {
        PayloadTooLargeException(String message) {
            super(message);
        }
    }
}
