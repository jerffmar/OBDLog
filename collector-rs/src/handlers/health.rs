use axum::{extract::State, response::IntoResponse, Json};
use chrono::{DateTime, Utc};
use serde_json::json;
use sqlx::{PgPool, Row};
use std::time::Instant;

pub async fn health_handler(State(pool): State<PgPool>) -> impl IntoResponse {
    let t0 = Instant::now();

    match sqlx::query("SELECT NOW() as db_time, current_database() as db_name")
        .fetch_one(&pool)
        .await
    {
        Ok(row) => {
            let latency_ms = t0.elapsed().as_secs_f64() * 1000.0;
            let db_time: Option<DateTime<Utc>> = row.try_get("db_time").ok();
            let db_name: String = row.try_get("db_name").unwrap_or_default();

            Json(json!({
                "status": "healthy",
                "engine": "Rust (Axum + Tokio + sqlx)",
                "database": "connected",
                "db_name": db_name,
                "db_time": db_time.map(|t| t.to_rfc3339()),
                "db_latency_ms": (latency_ms * 100.0).round() / 100.0,
                "version": "0.1.0"
            }))
        }
        Err(e) => Json(json!({
            "status": "degraded",
            "engine": "Rust (Axum + Tokio + sqlx)",
            "database": "error",
            "error": e.to_string(),
            "version": "0.1.0"
        })),
    }
}
