import os
import uuid
from contextlib import asynccontextmanager
from datetime import datetime, timezone
from decimal import Decimal
from typing import List

import httpx
from fastapi import FastAPI, HTTPException
from sqlalchemy import text

from app.database import SessionLocal, init_db
from app.fraud import fraud_check
from app.models import FraudReason, Payment, PaymentRequest, PaymentStatus

TRANSACTION_SERVICE_URL = os.getenv("TRANSACTION_SERVICE_URL", "http://transaction-service:8081")


@asynccontextmanager
async def lifespan(app: FastAPI):
    init_db()
    yield


app = FastAPI(
    title="BankCore Payment Gateway",
    description="Processes payments with fraud detection. Calls transaction-service for execution.",
    version="1.0.0",
    lifespan=lifespan,
)


# ── Health ────────────────────────────────────────────────────────────────────

@app.get("/api/health")
def health():
    return {"status": "UP", "service": "payment-gateway"}


# ── Payment processing ────────────────────────────────────────────────────────

@app.post("/api/payments", response_model=Payment, status_code=201)
async def create_payment(req: PaymentRequest):
    """
    Full payment flow:
      1. Validate input (Pydantic)
      2. Fraud check (Redis — duplicate reference, amount limit, rate limit)
      3. Call transaction-service to execute the debit/credit
      4. Persist payment record to PostgreSQL
      5. Return payment with status

    This is the 3-hop trace: payment-gateway → transaction-service → account-service
    """
    payment_id = "PAY-" + uuid.uuid4().hex[:8].upper()
    now = datetime.now(timezone.utc)

    # Step 1 — Fraud check (fast, no downstream calls)
    fraud_result = fraud_check(req.fromAccount, req.amount, req.reference)

    if not fraud_result.allowed:
        _persist_payment(payment_id, req, PaymentStatus.FRAUD_REJECTED,
                         fraud_reason=fraud_result.reason, created_at=now)
        raise HTTPException(
            status_code=422,
            detail={
                "error": "PAYMENT_REJECTED",
                "reason": fraud_result.reason,
                "message": _fraud_message(fraud_result.reason),
            }
        )

    # Step 2 — Execute via transaction-service (triggers downstream trace)
    txn_id = None
    status = PaymentStatus.FAILED
    try:
        async with httpx.AsyncClient(timeout=10.0) as client:
            resp = await client.post(
                f"{TRANSACTION_SERVICE_URL}/api/transactions/transfer",
                json={
                    "fromAccount": req.fromAccount,
                    "toAccount": req.toAccount,
                    "amount": str(req.amount),
                    "description": req.description or f"Payment ref {req.reference}",
                },
            )
            resp.raise_for_status()
            txn_data = resp.json()
            txn_id = txn_data.get("transactionId")
            txn_status = txn_data.get("status", "FAILED")
            status = PaymentStatus.COMPLETED if txn_status == "COMPLETED" else PaymentStatus.FAILED

    except httpx.HTTPStatusError as e:
        detail = e.response.text
        _persist_payment(payment_id, req, PaymentStatus.FAILED, created_at=now)
        raise HTTPException(status_code=502, detail=f"Transaction service error: {detail}")

    except httpx.RequestError:
        _persist_payment(payment_id, req, PaymentStatus.FAILED, created_at=now)
        raise HTTPException(status_code=503, detail="Transaction service unavailable")

    # Step 3 — Persist final status
    _persist_payment(payment_id, req, status, transaction_id=txn_id, created_at=now)

    return Payment(
        paymentId=payment_id,
        fromAccount=req.fromAccount,
        toAccount=req.toAccount,
        amount=req.amount,
        reference=req.reference,
        description=req.description,
        status=status,
        transactionId=txn_id,
        createdAt=now,
    )


@app.get("/api/payments/{payment_id}", response_model=Payment)
def get_payment(payment_id: str):
    with SessionLocal() as db:
        row = db.execute(
            text("SELECT * FROM payments WHERE payment_id = :id"),
            {"id": payment_id}
        ).mappings().first()

    if not row:
        raise HTTPException(status_code=404, detail="Payment not found")
    return _row_to_payment(row)


@app.get("/api/payments", response_model=List[Payment])
def list_payments(account: str | None = None, limit: int = 50):
    with SessionLocal() as db:
        if account:
            rows = db.execute(
                text("SELECT * FROM payments WHERE from_account = :a OR to_account = :a ORDER BY created_at DESC LIMIT :l"),
                {"a": account, "l": limit}
            ).mappings().all()
        else:
            rows = db.execute(
                text("SELECT * FROM payments ORDER BY created_at DESC LIMIT :l"),
                {"l": limit}
            ).mappings().all()
    return [_row_to_payment(r) for r in rows]


# ── Helpers ───────────────────────────────────────────────────────────────────

def _persist_payment(payment_id: str, req: PaymentRequest, status: PaymentStatus,
                     fraud_reason: FraudReason | None = None,
                     transaction_id: str | None = None,
                     created_at: datetime | None = None):
    with SessionLocal() as db:
        db.execute(text("""
            INSERT INTO payments
              (payment_id, from_account, to_account, amount, reference, description,
               status, fraud_reason, transaction_id, created_at)
            VALUES
              (:pid, :fa, :ta, :amt, :ref, :desc, :st, :fr, :tid, :cat)
            ON CONFLICT (reference) DO UPDATE SET
              status = EXCLUDED.status,
              transaction_id = EXCLUDED.transaction_id
        """), {
            "pid": payment_id,
            "fa": req.fromAccount,
            "ta": req.toAccount,
            "amt": float(req.amount),
            "ref": req.reference,
            "desc": req.description,
            "st": status.value,
            "fr": fraud_reason.value if fraud_reason else None,
            "tid": transaction_id,
            "cat": created_at or datetime.now(timezone.utc),
        })
        db.commit()


def _row_to_payment(row) -> Payment:
    return Payment(
        paymentId=row["payment_id"],
        fromAccount=row["from_account"],
        toAccount=row["to_account"],
        amount=Decimal(str(row["amount"])),
        reference=row["reference"],
        description=row["description"] or "",
        status=PaymentStatus(row["status"]),
        fraudReason=FraudReason(row["fraud_reason"]) if row["fraud_reason"] else None,
        transactionId=row["transaction_id"],
        createdAt=row["created_at"],
    )


def _fraud_message(reason: FraudReason) -> str:
    messages = {
        FraudReason.DUPLICATE_REFERENCE: "Duplicate payment reference. This payment was already submitted within the last 60 seconds.",
        FraudReason.AMOUNT_LIMIT_EXCEEDED: "Payment amount exceeds the single-transaction limit of $10,000.",
        FraudReason.RATE_LIMIT_EXCEEDED: "Too many payments from this account in a short period. Please wait before trying again.",
    }
    return messages.get(reason, "Payment rejected by fraud detection.")
