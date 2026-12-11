package src.java.com.docuchat;

import java.util.ArrayList;
import java.util.List;

public class TextChunker {

     List<String> splitText(String text, int size) {

        List<String> chunks = new ArrayList<>();

        for (int i = 0; i < text.length(); i += size) {

            int end = Math.min(i + size, text.length());

            String chunk = text.substring(i, end);

            chunks.add(chunk);
        }

        return chunks;
    }
}