from pydantic import BaseModel, field_validator
from decimal import Decimal
from typing import Optional
from datetime import datetime
import enum


class PaymentStatus(str, enum.Enum):
    PENDING = "PENDING"
    COMPLETED = "COMPLETED"
    FAILED = "FAILED"
    FRAUD_REJECTED = "FRAUD_REJECTED"


class FraudReason(str, enum.Enum):
    DUPLICATE_REFERENCE = "DUPLICATE_REFERENCE"
    AMOUNT_LIMIT_EXCEEDED = "AMOUNT_LIMIT_EXCEEDED"
    RATE_LIMIT_EXCEEDED = "RATE_LIMIT_EXCEEDED"


class PaymentRequest(BaseModel):
    fromAccount: str
    toAccount: str
    amount: Decimal
    reference: str          # idempotency key — must be unique per payment
    description: str = ""

    @field_validator("amount")
    @classmethod
    def amount_must_be_positive(cls, v: Decimal) -> Decimal:
        if v <= 0:
            raise ValueError("Payment amount must be positive")
        return v

    @field_validator("fromAccount", "toAccount")
    @classmethod
    def account_format(cls, v: str) -> str:
        if not v.startswith("BK-"):
            raise ValueError("Account number must start with BK-")
        return v


class Payment(BaseModel):
    paymentId: str
    fromAccount: str
    toAccount: str
    amount: Decimal
    reference: str
    description: str
    status: PaymentStatus
    fraudReason: Optional[FraudReason] = None
    transactionId: Optional[str] = None
    createdAt: datetime

    class Config:
        from_attributes = True


class FraudCheckResult(BaseModel):
    allowed: bool
    reason: Optional[FraudReason] = None
