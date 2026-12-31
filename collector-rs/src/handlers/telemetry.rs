use axum::{
    extract::{Path, Query, State},
    http::StatusCode,
    Json,
};
use chrono::{DateTime, Duration, Utc};
use serde::Deserialize;
use sqlx::PgPool;
use tracing::error;

use crate::models::{ResumoViagem, TelemetriaPonto, VeiculoStatus};

#[derive(Deserialize, Default)]
pub struct VeiculosFilterQuery {
    pub email: Option<String>,
    pub device_id: Option<String>,
}

pub async fn listar_veiculos(
    State(pool): State<PgPool>,
    Query(filter): Query<VeiculosFilterQuery>,
) -> Result<Json<Vec<VeiculoStatus>>, StatusCode> {
    let rows = if let Some(ref email) = filter.email {
        if let Some(ref dev_id) = filter.device_id {
            sqlx::query_as::<_, VeiculoStatus>(
                r#"
                SELECT
                    device_id,
                    cliente_email,
                    veiculo_apelido,
                    placa,
                    modelo,
                    ultimo_contato,
                    rpm,
                    speed,
                    coolant_temp,
                    voltage,
                    fuel_level,
                    latitude,
                    longitude
                FROM vw_ultimos_dados
                WHERE LOWER(cliente_email) = LOWER($1) AND device_id = $2
                "#
            )
            .bind(email)
            .bind(dev_id)
            .fetch_all(&pool)
            .await
        } else {
            sqlx::query_as::<_, VeiculoStatus>(
                r#"
                SELECT
                    device_id,
                    cliente_email,
                    veiculo_apelido,
                    placa,
                    modelo,
                    ultimo_contato,
                    rpm,
                    speed,
                    coolant_temp,
                    voltage,
                    fuel_level,
                    latitude,
                    longitude
                FROM vw_ultimos_dados
                WHERE LOWER(cliente_email) = LOWER($1)
                "#
            )
            .bind(email)
            .fetch_all(&pool)
            .await
        }
    } else {
        sqlx::query_as::<_, VeiculoStatus>(
            r#"
            SELECT
                device_id,
                cliente_email,
                veiculo_apelido,
                placa,
                modelo,
                ultimo_contato,
                rpm,
                speed,
                coolant_temp,
                voltage,
                fuel_level,
                latitude,
                longitude
            FROM vw_ultimos_dados
            "#
        )
        .fetch_all(&pool)
        .await
    }
    .map_err(|e| {
        error!("Erro ao listar veículos: {e}");
        StatusCode::INTERNAL_SERVER_ERROR
    })?;

    Ok(Json(rows))
}

pub async fn ultimo_status(
    State(pool): State<PgPool>,
    Path(device_id): Path<String>,
) -> Result<Json<VeiculoStatus>, StatusCode> {
    let row = sqlx::query_as::<_, VeiculoStatus>(
        r#"
        SELECT
            v.device_id,
            v.cliente_email,
            v.veiculo_apelido,
            v.placa,
            v.modelo,
            v.ultimo_contato,
            v.rpm,
            v.speed,
            v.coolant_temp,
            v.voltage,
            v.fuel_level,
            v.latitude,
            v.longitude,
            t.intake_temp,
            t.ambient_temp,
            t.fuel_rate,
            t.engine_load,
            t.throttle_pos,
            t.raw_pids
        FROM vw_ultimos_dados v
        LEFT JOIN LATERAL (
            SELECT intake_temp, ambient_temp, fuel_rate, engine_load, throttle_pos, raw_pids
            FROM obd_telemetria
            WHERE device_id = v.device_id
            ORDER BY timestamp DESC
            LIMIT 1
        ) t ON TRUE
        WHERE v.device_id = $1
        "#
    )
    .bind(device_id)
    .fetch_optional(&pool)
    .await
    .map_err(|e| {
        error!("Erro ao buscar status: {e}");
        StatusCode::INTERNAL_SERVER_ERROR
    })?;

    match row {
        Some(s) => Ok(Json(s)),
        None => Err(StatusCode::NOT_FOUND),
    }
}

#[derive(Deserialize)]
pub struct HistoricoQuery {
    pub minutos: Option<i64>,
    pub limit: Option<i64>,
}

pub async fn historico_telemetria(
    State(pool): State<PgPool>,
    Path(device_id): Path<String>,
    Query(query): Query<HistoricoQuery>,
) -> Result<Json<Vec<TelemetriaPonto>>, StatusCode> {
    let minutos = query.minutos.unwrap_or(60).clamp(1, 1440);
    let limit = query.limit.unwrap_or(2000).clamp(1, 100_000);
    let since = Utc::now() - Duration::minutes(minutos);

    let rows = sqlx::query_as::<_, TelemetriaPonto>(
        r#"
        SELECT
            timestamp,
            rpm,
            speed,
            coolant_temp,
            intake_temp,
            ambient_temp,
            voltage,
            fuel_level,
            fuel_rate,
            engine_load,
            throttle_pos,
            raw_pids,
            latitude,
            longitude
        FROM obd_telemetria
        WHERE device_id = $1 AND timestamp >= $2
        ORDER BY timestamp ASC
        LIMIT $3
        "#
    )
    .bind(device_id)
    .bind(since)
    .bind(limit)
    .fetch_all(&pool)
    .await
    .map_err(|e| {
        error!("Erro ao buscar histórico: {e}");
        StatusCode::INTERNAL_SERVER_ERROR
    })?;

    Ok(Json(rows))
}

