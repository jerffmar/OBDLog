import pytest
import pytest_asyncio
from app.database import db

@pytest_asyncio.fixture(autouse=True)
async def setup_db():
    await db.connect()
    yield
    await db.disconnect()
