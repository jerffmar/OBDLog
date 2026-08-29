from contextlib import asynccontextmanager
from fastapi import FastAPI
from fastapi.middleware.cors import CORSMiddleware
from loguru import logger
import sys

from app.config import settings
from app.database import db
from app.routers import upload, telemetria, pagamento, health

# Configuração de logs
logger.remove()
logger.add(
    sys.stdout,
    colorize=True,
    format="<green>{time:YYYY-MM-DD HH:mm:ss}</green> | <level>{level: <8}</level> | <cyan>{name}</cyan>:<cyan>{function}</cyan> - <level>{message}</level>"
)

@asynccontextmanager
async def lifespan(app: FastAPI):
    # Startup
    logger.info("Iniciando AutoMetrics Telemetry API...")
    try:
        await db.connect()
    except Exception as e:
        logger.warning(f"Falha na conexão inicial com o banco: {e}")
    yield
    # Shutdown
    logger.info("Encerrando AutoMetrics API...")
    await db.disconnect()

app = FastAPI(
    title="AutoMetrics OBD2 Telemetry API",
    description="API de Ingestão Torque Pro, Telemetria Automotiva e Checkout Web3 (LTC/ETH/BTC)",
    version="1.0.0",
    lifespan=lifespan
)

# CORS para desenvolvimento local
app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_credentials=True,
    allow_methods=["*"],
    allow_headers=["*"],
)

# Inclusão de rotas
app.include_router(upload.router)
app.include_router(telemetria.router)
app.include_router(pagamento.router)
app.include_router(health.router)

if __name__ == "__main__":
    import uvicorn
    uvicorn.run(
        "app.main:app",
        host=settings.APP_HOST,
        port=settings.APP_PORT,
        reload=settings.DEBUG
    )
