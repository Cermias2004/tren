package dev.tren;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletionStage;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

public class populate {
    Long savedCursor = null;

    Post[] pa = new Post[100];

    populate() throws SQLException{
        HttpClient client = HttpClient.newHttpClient();

        String streamUrl = "wss://jetstream2.us-east.bsky.network/subscribe"
        + "?wantedCollections=app.bsky.feed.post";

        savedCursor = getCursor();

        if (savedCursor != null) {
            Instant cursorTime = Instant.ofEpochSecond(
                savedCursor / 1_000_000L,
                (savedCursor % 1_000_000L) * 1_000L
            );
            Duration cursorAge = Duration.between(cursorTime, Instant.now());

            if (cursorAge.compareTo(Duration.ofHours(36)) > 0) {
                System.err.println("Saved Jetstream cursor is older than 36 hours; starting at the live tail. Events in the gap cannot be recovered from this cursor.");
            } else {
                streamUrl += "&cursor=" + savedCursor;
            }
        }

        WebSocket ws = client.newWebSocketBuilder().buildAsync(URI.create(streamUrl), new JetStreamListener()).join();


        try{Thread.currentThread().join();}
        catch(InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    public static void main(String[] args) throws SQLException{
        new populate();
    }

    private void readJsonBatch(List<JsonNode> js) {
        int i = 0;
        for(JsonNode j : js) {
            String did = j.get("did").asString();
            long time_us = j.get("time_us").asLong();
            JsonNode data = j.get("commit");
            String rkey = data.get("rkey").asString();
            String text = data.get("record").get("text").asString();
            List<String> lang = new ArrayList<>();

            for(JsonNode l : data.get("record").path("lang")) {
                lang.add(l.asString());
            }

            pa[i] = new Post(did, rkey, time_us, lang, text);
            i++;
        }

        try{fillDbPost(pa);}
        catch(SQLException e) {e.printStackTrace();}
    }

    private Long getCursor() throws SQLException {
        String sql = "SELECT cursor FROM ingest_cursor";

        try(
            Connection conn = DriverManager.getConnection("jdbc:postgresql://localhost:5432/postgres", "postgres", "dev");
            PreparedStatement ps = conn.prepareStatement(sql);
            ResultSet rs = ps.executeQuery();) {
                if(!rs.next()) {
                    throw new SQLException("ingest_cursor does not have initialized row");
                }
                long value = rs.getLong("cursor");
                return rs.wasNull() ? null : value;
            }
    }

    private void fillDbPost(Post[] pac) throws SQLException{
        String sql = "INSERT INTO posts (did, rkey, time_us, lang, text) VALUES(?, ?, ?, ?, ?) ON CONFLICT (did, rkey) DO NOTHING";
        try(Connection conn = DriverManager.getConnection("jdbc:postgresql://localhost:5432/postgres", "postgres", "dev");

        PreparedStatement ps = conn.prepareStatement(sql)) {
            for(Post p: pac) {
                if(p == null) continue;
                ps.setString(1, p.did);
                ps.setString(2, p.rkey);
                Instant instant = Instant.ofEpochSecond(p.time_us / 1_000_000, (p.time_us % 1_000_000) * 1_000);
                ps.setObject(3, OffsetDateTime.ofInstant(instant, ZoneOffset.UTC));
                ps.setString(4, p.lang.isEmpty() ? null : p.lang.get(0));
                ps.setString(5, p.text);
                ps.addBatch();
            }

            ps.executeBatch();
        }
    }

    public class JetStreamListener implements WebSocket.Listener {
        List<JsonNode> js = new ArrayList<>();
        ObjectMapper om = new ObjectMapper();
        StringBuilder buf = new StringBuilder();

        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            buf.append(data);

            if(!last) {
                webSocket.request(1);
                return null;
            }
            JsonNode j = om.readTree(buf.toString());
            buf.setLength(0);

            if(j.get("kind").asString().equals("commit") && j.get("commit").get("operation").asString().equals("create")) js.add(j);

            if(js.size() == 100) {readJsonBatch(js); js.clear(); }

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
            System.out.println("closed" + statusCode + " " + reason);
            return null;
        }
    }
}
