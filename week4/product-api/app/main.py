import json
import os
from contextlib import asynccontextmanager
from typing import List

from fastapi import FastAPI, HTTPException
from sqlalchemy import text

from app.cache import get_cached, set_cached
from app.database import SessionLocal, init_db
from app.models import Product


@asynccontextmanager
async def lifespan(app: FastAPI):
    init_db()
    yield


app = FastAPI(
    title="Product API",
    description="Week 4 — Docker deep-dive demo service",
    version="1.0.0",
    lifespan=lifespan,
)


@app.get("/api/health")
def health():
    return {"status": "ok", "service": "product-api"}


@app.get("/api/products", response_model=List[Product])
def get_products():
    cache_key = "products:all"
    cached = get_cached(cache_key)
    if cached:
        return json.loads(cached)

    with SessionLocal() as db:
        rows = db.execute(text("SELECT * FROM products ORDER BY id")).mappings().all()
        result = [dict(r) for r in rows]

    set_cached(cache_key, json.dumps(result))
    return result


@app.get("/api/products/{product_id}", response_model=Product)
def get_product(product_id: int):
    cache_key = f"products:{product_id}"
    cached = get_cached(cache_key)
    if cached:
        return json.loads(cached)

    with SessionLocal() as db:
        row = db.execute(
            text("SELECT * FROM products WHERE id = :id"), {"id": product_id}
        ).mappings().first()

    if not row:
        raise HTTPException(status_code=404, detail="Product not found")

    result = dict(row)
    set_cached(cache_key, json.dumps(result))
    return result


@app.get("/api/env")
def env_info():
    return {
        "environment": os.getenv("APP_ENV", "local"),
        "db_host":     os.getenv("DB_HOST", "localhost"),
        "redis_host":  os.getenv("REDIS_HOST", "localhost"),
    }
