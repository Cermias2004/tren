# Tren Architecture

```mermaid
flowchart LR
    jetstream["Bluesky Jetstream<br/>public post, delete, and update events"]

    subgraph ingestion["Ingestion"]
        ingestor["Ingestor<br/>WebSocket<br/>batch 100 or 1 second"]
        recorder["Recorder / Replayer<br/>hourly JSONL.zst<br/>1x / 10x / 50x"]
    end

    subgraph postgres["PostgreSQL + pgvector"]
        posts["posts<br/>post URI, text, language, timestamp"]
        cursor["ingest_cursor<br/>saved after post batch commit"]
        jobs["jobs<br/>type, payload, status, attempts, lease"]
        clusters["clusters<br/>384-dim vectors and versions"]
        counts["cluster_minute_counts<br/>activity and baselines"]
        summaries["summaries<br/>text, cited URIs, tokens, cost"]
    end

    subgraph processing["Processing"]
        tier1["Tier 1 Workers<br/>EMBED_BATCH<br/>filter, ONNX embed, cluster"]
        tier2["Tier 2 Workers<br/>SUMMARIZE_CLUSTER<br/>LLM, rate limit, idempotency"]
        scheduler["Trend Scheduler<br/>singleton<br/>runs every minute"]
    end

    subgraph delivery["Delivery"]
        api["REST API<br/>GET /trends<br/>GET /stories/{id}"]
        dashboard["React Dashboard<br/>polling, then SSE"]
    end

    jetstream --> ingestor
    recorder --> ingestor
    ingestor -->|batch commit| posts
    ingestor -->|save cursor| cursor
    posts --> jobs
    jobs -->|claim EMBED_BATCH| tier1
    tier1 --> clusters
    tier1 --> counts
    counts --> scheduler
    scheduler -->|enqueue SUMMARIZE_CLUSTER| jobs
    jobs -->|claim SUMMARIZE_CLUSTER| tier2
    tier2 --> summaries
    clusters --> api
    counts --> api
    summaries --> api
    api --> dashboard
```

## Component roles

| Component | Role |
|---|---|
| Jetstream | Produces the public Bluesky event firehose. |
| Ingestor | Batch-inserts posts and advances the cursor only after a batch commits. |
| Recorder / Replayer | Stores raw events for backfill and replay load tests. |
| PostgreSQL | Stores posts, cluster state, counts, summaries, cursor state, and jobs. |
| Tier 1 Workers | Embed batches and assign posts to existing or newly created clusters. |
| Trend Scheduler | Counts cluster activity and enqueues cluster summaries when trends cross thresholds. |
| Tier 2 Workers | Generate and persist summaries with shared rate limiting and idempotency. |
| REST API / Dashboard | Exposes trend and story data. |

## Important design boundaries

- The system is at-least-once, so post and job processing must be idempotent.
- The jobs table is the PostgreSQL-backed queue; no Kafka or Redis is planned unless measurement shows a need.
- Tier 1 processing is high-volume and CPU-bound.
- Tier 2 processing is low-volume, slow, rate-limited, and potentially expensive.
- The ingestor and scheduler need leader election before they may run as horizontally scaled singletons.
