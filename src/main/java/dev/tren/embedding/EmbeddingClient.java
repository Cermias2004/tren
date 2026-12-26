package dev.tren.embedding;

/**
 * Boundary for the separate embedding service. The initial proof does not call
 * this client; it documents the application-owned embedding integration point.
 */
public interface EmbeddingClient {
    EmbeddingResponse embed(EmbeddingRequest request);
}
