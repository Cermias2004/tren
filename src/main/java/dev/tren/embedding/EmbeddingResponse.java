package dev.tren.embedding;

import java.util.List;

public record EmbeddingResponse(
    String model,
    String modelVersion,
    int dimensions,
    List<List<Double>> vectors
) {
}
