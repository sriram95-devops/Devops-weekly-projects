import os
from sqlalchemy import create_engine, text
from sqlalchemy.orm import sessionmaker

DB_HOST = os.getenv("DB_HOST", "localhost")
DB_PORT = os.getenv("DB_PORT", "5432")
DB_NAME = os.getenv("DB_NAME", "productdb")
DB_USER = os.getenv("DB_USER", "demouser")
DB_PASS = os.getenv("DB_PASS", "demopass")

DATABASE_URL = f"postgresql://{DB_USER}:{DB_PASS}@{DB_HOST}:{DB_PORT}/{DB_NAME}"

engine = create_engine(DATABASE_URL, pool_pre_ping=True)
SessionLocal = sessionmaker(bind=engine)


def init_db() -> None:
    """Create the products table and seed demo data if empty."""
    with engine.connect() as conn:
        conn.execute(text("""
            CREATE TABLE IF NOT EXISTS products (
                id          SERIAL PRIMARY KEY,
                name        VARCHAR(200) NOT NULL,
                category    VARCHAR(100) NOT NULL,
                price       NUMERIC(10,2) NOT NULL,
                stock       INTEGER NOT NULL DEFAULT 0,
                description TEXT
            )
        """))
        count = conn.execute(text("SELECT COUNT(*) FROM products")).scalar()
        if count == 0:
            conn.execute(text("""
                INSERT INTO products (name, category, price, stock, description) VALUES
                ('Laptop Pro 15',       'Electronics',  1299.99, 50,  'High-performance laptop'),
                ('Wireless Mouse',      'Accessories',    29.99, 200, 'Ergonomic wireless mouse'),
                ('USB-C Hub 7-in-1',    'Accessories',    49.99, 150, 'Multi-port USB-C hub'),
                ('Mechanical Keyboard', 'Electronics',    89.99,  75, 'Tactile mechanical keyboard'),
                ('4K Monitor 27"',      'Electronics',   399.99,  30, '4K UHD IPS monitor')
            """))
        conn.commit()
