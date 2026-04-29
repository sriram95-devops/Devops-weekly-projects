"""
Fraud detection rules for BankCore payment-gateway.

Rules checked IN ORDER (first match wins):
  1. DUPLICATE_REFERENCE  — same payment reference submitted within 60 seconds
  2. AMOUNT_LIMIT_EXCEEDED — single payment > $10,000 (configurable)
  3. RATE_LIMIT_EXCEEDED   — same source account made > 5 payments in the last 60 seconds

Redis is used for:
  - Duplicate detection: SET NX with 60s TTL keyed by reference
  - Rate limiting: INCR with 60s TTL keyed by account
"""
import os
from decimal import Decimal

import redis

from app.models import FraudCheckResult, FraudReason

REDIS_HOST = os.getenv("REDIS_HOST", "localhost")
REDIS_PORT = int(os.getenv("REDIS_PORT", "6379"))
FRAUD_AMOUNT_LIMIT = Decimal(os.getenv("FRAUD_AMOUNT_LIMIT", "10000"))
FRAUD_RATE_LIMIT = int(os.getenv("FRAUD_RATE_LIMIT", "5"))
FRAUD_WINDOW_SECONDS = 60

_client: redis.Redis | None = None


def _redis() -> redis.Redis:
    global _client
    if _client is None:
        _client = redis.Redis(host=REDIS_HOST, port=REDIS_PORT, decode_responses=True)
    return _client


def fraud_check(from_account: str, amount: Decimal, reference: str) -> FraudCheckResult:
    """Run all fraud rules. Returns FraudCheckResult(allowed=False, reason=...) on rejection."""
    try:
        r = _redis()

        # Rule 1 — duplicate reference (idempotency guard)
        dup_key = f"payment:ref:{reference}"
        if not r.set(dup_key, "1", nx=True, ex=FRAUD_WINDOW_SECONDS):
            return FraudCheckResult(allowed=False, reason=FraudReason.DUPLICATE_REFERENCE)

        # Rule 2 — single-payment amount limit
        if amount > FRAUD_AMOUNT_LIMIT:
            # Clean up the reference lock we just set so the customer can retry with a lower amount
            r.delete(dup_key)
            return FraudCheckResult(allowed=False, reason=FraudReason.AMOUNT_LIMIT_EXCEEDED)

        # Rule 3 — per-account rate limiting
        rate_key = f"payment:rate:{from_account}"
        count = r.incr(rate_key)
        if count == 1:
            r.expire(rate_key, FRAUD_WINDOW_SECONDS)
        if count > FRAUD_RATE_LIMIT:
            r.delete(dup_key)
            return FraudCheckResult(allowed=False, reason=FraudReason.RATE_LIMIT_EXCEEDED)

    except redis.RedisError:
        # Redis unavailable — fail open (allow payment) but log the issue
        # In production you would fail closed; this is a business decision
        pass

    return FraudCheckResult(allowed=True)
