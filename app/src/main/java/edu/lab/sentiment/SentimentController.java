package edu.lab.sentiment;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

@RestController
class SentimentController {
    private final SentimentModel model;
    private final Map<String, Counter> predictions;
    private final String instance = System.getenv().getOrDefault("HOSTNAME", "local");

    SentimentController(SentimentModel model, MeterRegistry metrics) {
        this.model = model;
        predictions = Map.of(
                "positive", metrics.counter("sentiment.predictions", "label", "positive"),
                "negative", metrics.counter("sentiment.predictions", "label", "negative"),
                "neutral", metrics.counter("sentiment.predictions", "label", "neutral"));
    }

    @GetMapping("/api/sentiment")
    ResponseEntity<Prediction> analyze(@RequestParam String text) {
        if (text.isBlank() || text.length() > 2000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Send 1 to 2000 characters");
        }
        String label = model.classify(text);
        predictions.get(label).increment();
        return ResponseEntity.ok().header("X-Served-By", instance).body(new Prediction(label));
    }

    record Prediction(String sentiment) {}
}
