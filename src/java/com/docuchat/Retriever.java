
package src.java.com.docuchat;

import java.util.List;

public class Retriever {

    public String retrieve(List<Double> queryVector,
                           VectorStore store) {

        List<String> chunks = store.getChunks();

        List<List<Double>> embeddings = store.getEmbeddings();

        double bestScore = -1;

        String bestChunk = "";

        for (int i = 0; i < embeddings.size(); i++) {

            double score = cosineSimilarity(
                    queryVector,
                    embeddings.get(i)
            );

            if (score > bestScore) {
                bestScore = score;
                bestChunk = chunks.get(i);
            }
        }

        return bestChunk;
    }

    private double cosineSimilarity(
            List<Double> a,
            List<Double> b) {

        double dotProduct = 0;
        double magnitudeA = 0;
        double magnitudeB = 0;

        for (int i = 0; i < a.size(); i++) {

            dotProduct += a.get(i) * b.get(i);

            magnitudeA += a.get(i) * a.get(i);

            magnitudeB += b.get(i) * b.get(i);
        }

        return dotProduct /
                (Math.sqrt(magnitudeA) * Math.sqrt(magnitudeB));
    }
}
