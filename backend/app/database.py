import asyncpg
from typing import Optional
from loguru import logger
from app.config import settings

class Database:
    def __init__(self):
        self.pool: Optional[asyncpg.Pool] = None

    async def connect(self):
        logger.info(f"Conectando ao PostgreSQL em {settings.DATABASE_HOST}:{settings.DATABASE_PORT}/{settings.DATABASE_NAME}...")
        try:
            self.pool = await asyncpg.create_pool(
                host=settings.DATABASE_HOST,
                port=settings.DATABASE_PORT,
                user=settings.DATABASE_USER,
                password=settings.DATABASE_PASSWORD,
                database=settings.DATABASE_NAME,
                min_size=2,
                max_size=10,
                timeout=10.0,
                command_timeout=10.0
            )
            logger.success("Pool de conexões com PostgreSQL estabelecido com sucesso.")
        except Exception as e:
            logger.error(f"Erro ao conectar ao PostgreSQL: {e}")
            raise

    async def disconnect(self):
        if self.pool:
            logger.info("Fechando pool de conexões com PostgreSQL...")
            await self.pool.close()
            logger.info("Pool de conexões fechado.")

    async def fetchrow(self, query: str, *args):
        async with self.pool.acquire() as conn:
            return await conn.fetchrow(query, *args)

    async def fetch(self, query: str, *args):
        async with self.pool.acquire() as conn:
            return await conn.fetch(query, *args)

    async def execute(self, query: str, *args):
        async with self.pool.acquire() as conn:
            return await conn.execute(query, *args)

db = Database()
