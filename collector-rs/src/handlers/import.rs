use axum::{
    extract::State,
    http::StatusCode,
    response::IntoResponse,
    Json,
};
use chrono::{DateTime, Utc};
use serde::{Deserialize, Serialize};
use sqlx::PgPool;
use tracing::{error, info};

#[derive(Deserialize, Debug)]
pub struct BatchImportRequest {
    pub device_id: String,
    pub records: Vec<ImportRecord>,
}

#[derive(Deserialize, Debug)]
pub struct ImportRecord {
    pub timestamp: String,
    pub latitude: Option<f64>,
    pub longitude: Option<f64>,
    pub speed: Option<f64>,
    pub rpm: Option<f64>,
    pub coolant_temp: Option<f64>,
    pub voltage: Option<f64>,
    pub fuel_level: Option<f64>,
    pub engine_load: Option<f64>,
    pub throttle_pos: Option<f64>,
    pub source: Option<String>,
}

#[derive(Serialize)]
pub struct BatchImportResponse {
    pub inserted: usize,
    pub skipped: usize,
    pub total: usize,
}

pub async fn import_batch_handler(
    State(pool): State<PgPool>,
    Json(body): Json<BatchImportRequest>,
) -> impl IntoResponse {
    if body.records.is_empty() {
        return (StatusCode::BAD_REQUEST, Json(serde_json::json!({"error": "No records provided"}))).into_response();
    }

    // Look up client from device_id
    let cliente_row = sqlx::query(
        "SELECT cliente_id FROM dispositivos WHERE device_id = $1 LIMIT 1"
    )
    .bind(&body.device_id)
    .fetch_optional(&pool)
    .await;

    let cliente_id: i32 = match cliente_row {
        Ok(Some(row)) => {
            use sqlx::Row;
            row.try_get("cliente_id").unwrap_or(1)
        }
        _ => {
            // Auto-create
            let res = sqlx::query(
                "INSERT INTO clientes (email, status) VALUES ($1, 'importado') ON CONFLICT (email) DO UPDATE SET email = EXCLUDED.email RETURNING id"
            )
            .bind(format!("imported_{}", &body.device_id))
            .fetch_one(&pool)
            .await;
            match res {
                Ok(r) => { use sqlx::Row; r.try_get("id").unwrap_or(1) }
                Err(_) => 1,
            }
        }
    };

    // Ensure device is registered
    let _ = sqlx::query(
        "INSERT INTO dispositivos (cliente_id, device_id) VALUES ($1, $2) ON CONFLICT DO NOTHING"
    )
    .bind(cliente_id)
    .bind(&body.device_id)
    .execute(&pool)
    .await;

    let mut inserted = 0usize;
    let mut skipped = 0usize;
    let total = body.records.len();

    for rec in &body.records {
        let ts = match rec.timestamp.parse::<DateTime<Utc>>() {
            Ok(t) => t,
            Err(_) => { skipped += 1; continue; }
        };

        // Generate session_id from date
        let session_id = format!(
            "{}-{}-imp",
            &body.device_id,
            ts.format("%Y%m%d")
        );

        let res = sqlx::query(
            r#"
            INSERT INTO obd_telemetria (
                cliente_id, device_id, session_id, timestamp,
                rpm, speed, coolant_temp, voltage,
                fuel_level, engine_load, throttle_pos,
                latitude, longitude, raw_pids
            ) VALUES (
                $1, $2, $3, $4,
                $5, $6, $7, $8,
                $9, $10, $11,
                $12, $13, $14
            )
            ON CONFLICT DO NOTHING
            "#
        )
        .bind(cliente_id)
        .bind(&body.device_id)
        .bind(&session_id)
        .bind(ts)
        .bind(rec.rpm)
        .bind(rec.speed)
        .bind(rec.coolant_temp)
        .bind(rec.voltage)
        .bind(rec.fuel_level)
        .bind(rec.engine_load)
        .bind(rec.throttle_pos)
        .bind(rec.latitude)
        .bind(rec.longitude)
        .bind(rec.source.as_deref().unwrap_or("file_import"))
        .execute(&pool)
        .await;

        match res {
            Ok(r) if r.rows_affected() > 0 => inserted += 1,
            Ok(_) => skipped += 1,
            Err(e) => { error!("Import insert error: {e}"); skipped += 1; }
        }
    }

    info!(
        "Batch import: device={} total={} inserted={} skipped={}",
        body.device_id, total, inserted, skipped
    );

    (StatusCode::OK, Json(BatchImportResponse { inserted, skipped, total })).into_response()
}
