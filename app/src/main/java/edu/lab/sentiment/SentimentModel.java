package edu.lab.sentiment;

import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

@Component
class SentimentModel {
    private static final Pattern TOKEN = Pattern.compile("[a-z]+(?:'[a-z]+)?");
    private static final double NEUTRAL_MARGIN = 0.30;
    private final Map<String, Double> weights;
    private final double bias;

    SentimentModel() throws IOException {
        Map<String, Double> entries = new HashMap<>();
        try (var source = new ClassPathResource("model.tsv").getInputStream();
             var reader = new BufferedReader(new InputStreamReader(source, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                var fields = line.split("\t", 2);
                entries.put(fields[0], Double.parseDouble(fields[1]));
            }
        }
        bias = entries.remove("__bias__");
        weights = Map.copyOf(entries);
    }

    String classify(String text) {
        var tokens = TOKEN.matcher(text.toLowerCase(Locale.ROOT).replace('’', '\''));
        Set<String> features = new HashSet<>();
        String previous = null;
        while (tokens.find()) {
            String current = tokens.group();
            features.add(current);
            if (previous != null) {
                features.add(previous + " " + current);
            }
            previous = current;
        }

        double score = bias;
        for (String feature : features) {
            score += weights.getOrDefault(feature, 0.0);
        }
        if (Math.abs(score) < NEUTRAL_MARGIN) {
            return "neutral";
        }
        return score > 0 ? "positive" : "negative";
    }
}
