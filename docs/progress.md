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

## 2026-12-21 to 2026-12-26

The project moved from a standalone ingestion proof toward a more structured Spring application and a separate embedding component.

**Architecture and Java restructuring**
- Replaced the standalone `dev.tren.populate`/`Post` proof layout with packages for `posts`, `ingestion`, and `embedding`.
- `TrenApplication` remains the Spring Boot entry point.
- `JetStreamIngestor` is under `dev.tren.ingestion` and was changed to a Spring-managed runner.
- PostgreSQL access moved to Spring `JdbcTemplate`/repository components instead of `populate`'s per-batch `DriverManager` connections.
- `PostRepository` now uses the Spring datasource properties in `application.properties`.
- `compileJava` was confirmed successful after the initial package/repository restructuring. Later embedding-worker changes have not been confirmed by a completed build/compile check in this chat.

**FastAPI embedding service**
- Added an initial `embedding-service/` FastAPI/`Sentence Transformers` scaffold.
- The draft exposes `/health`, `/ready`, and `/embed`, loads `sentence-transformers/all-MiniLM-L6-v2` for 384-dimensional embeddings, normalizes vectors, and returns JSON.
- The Docker Compose file gained an `embedding` service and a Hugging Face cache volume.
- Python syntax and `docker compose config --quiet` were validated during scaffolding.
- A Docker build was started but not confirmed successful.
- The service has not been runtime-tested from an embedding worker in this chat, and Docker Hub publication has not been done.

**Database and migration work**
- The running PostgreSQL container was replaced with `pgvector/pgvector:pg18` and pgvector `1.0.0` was verified in that container.
- Flyway migrations were added under `src/main/resources/db/migration`:
  - `V1__create_ingestion_tables.sql`
  - `V2__create_embedding_work.sql`
  - `V3__create_post_embeddings.sql`
- Flyway dependency/startup usage is present, but successful migration application and an existing database's migration history were not runtime-verified in this chat.
- `embedding_work` stores work for a post/model/version and includes `pending`, `processing`, `done`, and `failed` states. The current baseline is intended to leave work `pending` until completion and then mark it `done`.
- `post_embeddings` is keyed by post/model/version and stores a 384-dimensional pgvector vector.

**Transactional post/work enqueue**
- `PostRepository.insertBatch` was changed to `@Transactional`.
- The intended transaction inserts posts and matching `embedding_work` rows together.
- Model name/version properties were added to `application.properties`.
- Duplicate work is prevented with `ON CONFLICT DO NOTHING` on `(did, rkey, model_name, model_version)`.
- Runtime behavior of this transaction against the migrated database was not confirmed in this chat.

**Sequential embedding-worker draft**
- Added an `embedding-worker` Spring profile and profile gating for the Jetstream ingestor and embedding worker components.
- Added a draft work repository that probes pending work for the configured model/version, joins it to `posts.text`, and uses `id`/FIFO order.
- Added a Java HTTP client for `FastAPI /embed`.
- Added an `ApplicationRunner` loop that:
  1. probes for pending work,
  2. sleeps/polls if none is present,
  3. sends a batch to FastAPI,
  4. waits for the response,
  5. checks/attempts to persist vectors,
  6. marks work `done`.
- This is intended as a sequential baseline: one batch is handled at a time, before moving to concurrent HTTP calls/workers.
- No separate worker launch task, Docker Compose worker service, or JVM process has been implemented/verified yet.
- The attempted compile after the embedding-worker draft was interrupted, so it is not currently recorded as a successful compile.
- The draft still needs compile/runtime validation and review of response/model identity validation, dimensions, transaction behavior, profile startup, and worker shutdown/poll behavior.

**Current boundary**

```text
Jetstream -> ingestion profile -> posts + embedding_work
                                      |
                                      v
embedding-worker profile -> FastAPI service -> vectors
                                      |
                                      v
post_embeddings + embedding_work.status='done'
```

## 2026-12-26 status

**What is demonstrably present:**
- Java restructuring and initial Spring JDBC/Flyway work.
- FastAPI and Docker Compose service scaffold.
- Database migration source files.
- A draft sequential embedding worker and work repository.

**What is not yet demonstrated:**
- Flyway startup against a populated or fresh database.
- A successful runtime pass of the sequential embedding worker.
- FastAPI Docker runtime and model startup.
- Java/FastAPI integration.
- Vector persistence and `done` transitions.
- Independent worker launch/process operation.
- Concurrent or multi-worker behavior.

The next project step should be validation and review of this baseline before claiming or designing multi-worker concurrency.
