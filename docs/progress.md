# Progress

## 2026-11-26

Posts flow end to end from Jetstream into Postgres: 1,700 rows were in `posts` after the first successful run.

**What ran:**
- `src/main/java/dev/tren/populate.java` was a standalone `main`, outside Spring. It opened a WebSocket to `jetstream2.us-east` with `wantedCollections=app.bsky.feed.post`.
- `JetStreamListener` joined message fragments until `last == true`, parsed them with Jackson, kept only `commit` + `create` events, and called `request(1)` after every message.
- Every 100 events, `readJsonBatch` turned them into `Post` objects and `fillDbPost` batch-inserted them with JDBC (`addBatch` / `executeBatch`).
- `onOpen`, `onClose` and `onError` logged to the console, so a dead connection was visible instead of silent.
- Postgres 18 ran in the Docker container `pg` (`localhost:5432`, user `postgres`, db `postgres`).

**`posts` schema at that point:**

| Column | Type | Notes |
|---|---|---|
| `did` | `text` not null | primary key (`did`, `rkey`) |
| `rkey` | `text` not null | |
| `text` | `text` not null | `""` for image-only posts |
| `lang` | `varchar(10)` | first language tag; `NULL` if absent |
| `time_us` | `timestamptz` not null | converted from Jetstream microseconds |

**Completed by 2026-11-26:**
- [x] Measured the Jetstream event rate: about 53 events/s total, 48 creates/s (one sample, see `measurements.md`)
- [x] Created the `posts` table in Postgres (Docker)
- [x] WebSocket listener with backpressure (`request(1)`) and fragment reassembly
- [x] Filtering to post creates
- [x] Batch insert of 100 posts per round trip
- [x] Microsecond `time_us` to `timestamptz` conversion
- [x] Visible errors: `onError`/`onClose` logging, `SQLException` printed
- [x] First end-to-end run: rows confirmed with `SELECT count(*) FROM posts`

**Known gaps on 2026-11-26:**
- **No deduplication.** `posts` had a primary key, but the insert had no conflict handling. A duplicate event (Jetstream is at-least-once) made the batch insert fail.
- **No cursor saved.** A restart began from "now", and events during downtime were lost.
- **No reconnect.** If the WebSocket closed, the process kept running but ingested nothing.
- **Failed batches were dropped.** A `SQLException` was printed and the batch was lost. There was no retry or stop policy.
- **One new DB connection per batch** through `DriverManager`, with hardcoded credentials. No pool and no Spring `DataSource`.
- **Size-only flush.** There was no 1-second flush.
- **Deletes and updates ignored.**
- **Not built yet:** recorder/replayer, live posts/sec counter, `ingest_cursor` table.

**Environment note:** A native Windows PostgreSQL 18 service (`postgresql-x64-18`) was also listening on port 5432, and JDBC connections reached it instead of Docker ("password authentication failed"). It was stopped and set to Manual startup.

## 2026-12-05

**Work completed today:**
- Added an architecture diagram in [architecture.md](architecture.md), linked from [README.md](../README.md), and a workspace architecture canvas under `.github/extensions/tren-architecture/`.
- Clarified the embedding stage's input and deferred embedding/clustering until the ingestion path is more dependable.
- Added `ON CONFLICT (did, rkey) DO NOTHING` to the post insert so repeated Jetstream deliveries do not fail the batch.
- Added startup cursor reading from `ingest_cursor.cursor` and a 36-hour age check. A cursor within the configured window is appended to the WebSocket URL; a stale cursor starts at the live tail and logs the recovery gap.
- Confirmed `compileJava` succeeds after the cursor startup changes.

**Current status and remaining work:**
- Cursor loading is implemented, but the cursor is **not yet advanced after a successful batch**. The batch cursor must be saved atomically with the post inserts.
- The code expects one pre-initialized row in `ingest_cursor`; table and row setup have not been verified.
- Reconnect handling, a 1-second batch flush, recorder/replayer, and live posts/sec counter remain unfinished.
- Deletes and updates are still ignored. Embedding and clustering are deferred.
- Next ingestion step: save the batch's Jetstream cursor in the same transaction as its posts, then test restart/resume behavior.

See [decisions.md](decisions.md) for the cursor checkpoint policy and earlier design decisions.
