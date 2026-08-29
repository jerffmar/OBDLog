from fastapi import APIRouter, HTTPException, Query
from typing import List, Optional
from datetime import datetime, timedelta, timezone
from app.database import db
from app.models.schemas import TelemetriaPonto, VeiculoStatusResponse

router = APIRouter(prefix="/api/telemetria", tags=["Telemetria"])

@router.get("/veiculos", response_model=List[VeiculoStatusResponse])
async def listar_veiculos():
    """
    Retorna lista de todos os veículos com o status mais recente de cada um.
    """
    rows = await db.fetch("SELECT * FROM vw_ultimos_dados")
    return [
        VeiculoStatusResponse(
            device_id=r["device_id"],
            cliente_email=r["cliente_email"],
            apelido=r["veiculo_apelido"],
            ultimo_contato=r["ultimo_contato"],
            rpm=r["rpm"],
            speed=r["speed"],
            coolant_temp=r["coolant_temp"],
            voltage=r["voltage"],
            fuel_level=r["fuel_level"],
            latitude=r["latitude"],
            longitude=r["longitude"]
        )
        for r in rows
    ]

@router.get("/veiculos/{device_id}/ultimo", response_model=Optional[VeiculoStatusResponse])
async def obter_ultimo_status(device_id: str):
    """
    Retorna o último registro de telemetria de um veículo específico.
    """
    row = await db.fetchrow("SELECT * FROM vw_ultimos_dados WHERE device_id = $1", device_id)
    if not row:
        raise HTTPException(status_code=404, detail="Veículo não encontrado")
    
    return VeiculoStatusResponse(
        device_id=row["device_id"],
        cliente_email=row["cliente_email"],
        apelido=row["veiculo_apelido"],
        ultimo_contato=row["ultimo_contato"],
        rpm=row["rpm"],
        speed=row["speed"],
        coolant_temp=row["coolant_temp"],
        voltage=row["voltage"],
        fuel_level=row["fuel_level"],
        latitude=row["latitude"],
        longitude=row["longitude"]
    )

@router.get("/veiculos/{device_id}/historico", response_model=List[TelemetriaPonto])
async def obter_historico(
    device_id: str,
    minutos: int = Query(30, ge=1, le=1440, description="Janela de tempo em minutos"),
    limit: int = Query(500, ge=1, le=5000)
):
    """
    Retorna os pontos históricos de telemetria dos últimos X minutos.
    """
    since = datetime.now(timezone.utc) - timedelta(minutes=minutos)
    rows = await db.fetch(
        """
        SELECT timestamp, rpm, speed, coolant_temp, voltage, fuel_level,
               fuel_rate, engine_load, throttle_pos, latitude, longitude
        FROM obd_telemetria
        WHERE device_id = $1 AND timestamp >= $2
        ORDER BY timestamp ASC
        LIMIT $3
        """,
        device_id, since, limit
    )
    return [
        TelemetriaPonto(
            timestamp=r["timestamp"],
            rpm=r["rpm"],
            speed=r["speed"],
            coolant_temp=r["coolant_temp"],
            voltage=r["voltage"],
            fuel_level=r["fuel_level"],
            fuel_rate=r["fuel_rate"],
            engine_load=r["engine_load"],
            throttle_pos=r["throttle_pos"],
            latitude=r["latitude"],
            longitude=r["longitude"]
        )
        for r in rows
    ]

@router.get("/veiculos/{device_id}/viagens")
async def listar_viagens(device_id: str):
    """
    Retorna o resumo agregado de todas as viagens de um veículo.
    """
    rows = await db.fetch(
        "SELECT * FROM vw_resumo_viagens WHERE device_id = $1 LIMIT 50",
        device_id
    )
    return [dict(r) for r in rows]