pub async fn listar_viagens(
    State(pool): State<PgPool>,
    Path(device_id): Path<String>,
) -> Result<Json<Vec<ResumoViagem>>, StatusCode> {
    let rows = sqlx::query_as::<_, ResumoViagem>(
        r#"
        SELECT
            session_id,
            device_id,
            cliente_id,
            inicio_viagem,
            fim_viagem,
            duracao_minutos,
            total_amostras,
            vel_media_kmh,
            vel_max_kmh,
            rpm_medio,
            rpm_maximo,
            temp_max_celsius
        FROM vw_resumo_viagens
        WHERE device_id = $1
        ORDER BY inicio_viagem DESC
        LIMIT 50
        "#
    )
    .bind(device_id)
    .fetch_all(&pool)
    .await
    .map_err(|e| {
        error!("Erro ao listar viagens: {e}");
        StatusCode::INTERNAL_SERVER_ERROR
    })?;

    Ok(Json(rows))
}

#[derive(Deserialize)]
pub struct RotaQuery {
    pub session_id: Option<String>,
    pub limit: Option<i64>,
}

pub async fn obter_rota_gps(
    State(pool): State<PgPool>,
    Path(device_id): Path<String>,
    Query(query): Query<RotaQuery>,
) -> Result<Json<Vec<TelemetriaPonto>>, StatusCode> {
    let limit = query.limit.unwrap_or(100_000).clamp(1, 250_000);

    let rows = if let Some(ref sess) = query.session_id {
        // Busca intervalo da viagem consolidada na view
        let trip_range = sqlx::query_as::<_, (DateTime<Utc>, DateTime<Utc>)>(
            "SELECT inicio_viagem, fim_viagem FROM vw_resumo_viagens WHERE device_id = $1 AND session_id = $2 LIMIT 1"
        )
        .bind(&device_id)
        .bind(sess)
        .fetch_optional(&pool)
        .await
        .map_err(|e| {
            error!("Erro ao buscar limites da viagem: {e}");
            StatusCode::INTERNAL_SERVER_ERROR
        })?;

        if let Some((inicio, fim)) = trip_range {
            sqlx::query_as::<_, TelemetriaPonto>(
                r#"
                WITH base AS (
                    SELECT
                        timestamp, rpm, speed, coolant_temp, voltage, fuel_level,
                        fuel_rate, engine_load, throttle_pos, latitude, longitude,
                        ROW_NUMBER() OVER (ORDER BY timestamp ASC) AS rn,
                        COUNT(*) OVER () AS total
                    FROM obd_telemetria
                    WHERE device_id = $1
                      AND timestamp >= $2
                      AND timestamp <= $3
                      AND latitude IS NOT NULL
                      AND longitude IS NOT NULL
                )
                SELECT
                    timestamp, rpm, speed, coolant_temp, voltage, fuel_level,
                    fuel_rate, engine_load, throttle_pos, latitude, longitude
                FROM base
                WHERE MOD(rn - 1, GREATEST(1, CEIL(total::double precision / $4::double precision)::bigint)) = 0
                ORDER BY timestamp ASC
                LIMIT $4
                "#
            )
            .bind(&device_id)
            .bind(inicio)
            .bind(fim)
            .bind(limit)
            .fetch_all(&pool)
            .await
        } else {
            sqlx::query_as::<_, TelemetriaPonto>(
                r#"
                WITH base AS (
                    SELECT
                        timestamp, rpm, speed, coolant_temp, voltage, fuel_level,
                        fuel_rate, engine_load, throttle_pos, latitude, longitude,
                        ROW_NUMBER() OVER (ORDER BY timestamp ASC) AS rn,
                        COUNT(*) OVER () AS total
                    FROM obd_telemetria
                    WHERE device_id = $1 AND session_id = $2 AND latitude IS NOT NULL AND longitude IS NOT NULL
                )
                SELECT
                    timestamp, rpm, speed, coolant_temp, voltage, fuel_level,
                    fuel_rate, engine_load, throttle_pos, latitude, longitude
                FROM base
                WHERE MOD(rn - 1, GREATEST(1, CEIL(total::double precision / $3::double precision)::bigint)) = 0
                ORDER BY timestamp ASC
                LIMIT $3
                "#
            )
            .bind(&device_id)
            .bind(sess)
            .bind(limit)
            .fetch_all(&pool)
            .await
        }
    } else {
        sqlx::query_as::<_, TelemetriaPonto>(
            r#"
            WITH base AS (
                SELECT
                    timestamp, rpm, speed, coolant_temp, voltage, fuel_level,
                    fuel_rate, engine_load, throttle_pos, latitude, longitude,
                    ROW_NUMBER() OVER (ORDER BY timestamp ASC) AS rn,
                    COUNT(*) OVER () AS total
                FROM obd_telemetria
                WHERE device_id = $1 AND latitude IS NOT NULL AND longitude IS NOT NULL
            )
            SELECT
                timestamp, rpm, speed, coolant_temp, voltage, fuel_level,
                fuel_rate, engine_load, throttle_pos, latitude, longitude
            FROM base
            WHERE MOD(rn - 1, GREATEST(1, CEIL(total::double precision / $2::double precision)::bigint)) = 0
            ORDER BY timestamp ASC
            LIMIT $2
            "#
        )
        .bind(&device_id)
        .bind(limit)
        .fetch_all(&pool)
        .await
    }
    .map_err(|e| {
        error!("Erro ao obter rota GPS: {e}");
        StatusCode::INTERNAL_SERVER_ERROR
    })?;

    Ok(Json(rows))
}

