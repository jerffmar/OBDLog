import json
from datetime import datetime, timezone
from typing import Dict, Any, Tuple
from loguru import logger
from app.database import db

# Mapeamento de chaves do Torque Pro para colunas da tabela obd_telemetria
PID_MAP = {
    # RPM
    "kff100c": "rpm",
    "k21": "rpm",
    # Velocidade
    "kff1001": "speed",
    "kd": "speed",
    # Temperatura Arrefecimento
    "kff1005": "coolant_temp",
    "k5": "coolant_temp",
    # Temperatura Admissão
    "kff1006": "intake_temp",
    "kf": "intake_temp",
    # Tensão da Bateria
    "kff1238": "voltage",
    "kff1225": "voltage",
    "k42": "voltage",
    # Nível de Combustível
    "kff1239": "fuel_level",
    "k2f": "fuel_level",
    # Consumo Instantâneo
    "kff1203": "fuel_rate",
    # Carga do Motor
    "kff1204": "engine_load",
    "k4": "engine_load",
    # Posição da Borboleta
    "kff1007": "throttle_pos",
    "k11": "throttle_pos",
    # Temperatura Ambiente
    "kff1008": "ambient_temp",
    "k46": "ambient_temp",
    # GPS
    "kff1006_lat": "latitude",
    "kff1007_lon": "longitude",
}

def parse_float_safe(val: Any) -> float | None:
    if val is None:
        return None
    try:
        f = float(val)
        return f
    except (ValueError, TypeError):
        return None

async def processar_upload_torque(params: Dict[str, Any], client_ip: str) -> Tuple[bool, str]:
    """
    Processa uma requisição GET /upload do Torque Pro e armazena os dados no PostgreSQL.
    Retorna sempre 'OK!' conforme exigido pelo protocolo do Torque Pro.
    """
    email = params.get("eml")
    device_id = params.get("id")
    session_id = params.get("session")
    time_raw = params.get("time")

    if not email or not device_id:
        logger.warning(f"Upload rejeitado por falta de identificador: eml={email}, id={device_id}")
        return False, "Faltam identificadores eml ou id"

    # Converter timestamp
    if time_raw:
        try:
            ts_ms = int(time_raw)
            dt = datetime.fromtimestamp(ts_ms / 1000.0, tz=timezone.utc)
        except Exception:
            dt = datetime.now(timezone.utc)
    else:
        dt = datetime.now(timezone.utc)

    # 1. Verificar cliente e assinatura no PostgreSQL
    cliente = await db.fetchrow(
        "SELECT id, status FROM clientes WHERE email = $1",
        email
    )

    if not cliente:
        # Auto-registro como pendente se não existir
        cliente = await db.fetchrow(
            """
            INSERT INTO clientes (email, status)
            VALUES ($1, 'pendente')
            ON CONFLICT (email) DO UPDATE SET email = EXCLUDED.email
            RETURNING id, status
            """,
            email
        )

    cliente_id = cliente["id"]

    # 2. Registrar/Atualizar dispositivo
    await db.execute(
        """
        INSERT INTO dispositivos (cliente_id, device_id)
        VALUES ($1, $2)
        ON CONFLICT (cliente_id, device_id) DO NOTHING
        """,
        cliente_id, device_id
    )

    # 3. Separar PIDs mapeados e brutos (JSONB)
    structured_data = {
        "rpm": None,
        "speed": None,
        "coolant_temp": None,
        "intake_temp": None,
        "voltage": None,
        "fuel_level": None,
        "fuel_rate": None,
        "engine_load": None,
        "throttle_pos": None,
        "ambient_temp": None,
        "latitude": None,
        "longitude": None,
        "altitude": None,
        "gps_speed": None,
    }
    raw_pids = {}

    for k, v in params.items():
        if k in ("eml", "id", "session", "time"):
            continue
        
        # GPS no Torque Pro pode vir como kff1006 / kff1007 dependendo da configuração
        if k.lower() in ("lat", "latitude"):
            structured_data["latitude"] = parse_float_safe(v)
            continue
        if k.lower() in ("lon", "longitude"):
            structured_data["longitude"] = parse_float_safe(v)
            continue

        target_col = PID_MAP.get(k.lower())
        parsed_val = parse_float_safe(v)

        if target_col and parsed_val is not None:
            structured_data[target_col] = parsed_val
        else:
            raw_pids[k] = v

    # 4. Inserir telemetria no PostgreSQL
    await db.execute(
        """
        INSERT INTO obd_telemetria (
            cliente_id, device_id, session_id, timestamp,
            rpm, speed, coolant_temp, intake_temp, voltage,
            fuel_level, fuel_rate, engine_load, throttle_pos, ambient_temp,
            latitude, longitude, altitude, gps_speed,
            raw_pids
        ) VALUES (
            $1, $2, $3, $4,
            $5, $6, $7, $8, $9,
            $10, $11, $12, $13, $14,
            $15, $16, $17, $18,
            $19
        )
        """,
        cliente_id,
        device_id,
        session_id,
        dt,
        structured_data["rpm"],
        structured_data["speed"],
        structured_data["coolant_temp"],
        structured_data["intake_temp"],
        structured_data["voltage"],
        structured_data["fuel_level"],
        structured_data["fuel_rate"],
        structured_data["engine_load"],
        structured_data["throttle_pos"],
        structured_data["ambient_temp"],
        structured_data["latitude"],
        structured_data["longitude"],
        structured_data["altitude"],
        structured_data["gps_speed"],
        json.dumps(raw_pids)
    )

    # 5. Log de Ingestão
    await db.execute(
        """
        INSERT INTO ingestao_log (cliente_id, device_id, pids_recebidos, ip_origem, aceito)
        VALUES ($1, $2, $3, $4::inet, TRUE)
        """,
        cliente_id, device_id, len(params) - 4, client_ip
    )

    return True, "OK!"
