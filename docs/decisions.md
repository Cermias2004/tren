# Decisions

## 2026-12-05: Use a single nullable cursor row for the current Jetstream stream

**What:** For the current single post-collection subscription, use one `ingest_cursor` row with a nullable `cursor` column. Seed the row once with `NULL`; the application will update that row rather than insert additional rows. Store Jetstream's legacy `time_us` cursor as a PostgreSQL `bigint` and read it into Java as `Long`.

At startup:
- A `NULL` cursor means there is no checkpoint, so connect at the live tail.
- A cursor within the configured 36-hour replay window is added to the WebSocket URL as the `cursor` query parameter.
- A cursor older than that window is not used; start at the live tail and log the resulting recovery gap.

**Why:**
- There is currently one Jetstream subscription, so a per-stream cursor registry would add unnecessary scope.
- Jetstream replay is inclusive and at-least-once, so duplicate posts are expected and are handled by the `(did, rkey)` primary key with `ON CONFLICT DO NOTHING`.
- `NULL` distinguishes an initialized cursor row with no checkpoint from a missing table/row, which should be treated as a startup error.
- Cursor advancement must be committed atomically with the post batch it represents; otherwise a crash could leave the checkpoint ahead of persisted posts.

**Alternatives rejected (for now):**
- Starting at the live tail whenever the process starts: simpler, but loses events during downtime.
- A cursor row per subscription: useful if multiple subscriptions are added, but not needed for the current single stream.
- Silently treating a cursor older than the replay window as a normal resume: this hides an unrecoverable gap. Own recordings are needed to backfill beyond Jetstream's retention.

**Status:** Startup loading and age checking are implemented. Updating the cursor with committed batches, reconnecting from it, and verifying the database's seeded row remain unfinished.

## 2026-11-23: Ingestor flushes posts in batches of 100 (size trigger only)

**What:** The ingestor's WebSocket listener accumulates parsed posts and inserts them into `posts` once 100 have been collected. There is no time-based flush yet.

**Why:**
- The posts stream is busy enough that 100 posts fill in well under a second, so a time trigger adds little for now.
- A size-only trigger keeps all batch access on the WebSocket thread. A timer would add a second thread touching the same batch, which needs synchronization.
- Losing a partial batch (<100 posts) on shutdown is acceptable: the cursor is only saved after a batch commits, so those events are replayed on restart.

**Alternatives rejected (for now):**
- Size OR time (100 posts or 1 second, `ScheduledExecutorService`): needed if the stream gets quiet or latency matters; deferred because of the shared-batch concurrency issue.
- Timer only (flush every second): simpler coordination, but still two threads.
- Insert per post: one round trip per post; too slow at the stream's rate.

## 2026-11-26: `posts` column types: `text` identifiers, nullable `lang`, real timestamp for `time_us`

**What:**
- `did` and `rkey` changed from `character(24)` / `character(13)` to `text`.
- `lang` stays `varchar(10)`, but its default `'en'` was dropped. A post with no language is stored as `NULL`. Only the first language tag is stored.
- `time_us` is `timestamp with time zone`. The ingestor converts Jetstream's microseconds-since-epoch value in Java (`Instant.ofEpochSecond(us / 1_000_000, (us % 1_000_000) * 1_000)`), wraps it as an `OffsetDateTime` in UTC and binds it with `setObject`.

**Why:**
- A `did:plc:` DID is 32 characters, and `did:web:` DIDs can be longer, so every insert failed under `character(24)`.
- Post rkeys are usually 13-character TIDs, but the protocol allows other keys up to 512 characters. `character(n)` also pads short values with spaces, which makes comparisons surprising.
- A default of `'en'` records a guess as a fact. `NULL` means "unknown", so language filtering in Tier 1 can tell missing from English.
- Converting in Java keeps full microsecond precision. The Postgres driver maps `OffsetDateTime` to `timestamptz` and does not accept a bare `Instant`.

**Alternatives rejected:**
- `varchar(n)` with larger limits for `did`/`rkey`: in Postgres it has no performance advantage over `text` and only adds a length that can be wrong.
- Storing `time_us` as `bigint`: exact, but every time-based query (per-minute counts, baselines) would need conversion.
- Converting in SQL with `to_timestamp(? / 1000000.0)`: goes through `double precision`, which can lose the last microsecond at current epoch values.
- Storing all language tags (`text[]`): no current consumer needs more than the first.

## 2026-11-26: Ingestor stores only `commit` events with `operation = "create"`

**What:** The listener keeps an event only if `kind` is `"commit"` and `commit.operation` is `"create"`. Deletes, updates and `account`/`identity` events are ignored.

**Why:**
- Delete events have no `record`, so parsing them as posts threw a `NullPointerException`, which closed the WebSocket.
- Updates are rare (about 0.02/s in the 2026-11-20 sample).
- The goal of this step is a working end-to-end pipeline into `posts`.

**Alternatives rejected (for now):**
- Handling deletes now: required by open problem #7 (deletes must come out of the cluster counts). Deletes are about 7% of events, so this is a steady-state path that must come back. It is deferred until clusters exist.
- Treating updates as upserts: deferred together with deletes.
