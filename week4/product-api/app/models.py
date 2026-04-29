from pydantic import BaseModel
from typing import Optional

class Product(BaseModel):
    id: int
    name: str
    category: str
    price: float
    stock: int
    description: Optional[str] = None

class ProductCreate(BaseModel):
    name: str
    category: str
    price: float
    stock: int
    description: Optional[str] = None
