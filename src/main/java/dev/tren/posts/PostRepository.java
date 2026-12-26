package dev.tren.posts;

import java.sql.PreparedStatement;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class PostRepository {
    private final JdbcTemplate jdbcTemplate;
    private final String embeddingModelName;
    private final String embeddingModelVersion;

    public PostRepository(
        JdbcTemplate jdbcTemplate,
        @Value("${embedding.model-name}") String embeddingModelName,
        @Value("${embedding.model-version}") String embeddingModelVersion
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.embeddingModelName = embeddingModelName;
        this.embeddingModelVersion = embeddingModelVersion;
    }

    @Transactional
    public void insertBatch(Post[] posts) {
        String insertPostSql = """
            INSERT INTO posts (did, rkey, time_us, lang, text)
            VALUES (?, ?, ?, ?, ?)
            ON CONFLICT (did, rkey) DO NOTHING
            """;

        jdbcTemplate.batchUpdate(insertPostSql, Arrays.asList(posts), posts.length, (PreparedStatement statement, Post post) -> {
            Instant instant = Instant.ofEpochSecond(
                post.timeUs() / 1_000_000,
                (post.timeUs() % 1_000_000) * 1_000
            );
            statement.setString(1, post.did());
            statement.setString(2, post.rkey());
            statement.setObject(3, OffsetDateTime.ofInstant(instant, ZoneOffset.UTC));
            statement.setString(4, post.languages().isEmpty() ? null : post.languages().get(0));
            statement.setString(5, post.text());
        });

        String insertWorkSql = """
            INSERT INTO embedding_work (did, rkey, model_name, model_version)
            VALUES (?, ?, ?, ?)
            ON CONFLICT (did, rkey, model_name, model_version) DO NOTHING
            """;

        jdbcTemplate.batchUpdate(insertWorkSql, Arrays.asList(posts), posts.length, (PreparedStatement statement, Post post) -> {
            statement.setString(1, post.did());
            statement.setString(2, post.rkey());
            statement.setString(3, embeddingModelName);
            statement.setString(4, embeddingModelVersion);
        });
    }

    public Long getIngestCursor() {
        return jdbcTemplate.query(
            "SELECT cursor FROM ingest_cursor",
            resultSet -> {
                if (!resultSet.next()) {
                    throw new IllegalStateException("ingest_cursor does not have an initialized row");
                }
                long cursor = resultSet.getLong("cursor");
                return resultSet.wasNull() ? null : cursor;
            }
        );
    }
}
