CREATE EXTENSION IF NOT EXISTS vector;

CREATE TABLE IF NOT EXISTS post_embeddings (
    did text NOT NULL,
    rkey text NOT NULL,
    model_name text NOT NULL,
    model_version text NOT NULL,
    embedding vector(384) NOT NULL,
    embedded_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    updated_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (did, rkey, model_name, model_version),
    FOREIGN KEY (did, rkey)
        REFERENCES posts(did, rkey)
        ON DELETE CASCADE
);
