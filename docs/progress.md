# Progress

## Current state (2026-11-26)

Posts flow end to end from Jetstream into Postgres: 1,700 rows were in `posts` after the first successful run.

**What runs:**
- `src/main/java/dev/tren/populate.java` is a standalone `main`, outside Spring. It opens a WebSocket to `jetstream2.us-east` with `wantedCollections=app.bsky.feed.post`.
- `JetStreamListener` joins message fragments until `last == true`, parses them with Jackson, keeps only `commit` + `create` events, and calls `request(1)` after every message.
- Every 100 events, `readJsonBatch` turns them into `Post` objects and `fillDbPost` batch-inserts them with JDBC (`addBatch` / `executeBatch`).
- `onOpen`, `onClose` and `onError` log to the console, so a dead connection is visible instead of silent.
- Postgres 18 runs in the Docker container `pg` (`localhost:5432`, user `postgres`, db `postgres`).

**`posts` schema:**

| Column | Type | Notes |
|---|---|---|
| `did` | `text` not null | primary key (`did`, `rkey`) |
| `rkey` | `text` not null | |
| `text` | `text` not null | `""` for image-only posts |
| `lang` | `varchar(10)` | first language tag; `NULL` if absent |
| `time_us` | `timestamptz` not null | converted from Jetstream microseconds |

## Completed

- [x] Measured the Jetstream event rate: about 53 events/s total, 48 creates/s (one sample, see `measurements.md`)
- [x] Created the `posts` table in Postgres (Docker)
- [x] WebSocket listener with backpressure (`request(1)`) and fragment reassembly
- [x] Filtering to post creates
- [x] Batch insert of 100 posts per round trip
- [x] Microsecond `time_us` to `timestamptz` conversion
- [x] Visible errors: `onError`/`onClose` logging, `SQLException` printed
- [x] First end-to-end run: rows confirmed with `SELECT count(*) FROM posts`

## Known gaps (Milestone 1 not done)

- **No deduplication.** `posts` has a primary key, but the insert has no conflict handling. A duplicate event (Jetstream is at-least-once) makes the batch insert fail.
- **No cursor saved.** A restart begins from "now", and events during the downtime are lost. The 2026-11-23 decision assumes the cursor is saved after each batch commits; that is not implemented yet.
- **No reconnect.** If the WebSocket closes, the process keeps running but ingests nothing.
- **Failed batches are dropped.** A `SQLException` is printed and the batch is lost. There is no retry or stop policy yet.
- **One new DB connection per batch** through `DriverManager`, with hardcoded credentials. No pool and no Spring `DataSource`.
- **Size-only flush.** There is no 1-second flush yet (see the 2026-11-23 decision).
- **Deletes and updates ignored.** See the 2026-11-26 decision and open problem #7.
- **Not built yet:** recorder/replayer, live posts/sec counter, `ingest_cursor` table.

## Environment notes

- A native Windows PostgreSQL 18 service (`postgresql-x64-18`) was also listening on port 5432, and JDBC connections reached it instead of Docker ("password authentication failed"). It was stopped and set to Manual startup. If it is ever set back to Automatic, the conflict returns.
