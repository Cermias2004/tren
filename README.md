# tren

Real-time trend detection on the Bluesky firehose, built on a distributed job queue written from scratch.

> **Status:** early. Milestone 1 (ingestion) is in progress. Nothing below is built yet unless the milestone list says so.

## What it does

tren reads every public Bluesky post as it is published, groups similar posts into topics, spots topics that are growing unusually fast, and uses an LLM to write a short summary of each trend that cites the posts it is based on.

The job queue underneath is the core of the project. It runs on PostgreSQL alone, with no Kafka or Redis, and is designed to survive crashed workers, retries and duplicate events without losing work or paying for the same LLM call twice.

## Architecture

```
Jetstream ─► Ingestor ─► posts (Postgres) ─► jobs table ─┬─► Tier 1: EMBED_BATCH workers ─► clusters
                │                                         └─► Tier 2: SUMMARIZE_CLUSTER workers
           Recorder/Replayer                    Trend scheduler ─► enqueues SUMMARIZE_CLUSTER
                                                REST API ─► dashboard
```

For a visual diagram with Mermaid-rendered boxes and data-flow labels, open [docs/architecture.md](docs/architecture.md) and press `Ctrl+Shift+V` for VS Code Markdown Preview.

| Component | Role |
|---|---|
| **Ingestor** | Subscribes to [Jetstream](https://github.com/bluesky-social/jetstream), batch-inserts posts, and deduplicates on the post URI. Delivery is at-least-once. |
| **Recorder / Replayer** | Saves raw events to hourly compressed files and replays them at 1×, 10× or 50× speed, for testing and load tests. |
| **Tier 1 workers** | Embed posts locally with a small sentence-transformer (ONNX Runtime) and assign each one to the nearest topic cluster (pgvector). |
| **Trend scheduler** | Runs once a minute: counts posts per cluster and flags clusters growing fast against their baseline. |
| **Tier 2 workers** | Summarize trending clusters with an LLM, with rate limiting and idempotency. |
| **API / dashboard** | `GET /trends`, `GET /stories/{id}`. |

## Distributed-systems problems tackled

1. Job claiming with leases, and reclaiming jobs from crashed workers
2. Retries with backoff, and a dead-letter queue
3. Idempotency for LLM calls (never pay twice for the same summary)
4. A rate limiter shared by all LLM workers
5. Concurrent creation of the same new cluster
6. Leader election for singleton components (ingestor, scheduler)
7. Post deletes removed from cluster counts, even when events arrive out of order

## Stack

Java 21 · Spring Boot · PostgreSQL + pgvector · ONNX Runtime · Docker · Testcontainers · GitHub Actions · Prometheus + Grafana · AWS + Terraform · React

## Milestones

- [ ] **1.** Ingestor, recorder, `posts` table, and a live posts/sec counter
- [ ] **2.** Job queue, `EMBED_BATCH` and clustering, multiple workers in Docker, top-10 clusters page
- [ ] **3.** Failure handling, `SUMMARIZE_CLUSTER`, dead-letter queue, killing workers mid-burst on purpose
- [ ] **4.** Leader election, plus Prometheus and Grafana dashboards
- [ ] **5.** Replay load tests on AWS with Terraform, and a final report

## Measurements

First sample (2026-11-20, ~1 minute, US afternoon): about **48 new posts/sec** and **4 deletes/sec** on Jetstream. One sample doesn't show peak load. See [docs/measurements.md](docs/measurements.md) for the method and caveats.

Design decisions and the alternatives rejected are recorded in [docs/decisions.md](docs/decisions.md).
