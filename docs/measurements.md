# Measurements

## Jetstream event rate (posts collection)

Method: `websocat "wss://<endpoint>/subscribe?wantedCollections=app.bsky.feed.post" | head -n 3000 > sample.jsonl`, then count by `operation`/`kind` with `grep -c`. The window is the span between the first and last `time_us` (Jetstream's clock, not the local wall clock), so the rate does not depend on how the capture process was stopped.

| Date/time (UTC)              | Endpoint           | Filter    | Events | Window  | create/s | delete/s | update/s | non-commit/s | total/s |
|------------------------------|--------------------|-----------|--------|---------|----------|----------|----------|--------------|---------|
| 2026-11-20 18:17:15–18:18:11 | jetstream2.us-east | feed.post | 3000   | 56.55 s | 48.3     | 3.8      | 0.02     | 1.0          | 53.0    |

Raw counts (sample 1): 2731 create, 213 delete, 1 update, 55 non-commit (`account`/`identity`).

Notes:
- Single sample, Friday 13:17 US Eastern. It says nothing about peak/trough or daily volume yet. Take more samples at different times before sizing anything.
- `wantedCollections` does not filter out `account`/`identity` events (~1.8% of events here).
- Deletes are ~7% of events (~1 per 13 creates), so delete handling (open problem #7) is a steady-state path, not an edge case.
- An earlier 60 s `timeout`-based capture was discarded: the file covered only 2.94 s of `time_us`, most likely because output was lost when the process was killed. Lesson: measure with the data's own timestamps.
