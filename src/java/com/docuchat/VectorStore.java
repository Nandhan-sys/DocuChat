
package src.java.com.docuchat;

import java.util.ArrayList;
import java.util.List;

public class VectorStore {

    private List<String> chunks = new ArrayList<>();

    private List<List<Double>> embeddings = new ArrayList<>();

    public void addData(String text, List<Double> vector) {

        chunks.add(text);

        embeddings.add(vector);
    }

    public List<String> getChunks() {
        return chunks;
    }

    public List<List<Double>> getEmbeddings() {
        return embeddings;
    }
}
