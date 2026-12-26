CREATE TABLE IF NOT EXISTS embedding_work (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    did text NOT NULL,
    rkey text NOT NULL,
    model_name text NOT NULL,
    model_version text NOT NULL,
    status text NOT NULL DEFAULT 'pending'
        CHECK (status IN ('pending', 'processing', 'done', 'failed')),
    attempts integer NOT NULL DEFAULT 0,
    enqueued_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    started_at timestamptz,
    finished_at timestamptz,
    last_error text,
    FOREIGN KEY (did, rkey)
        REFERENCES posts(did, rkey)
        ON DELETE CASCADE,
    UNIQUE (did, rkey, model_name, model_version)
);

CREATE INDEX IF NOT EXISTS embedding_work_pending_fifo_idx
    ON embedding_work (model_name, model_version, id)
    WHERE status = 'pending';
