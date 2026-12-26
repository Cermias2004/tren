package dev.tren.embedding;

import java.sql.PreparedStatement;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class EmbeddingWorkRepository {
    private final JdbcTemplate jdbcTemplate;
    private final String modelName;
    private final String modelVersion;

    public EmbeddingWorkRepository(
        JdbcTemplate jdbcTemplate,
        @Value("${embedding.model-name}") String modelName,
        @Value("${embedding.model-version}") String modelVersion
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.modelName = modelName;
        this.modelVersion = modelVersion;
    }

    public List<EmbeddingWorkItem> pending(int batchSize) {
        return jdbcTemplate.query(
            """
            SELECT w.id, w.did, w.rkey, p.text
            FROM embedding_work w
            JOIN posts p ON p.did = w.did AND p.rkey = w.rkey
            WHERE w.status = 'pending'
              AND w.model_name = ?
              AND w.model_version = ?
            ORDER BY w.id
            LIMIT ?
            """,
            (resultSet, rowNumber) -> new EmbeddingWorkItem(
                resultSet.getLong("id"),
                resultSet.getString("did"),
                resultSet.getString("rkey"),
                resultSet.getString("text")
            ),
            modelName,
            modelVersion,
            batchSize
        );
    }

    @Transactional
    public void complete(List<EmbeddingWorkItem> items, List<List<Double>> vectors) {
        if (items.size() != vectors.size()) {
            throw new IllegalArgumentException("Work item and vector counts differ");
        }

        String embeddingSql = """
            INSERT INTO post_embeddings (
                did, rkey, model_name, model_version, embedding
            )
            VALUES (?, ?, ?, ?, ?::vector)
            ON CONFLICT (did, rkey, model_name, model_version)
            DO UPDATE SET
                embedding = EXCLUDED.embedding,
                updated_at = clock_timestamp()
            """;

        jdbcTemplate.batchUpdate(
            embeddingSql,
            items,
            items.size(),
            (PreparedStatement statement, EmbeddingWorkItem item) -> {
                int index = items.indexOf(item);
                statement.setString(1, item.did());
                statement.setString(2, item.rkey());
                statement.setString(3, modelName);
                statement.setString(4, modelVersion);
                statement.setString(5, vectorLiteral(vectors.get(index)));
            }
        );

        String doneSql = """
            UPDATE embedding_work
            SET status = 'done',
                finished_at = clock_timestamp(),
                last_error = NULL
            WHERE id = ?
              AND model_name = ?
              AND model_version = ?
            """;

        jdbcTemplate.batchUpdate(
            doneSql,
            items,
            items.size(),
            (PreparedStatement statement, EmbeddingWorkItem item) -> {
                statement.setLong(1, item.id());
                statement.setString(2, modelName);
                statement.setString(3, modelVersion);
            }
        );
    }

    private String vectorLiteral(List<Double> vector) {
        StringBuilder literal = new StringBuilder("[");
        for (int i = 0; i < vector.size(); i++) {
            if (i > 0) {
                literal.append(',');
            }
            literal.append(vector.get(i));
        }
        return literal.append(']').toString();
    }
}
