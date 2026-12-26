package dev.tren.embedding;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Component
@Profile("embedding-worker")
public class HttpEmbeddingClient implements EmbeddingClient {
    private final URI embedUri;
    private final HttpClient httpClient;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public HttpEmbeddingClient(@Value("${embedding.service.url}") String serviceUrl) {
        this.embedUri = URI.create(serviceUrl + "/embed");
        this.httpClient = HttpClient.newHttpClient();
    }

    @Override
    public EmbeddingResponse embed(EmbeddingRequest request) {
        try {
            String body = objectMapper.writeValueAsString(Map.of("texts", request.texts()));
            HttpRequest httpRequest = HttpRequest.newBuilder(embedUri)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();

            HttpResponse<String> httpResponse = httpClient.send(
                httpRequest,
                HttpResponse.BodyHandlers.ofString()
            );

            if (httpResponse.statusCode() < 200 || httpResponse.statusCode() >= 300) {
                throw new IllegalStateException(
                    "Embedding service returned " + httpResponse.statusCode()
                );
            }

            JsonNode response = objectMapper.readTree(httpResponse.body());
            int dimensions = response.get("dimensions").asInt();
            List<List<Double>> vectors = new ArrayList<>();

            for (JsonNode vectorNode : response.get("vectors")) {
                List<Double> vector = new ArrayList<>();
                for (JsonNode value : vectorNode) {
                    vector.add(value.asDouble());
                }
                vectors.add(vector);
            }

            return new EmbeddingResponse(
                response.get("model").asText(),
                response.get("model_version").asText(),
                dimensions,
                vectors
            );
        } catch (Exception exception) {
            throw new IllegalStateException("Failed to call embedding service", exception);
        }
    }
}
