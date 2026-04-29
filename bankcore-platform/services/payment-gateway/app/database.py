import os
from sqlalchemy import create_engine, text
from sqlalchemy.orm import sessionmaker

DB_HOST = os.getenv("DB_HOST", "localhost")
DB_PORT = os.getenv("DB_PORT", "5432")
DB_NAME = os.getenv("DB_NAME", "bankdb")
DB_USER = os.getenv("DB_USER", "bankuser")
DB_PASS = os.getenv("DB_PASS", "bankpass")

DATABASE_URL = f"postgresql://{DB_USER}:{DB_PASS}@{DB_HOST}:{DB_PORT}/{DB_NAME}"

engine = create_engine(DATABASE_URL, pool_pre_ping=True)
SessionLocal = sessionmaker(bind=engine)


def init_db() -> None:
    """Create the payments table if it does not exist."""
    with engine.connect() as conn:
        conn.execute(text("""
            CREATE TABLE IF NOT EXISTS payments (
                payment_id      VARCHAR(50)    PRIMARY KEY,
                from_account    VARCHAR(20)    NOT NULL,
                to_account      VARCHAR(20)    NOT NULL,
                amount          NUMERIC(15,2)  NOT NULL,
                reference       VARCHAR(100)   NOT NULL UNIQUE,
                description     TEXT           DEFAULT '',
                status          VARCHAR(20)    NOT NULL DEFAULT 'PENDING',
                fraud_reason    VARCHAR(50),
                transaction_id  VARCHAR(50),
                created_at      TIMESTAMPTZ    NOT NULL DEFAULT NOW()
            )
        """))
        conn.commit()
