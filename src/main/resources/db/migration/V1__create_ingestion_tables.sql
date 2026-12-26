CREATE TABLE IF NOT EXISTS posts (
    did text NOT NULL,
    rkey text NOT NULL,
    text text NOT NULL,
    lang varchar(10),
    time_us timestamptz NOT NULL,
    PRIMARY KEY (did, rkey)
);

CREATE TABLE IF NOT EXISTS ingest_cursor (
    cursor bigint
);

INSERT INTO ingest_cursor (cursor)
SELECT NULL
WHERE NOT EXISTS (SELECT 1 FROM ingest_cursor);
