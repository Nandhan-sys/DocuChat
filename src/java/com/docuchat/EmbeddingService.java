
package src.java.com.docuchat;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;

public class EmbeddingService {

    public List<Double> getEmbedding(String text) throws Exception {

        String apiKey = System.getenv("GEMINI_API_KEY");

        if (apiKey == null || apiKey.isEmpty()) {
            throw new RuntimeException("Gemini API key not found!");
        }

        // Prepare JSON request
        JsonObject part = new JsonObject();
        part.addProperty("text", text);

        JsonArray parts = new JsonArray();
        parts.add(part);

        JsonObject content = new JsonObject();
        content.add("parts", parts);

        JsonObject body = new JsonObject();
        body.addProperty("model", "models/gemini-embedding-001");
        body.add("content", content);

        // Send request to Gemini
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(
                        "https://generativelanguage.googleapis.com/v1beta/models/gemini-embedding-001:embedContent"))
                .header("Content-Type", "application/json")
                .header("x-goog-api-key", apiKey)
                .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                .build();

        HttpClient client = HttpClient.newHttpClient();

        HttpResponse<String> response = client.send(
                request,
                HttpResponse.BodyHandlers.ofString()
        );

        if (response.statusCode() != 200) {
            throw new RuntimeException("Gemini API error: " + response.body());
        }

        // Extract numerical values from JSON
        JsonObject result = JsonParser.parseString(
                response.body()).getAsJsonObject();

        JsonArray values = result.getAsJsonObject("embedding")
                .getAsJsonArray("values");

        List<Double> vector = new ArrayList<>();

        for (int i = 0; i < values.size(); i++) {
            vector.add(values.get(i).getAsDouble());
        }

        return vector;
    }
}