#[derive(Deserialize)]
pub struct AmostrasViagemQuery {
    pub limit: Option<i64>,
}

pub async fn obter_amostras_viagem(
    State(pool): State<PgPool>,
    Path((device_id, session_id)): Path<(String, String)>,
    Query(query): Query<AmostrasViagemQuery>,
) -> Result<Json<Vec<TelemetriaPonto>>, StatusCode> {
    let limit = query.limit.unwrap_or(5000).clamp(10, 100_000);

    let trip_range = sqlx::query_as::<_, (DateTime<Utc>, DateTime<Utc>)>(
        "SELECT inicio_viagem, fim_viagem FROM vw_resumo_viagens WHERE device_id = $1 AND session_id = $2 LIMIT 1",
    )
    .bind(&device_id)
    .bind(&session_id)
    .fetch_optional(&pool)
    .await
    .map_err(|e| {
        error!("Erro ao buscar limites da viagem para replay: {e}");
        StatusCode::INTERNAL_SERVER_ERROR
    })?;

    let rows = if let Some((inicio, fim)) = trip_range {
        sqlx::query_as::<_, TelemetriaPonto>(
            r#"
            WITH base AS (
                SELECT
                    timestamp, rpm, speed, coolant_temp, intake_temp, ambient_temp,
                    voltage, fuel_level, fuel_rate, engine_load, throttle_pos,
                    raw_pids, latitude, longitude,
                    ROW_NUMBER() OVER (ORDER BY timestamp ASC) AS rn,
                    COUNT(*) OVER () AS total
                FROM obd_telemetria
                WHERE device_id = $1 AND timestamp >= $2 AND timestamp <= $3
            )
            SELECT
                timestamp, rpm, speed, coolant_temp, intake_temp, ambient_temp,
                voltage, fuel_level, fuel_rate, engine_load, throttle_pos,
                raw_pids, latitude, longitude
            FROM base
            WHERE MOD(rn - 1, GREATEST(1, CEIL(total::double precision / $4::double precision)::bigint)) = 0
            ORDER BY timestamp ASC
            LIMIT $4
            "#,
        )
        .bind(&device_id)
        .bind(inicio)
        .bind(fim)
        .bind(limit)
        .fetch_all(&pool)
        .await
    } else {
        sqlx::query_as::<_, TelemetriaPonto>(
            r#"
            WITH base AS (
                SELECT
                    timestamp, rpm, speed, coolant_temp, intake_temp, ambient_temp,
                    voltage, fuel_level, fuel_rate, engine_load, throttle_pos,
                    raw_pids, latitude, longitude,
                    ROW_NUMBER() OVER (ORDER BY timestamp ASC) AS rn,
                    COUNT(*) OVER () AS total
                FROM obd_telemetria
                WHERE device_id = $1 AND session_id = $2
            )
            SELECT
                timestamp, rpm, speed, coolant_temp, intake_temp, ambient_temp,
                voltage, fuel_level, fuel_rate, engine_load, throttle_pos,
                raw_pids, latitude, longitude
            FROM base
            WHERE MOD(rn - 1, GREATEST(1, CEIL(total::double precision / $3::double precision)::bigint)) = 0
            ORDER BY timestamp ASC
            LIMIT $3
            "#,
        )
        .bind(&device_id)
        .bind(&session_id)
        .bind(limit)
        .fetch_all(&pool)
        .await
    }
    .map_err(|e| {
        error!("Erro ao obter amostras da viagem: {e}");
        StatusCode::INTERNAL_SERVER_ERROR
    })?;

    Ok(Json(rows))
}
