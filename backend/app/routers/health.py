from fastapi import APIRouter
from app.database import db
import time

router = APIRouter(tags=["Health"])

@router.get("/health")
async def health_check():
    """
    Verifica a saúde do serviço e mede a latência com o PostgreSQL em db.jerffmar.com.
    """
    t0 = time.time()
    db_ok = False
    error_msg = None
    try:
        row = await db.fetchrow("SELECT NOW() as db_time, current_database() as db_name")
        latencia_ms = round((time.time() - t0) * 1000, 2)
        db_ok = True
        return {
            "status": "healthy",
            "database": "connected",
            "db_name": row["db_name"],
            "db_time": str(row["db_time"]),
            "db_latency_ms": latencia_ms,
            "version": "1.0.0"
        }
    except Exception as e:
        error_msg = str(e)
        return {
            "status": "degraded",
            "database": "error",
            "error": error_msg,
            "version": "1.0.0"
        }
