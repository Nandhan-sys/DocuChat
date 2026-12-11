
package src.java.com.docuchat;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

public class GeminiService {

    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .build();

    public String generateAnswer(String question, String context)
            throws Exception {

        String apiKey = System.getenv("GEMINI_API_KEY");

        if (apiKey == null || apiKey.isEmpty()) {
            throw new RuntimeException("Gemini API key not found!");
        }

        String prompt = """
                Answer the question using the PDF content below.
                If the answer is not present, say you could not
                find it in the document.

                PDF CONTENT:
                %s

                USER QUESTION:
                %s
                """.formatted(context, question);

        JsonObject part = new JsonObject();
        part.addProperty("text", prompt);

        JsonArray parts = new JsonArray();
        parts.add(part);

        JsonObject content = new JsonObject();
        content.add("parts", parts);

        JsonArray contents = new JsonArray();
        contents.add(content);

        JsonObject body = new JsonObject();
        body.add("contents", contents);

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(
                        "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.8-flash:generateContent"))
                .timeout(Duration.ofSeconds(60))
                .header("Content-Type", "application/json")
                .header("x-goog-api-key", apiKey)
                .POST(HttpRequest.BodyPublishers.ofString(
                        body.toString()))
                .build();

        for (int attempt = 1; attempt <= 3; attempt++) {

            System.out.println("Gemini attempt: " + attempt);

            HttpResponse<String> response = client.send(
                    request,
                    HttpResponse.BodyHandlers.ofString()
            );

            if (response.statusCode() == 200) {

                JsonObject result = JsonParser.parseString(
                        response.body()).getAsJsonObject();

                JsonArray candidates = result.getAsJsonArray("candidates");

                if (candidates == null || candidates.isEmpty()) {
                    throw new RuntimeException("Gemini returned no answer.");
                }

                return candidates.get(0).getAsJsonObject()
                        .getAsJsonObject("content")
                        .getAsJsonArray("parts")
                        .get(0).getAsJsonObject()
                        .get("text").getAsString();
            }

            int status = response.statusCode();

            if (status != 503 && status != 429 &&
                    status != 500 && status != 502 && status != 504) {

                throw new RuntimeException(
                        "Gemini API error: " + response.body());
            }

            if (attempt < 3) {

                long waitTime = (long) Math.pow(2, attempt);

                System.out.println(
                        "Gemini busy. Retrying in " + waitTime + " seconds...");

                Thread.sleep(waitTime * 1000);
            } else {
                throw new RuntimeException(
                        "Gemini is unavailable after 3 attempts: "
                                + response.body());
            }
        }

        throw new RuntimeException("Unable to generate answer.");
    }
}
