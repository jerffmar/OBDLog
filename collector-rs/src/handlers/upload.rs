use axum::{
    extract::{ConnectInfo, Query, State},
    response::IntoResponse,
};
use sqlx::{PgPool, Row};
use std::collections::HashMap;
use std::net::SocketAddr;
use tracing::{error, warn};

use crate::services::parser::parse_torque_query;

pub async fn upload_handler(
    State(pool): State<PgPool>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    Query(params): Query<HashMap<String, String>>,
) -> impl IntoResponse {
    let parsed = match parse_torque_query(&params) {
        Some(p) => p,
        None => {
            warn!("Upload Torque Pro ignorado: parâmetros 'eml' ou 'id' ausentes.");
            return "OK!";
        }
    };

    let client_ip = addr.ip().to_string();

    // 1. Auto-registrar ou buscar cliente
    let cliente_res = sqlx::query(
        r#"
        INSERT INTO clientes (email, status)
        VALUES ($1, 'pendente')
        ON CONFLICT (email) DO UPDATE SET email = EXCLUDED.email
        RETURNING id
        "#
    )
    .bind(&parsed.email)
    .fetch_one(&pool)
    .await;

    let cliente_id: i32 = match cliente_res {
        Ok(row) => row.try_get("id").unwrap_or(1),
        Err(e) => {
            error!("Erro ao consultar/inserir cliente: {e}");
            return "OK!";
        }
    };

    // 2. Auto-registrar dispositivo
    let _ = sqlx::query(
        r#"
        INSERT INTO dispositivos (cliente_id, device_id)
        VALUES ($1, $2)
        ON CONFLICT (cliente_id, device_id) DO NOTHING
        "#
    )
    .bind(cliente_id)
    .bind(&parsed.device_id)
    .execute(&pool)
    .await;

    // 3. Inserir telemetria no PostgreSQL
    let count_pids = params.len() as i32 - 4;
    let insert_res = sqlx::query(
        r#"
        INSERT INTO obd_telemetria (
            cliente_id, device_id, session_id, timestamp,
            rpm, speed, coolant_temp, intake_temp, voltage,
            fuel_level, fuel_rate, engine_load, throttle_pos, ambient_temp,
            latitude, longitude, raw_pids
        ) VALUES (
            $1, $2, $3, $4,
            $5, $6, $7, $8, $9,
            $10, $11, $12, $13, $14,
            $15, $16, $17
        )
        "#
    )
    .bind(cliente_id)
    .bind(&parsed.device_id)
    .bind(&parsed.session_id)
    .bind(parsed.timestamp)
    .bind(parsed.rpm)
    .bind(parsed.speed)
    .bind(parsed.coolant_temp)
    .bind(parsed.intake_temp)
    .bind(parsed.voltage)
    .bind(parsed.fuel_level)
    .bind(parsed.fuel_rate)
    .bind(parsed.engine_load)
    .bind(parsed.throttle_pos)
    .bind(parsed.ambient_temp)
    .bind(parsed.latitude)
    .bind(parsed.longitude)
    .bind(&parsed.raw_pids)
    .execute(&pool)
    .await;

    if let Err(e) = insert_res {
        error!("Erro ao inserir telemetria: {e}");
    }

    // 4. Inserir log de auditoria
    let _ = sqlx::query(
        r#"
        INSERT INTO ingestao_log (cliente_id, device_id, pids_recebidos, ip_origem, aceito)
        VALUES ($1, $2, $3, $4::inet, TRUE)
        "#
    )
    .bind(cliente_id)
    .bind(&parsed.device_id)
    .bind(count_pids)
    .bind(client_ip)
    .execute(&pool)
    .await;

    "OK!"
}
