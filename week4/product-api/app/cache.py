import os
import redis

REDIS_HOST = os.getenv("REDIS_HOST", "localhost")
REDIS_PORT = int(os.getenv("REDIS_PORT", "6379"))
CACHE_TTL  = int(os.getenv("CACHE_TTL_SECONDS", "60"))

_client: redis.Redis | None = None


def get_client() -> redis.Redis:
    global _client
    if _client is None:
        _client = redis.Redis(host=REDIS_HOST, port=REDIS_PORT, decode_responses=True)
    return _client


def get_cached(key: str) -> str | None:
    try:
        return get_client().get(key)
    except redis.RedisError:
        return None


def set_cached(key: str, value: str) -> None:
    try:
        get_client().setex(key, CACHE_TTL, value)
    except redis.RedisError:
        pass  # Cache miss is acceptable; fall through to DB
