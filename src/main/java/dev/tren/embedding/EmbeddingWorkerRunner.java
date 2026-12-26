package dev.tren.embedding;

import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("embedding-worker")
public class EmbeddingWorkerRunner implements ApplicationRunner {
    private final EmbeddingWorkRepository workRepository;
    private final EmbeddingClient embeddingClient;
    private final int batchSize;
    private final long pollIntervalMs;

    public EmbeddingWorkerRunner(
        EmbeddingWorkRepository workRepository,
        EmbeddingClient embeddingClient,
        @Value("${embedding.worker.batch-size}") int batchSize,
        @Value("${embedding.worker.poll-interval-ms}") long pollIntervalMs
    ) {
        this.workRepository = workRepository;
        this.embeddingClient = embeddingClient;
        this.batchSize = batchSize;
        this.pollIntervalMs = pollIntervalMs;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        while (true) {
            List<EmbeddingWorkItem> items = workRepository.pending(batchSize);

            if (items.isEmpty()) {
                Thread.sleep(pollIntervalMs);
                continue;
            }

            try {
                List<String> texts = items.stream().map(EmbeddingWorkItem::text).toList();
                EmbeddingResponse response = embeddingClient.embed(new EmbeddingRequest(texts));

                if (response.vectors().size() != items.size()) {
                    throw new IllegalStateException(
                        "Embedding service returned " + response.vectors().size()
                            + " vectors for " + items.size() + " work items"
                    );
                }

                workRepository.complete(items, response.vectors());
            } catch (Exception exception) {
                System.err.println("Embedding batch failed: " + exception.getMessage());
                Thread.sleep(pollIntervalMs);
            }
        }
    }
}
