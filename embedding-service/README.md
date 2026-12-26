# Tren embedding service

Small FastAPI service that loads a Sentence Transformers model and returns
normalized embeddings for a batch of texts.

The default model is `sentence-transformers/all-MiniLM-L6-v2`, which produces
384-dimensional vectors.

## Run locally

From this directory:

```text
python -m venv .venv
.venv\Scripts\activate
pip install -r requirements.txt
uvicorn app.main:app --host 0.0.0.0 --port 8000
```

Open `http://localhost:8000/docs` for the API documentation.

## Example request

```text
POST /embed
Content-Type: application/json

{"texts":["A post about distributed systems","A post about databases"]}
```

## Environment

- `EMBEDDING_MODEL`: Sentence Transformers model identifier.
- `EMBEDDING_MODEL_VERSION`: application-provided version label.
- `MAX_TEXTS_PER_REQUEST`: maximum texts accepted in one request.
