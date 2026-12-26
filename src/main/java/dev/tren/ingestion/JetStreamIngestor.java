package dev.tren.ingestion;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletionStage;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import dev.tren.posts.Post;
import dev.tren.posts.PostRepository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Component
@Profile("ingestion")
public class JetStreamIngestor implements ApplicationRunner {
    private static final String STREAM_URL =
        "wss://jetstream2.us-east.bsky.network/subscribe"
        + "?wantedCollections=app.bsky.feed.post";

    private final PostRepository postRepository;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public JetStreamIngestor(PostRepository postRepository) {
        this.postRepository = postRepository;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        String streamUrl = STREAM_URL;
        Long savedCursor = postRepository.getIngestCursor();

        if (savedCursor != null) {
            Instant cursorTime = Instant.ofEpochSecond(
                savedCursor / 1_000_000L,
                (savedCursor % 1_000_000L) * 1_000L
            );
            Duration cursorAge = Duration.between(cursorTime, Instant.now());

            if (cursorAge.compareTo(Duration.ofHours(36)) > 0) {
                System.err.println(
                    "Saved Jetstream cursor is older than 36 hours; starting at the live tail. "
                    + "Events in the gap cannot be recovered from this cursor."
                );
            } else {
                streamUrl += "&cursor=" + savedCursor;
            }
        }

        HttpClient.newHttpClient()
            .newWebSocketBuilder()
            .buildAsync(URI.create(streamUrl), new JetStreamListener())
            .join();
    }

    private void readJsonBatch(List<JsonNode> events) {
        Post[] posts = new Post[100];
        int index = 0;

        for (JsonNode event : events) {
            String did = event.get("did").asString();
            long timeUs = event.get("time_us").asLong();
            JsonNode commit = event.get("commit");
            String rkey = commit.get("rkey").asString();
            String text = commit.get("record").get("text").asString();
            List<String> languages = new ArrayList<>();

            for (JsonNode language : commit.get("record").path("lang")) {
                languages.add(language.asString());
            }

            posts[index++] = new Post(did, rkey, timeUs, languages, text);
        }

        postRepository.insertBatch(posts);
    }

    private final class JetStreamListener implements WebSocket.Listener {
        private final List<JsonNode> batch = new ArrayList<>();
        private final StringBuilder buffer = new StringBuilder();

        @Override
        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            buffer.append(data);

            if (!last) {
                webSocket.request(1);
                return null;
            }

            JsonNode event = objectMapper.readTree(buffer.toString());
            buffer.setLength(0);

            if (
                event.get("kind").asString().equals("commit")
                && event.get("commit").get("operation").asString().equals("create")
            ) {
                batch.add(event);
            }

            if (batch.size() == 100) {
                readJsonBatch(batch);
                batch.clear();
            }

            webSocket.request(1);
            return null;
        }

        @Override
        public void onOpen(WebSocket webSocket) {
            System.out.println("connected");
            webSocket.request(1);
        }

        @Override
        public void onError(WebSocket webSocket, Throwable error) {
            error.printStackTrace();
        }

        @Override
        public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
            System.out.println("closed " + statusCode + " " + reason);
            return null;
        }
    }
}
