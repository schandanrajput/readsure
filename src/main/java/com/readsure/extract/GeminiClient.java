package com.readsure.extract;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Thin client for the Gemini REST API. It is the only class that talks to the model provider,
 * so another provider can replace it without touching the rest of the app.
 * The API key is sent in a header (never in the URL) and comes only from configuration.
 */
@Component
public class GeminiClient {

    private final RestClient http;
    private final ObjectMapper mapper;
    private final String apiKey;
    private final String model;
    private final String embedModel;

    public GeminiClient(ObjectMapper mapper,
                        @Value("${readsure.gemini.api-key:}") String apiKey,
                        @Value("${readsure.gemini.model}") String model,
                        @Value("${readsure.gemini.embed-model}") String embedModel) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5_000);
        factory.setReadTimeout(40_000);
        this.http = RestClient.builder()
                .baseUrl("https://generativelanguage.googleapis.com")
                .requestFactory(factory)
                .build();
        this.mapper = mapper;
        this.apiKey = apiKey;
        this.model = model;
        this.embedModel = embedModel;
    }

    public boolean available() {
        return apiKey != null && !apiKey.isBlank();
    }

    /** Generates text (or JSON when {@code json} is true). {@code media} may be null. */
    public String generate(String prompt, byte[] media, String mimeType, boolean json) {
        List<Object> parts = new ArrayList<>();
        parts.add(Map.of("text", prompt));
        if (media != null && media.length > 0) {
            parts.add(Map.of("inline_data", Map.of(
                    "mime_type", mimeType,
                    "data", Base64.getEncoder().encodeToString(media))));
        }
        Map<String, Object> generationConfig = new LinkedHashMap<>();
        generationConfig.put("temperature", 0);
        if (json) {
            generationConfig.put("responseMimeType", "application/json");
        }
        Map<String, Object> body = Map.of(
                "contents", List.of(Map.of("parts", parts)),
                "generationConfig", generationConfig);

        String response = http.post()
                .uri("/v1beta/models/{m}:generateContent", model)
                .header("x-goog-api-key", apiKey)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(String.class);
        try {
            JsonNode root = mapper.readTree(response);
            return root.path("candidates").path(0).path("content").path("parts").path(0).path("text").asText("");
        } catch (Exception e) {
            throw new IllegalStateException("Could not read Gemini response", e);
        }
    }

    /** Returns the embedding vector of the text. */
    public float[] embed(String text) {
        Map<String, Object> body = Map.of("content", Map.of("parts", List.of(Map.of("text", text))));
        String response = http.post()
                .uri("/v1beta/models/{m}:embedContent", embedModel)
                .header("x-goog-api-key", apiKey)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(String.class);
        try {
            JsonNode values = mapper.readTree(response).path("embedding").path("values");
            float[] out = new float[values.size()];
            for (int i = 0; i < out.length; i++) {
                out[i] = (float) values.get(i).asDouble();
            }
            return out;
        } catch (Exception e) {
            throw new IllegalStateException("Could not read Gemini embedding", e);
        }
    }
}
