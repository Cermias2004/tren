import os
from contextlib import asynccontextmanager
from typing import Annotated

from fastapi import FastAPI, HTTPException, status
from pydantic import BaseModel, Field
from sentence_transformers import SentenceTransformer


MODEL_NAME = os.getenv("EMBEDDING_MODEL", "sentence-transformers/all-MiniLM-L6-v2")
MODEL_VERSION = os.getenv("EMBEDDING_MODEL_VERSION", "unknown")
MAX_TEXTS_PER_REQUEST = int(os.getenv("MAX_TEXTS_PER_REQUEST", "128"))


class EmbedRequest(BaseModel):
    texts: list[Annotated[str, Field(min_length=1)]] = Field(
        min_length=1,
        max_length=MAX_TEXTS_PER_REQUEST,
    )


class EmbedResponse(BaseModel):
    model: str
    model_version: str
    dimensions: int
    vectors: list[list[float]]


class ReadinessResponse(BaseModel):
    ready: bool
    model: str
    model_version: str


@asynccontextmanager
async def lifespan(application: FastAPI):
    application.state.model = SentenceTransformer(MODEL_NAME)
    application.state.ready = True
    yield
    application.state.ready = False
    application.state.model = None


app = FastAPI(title="Tren embedding service", lifespan=lifespan)


@app.get("/health")
def health():
    return {"status": "ok"}


@app.get("/ready", response_model=ReadinessResponse)
def ready():
    if not getattr(app.state, "ready", False):
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail="Model is not loaded",
        )

    return ReadinessResponse(
        ready=True,
        model=MODEL_NAME,
        model_version=MODEL_VERSION,
    )


@app.post("/embed", response_model=EmbedResponse)
def embed(request: EmbedRequest):
    if not getattr(app.state, "ready", False):
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail="Model is not loaded",
        )

    vectors = app.state.model.encode(
        request.texts,
        batch_size=len(request.texts),
        normalize_embeddings=True,
        convert_to_numpy=True,
    )

    result = vectors.tolist()
    if not result:
        raise HTTPException(
            status_code=status.HTTP_422_UNPROCESSABLE_ENTITY,
            detail="No embeddings returned",
        )

    dimensions = len(result[0])
    if any(len(vector) != dimensions for vector in result):
        raise HTTPException(
            status_code=status.HTTP_500_INTERNAL_SERVER_ERROR,
            detail="Embedding dimensions are inconsistent",
        )

    return EmbedResponse(
        model=MODEL_NAME,
        model_version=MODEL_VERSION,
        dimensions=dimensions,
        vectors=result,
    )
