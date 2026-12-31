use axum::{
    extract::{Path, Query, State},
    http::{header, HeaderMap, StatusCode},
    response::IntoResponse,
    Json,
};
use serde::Deserialize;
use serde_json::{json, Value};
use sqlx::{PgPool, Row};
use std::path::PathBuf;
use tracing::error;

#[derive(Debug, Deserialize)]
pub struct AuthQuery {
    pub email: Option<String>,
    pub device_id: Option<String>,
}

fn peers_dir() -> PathBuf {
    std::env::var("WIREGUARD_PEERS_DIR")
        .map(PathBuf::from)
        .unwrap_or_else(|_| PathBuf::from("/opt/obdlog-collector/wg-peers"))
}

pub fn resolve_peer_name(raw: &str) -> Result<&'static str, &'static str> {
    match raw.trim().to_ascii_lowercase().as_str() {
        "headunit" => Ok("headunit"),
        "workstation" => Ok("workstation"),
        _ => Err("peer inválido (use 'headunit' ou 'workstation')"),
    }
}

async fn resolve_cliente_id(
    pool: &PgPool,
    headers: &HeaderMap,
    email_opt: Option<&str>,
    device_opt: Option<&str>,
) -> Result<i32, (StatusCode, Json<Value>)> {
    if let Some(auth_val) = headers.get("authorization").and_then(|v| v.to_str().ok()) {
        let token = auth_val.trim().strip_prefix("Bearer ").unwrap_or(auth_val.trim());
        if let Some(rest) = token.strip_prefix("tk_") {
            if let Some(id_str) = rest.split('_').next() {
                if let Ok(cid) = id_str.parse::<i32>() {
                    let exists = sqlx::query("SELECT id FROM clientes WHERE id = $1 LIMIT 1")
                        .bind(cid)
                        .fetch_optional(pool)
                        .await
                        .ok()
                        .flatten();
                    if exists.is_some() {
                        return Ok(cid);
                    }
                }
            }
        }
    }

    let hdr_email = headers.get("x-client-email").and_then(|v| v.to_str().ok());
    let hdr_dev = headers.get("x-device-id").and_then(|v| v.to_str().ok());
    let email = email_opt.or(hdr_email).map(|s| s.trim().to_lowercase()).unwrap_or_default();
    let device = device_opt.or(hdr_dev).map(|s| s.trim().to_string()).unwrap_or_default();

    if !email.is_empty() && !device.is_empty() {
        let row = sqlx::query(
            r#"
            SELECT c.id
            FROM clientes c
            JOIN dispositivos d ON d.cliente_id = c.id
            WHERE LOWER(c.email) = $1 AND d.device_id = $2
            LIMIT 1
            "#,
        )
        .bind(&email)
        .bind(&device)
        .fetch_optional(pool)
        .await
        .map_err(|e| {
            error!("Erro ao autenticar wireguard: {e}");
            (StatusCode::INTERNAL_SERVER_ERROR, Json(json!({ "error": "db_error" })))
        })?;
        if let Some(r) = row {
            return Ok(r.get::<i32, _>("id"));
        }
    }

    if !email.is_empty() {
        let row = sqlx::query("SELECT id FROM clientes WHERE LOWER(email) = $1 LIMIT 1")
            .bind(&email)
            .fetch_optional(pool)
            .await
            .map_err(|e| {
                error!("Erro ao buscar cliente para wireguard: {e}");
                (StatusCode::INTERNAL_SERVER_ERROR, Json(json!({ "error": "db_error" })))
            })?;
        if let Some(r) = row {
            return Ok(r.get::<i32, _>("id"));
        }
    }

    Err((
        StatusCode::UNAUTHORIZED,
        Json(json!({ "error": "unauthorized" })),
    ))
}

pub async fn wireguard_status(
    State(pool): State<PgPool>,
    headers: HeaderMap,
    Query(auth): Query<AuthQuery>,
) -> impl IntoResponse {
    if let Err(resp) = resolve_cliente_id(&pool, &headers, auth.email.as_deref(), auth.device_id.as_deref()).await {
        return resp.into_response();
    }

    let dir = peers_dir();
    let hu_conf = dir.join("peer_headunit.conf").exists();
    let hu_qr = dir.join("peer_headunit.png").exists();
    let ws_conf = dir.join("peer_workstation.conf").exists();
    let ws_qr = dir.join("peer_workstation.png").exists();

    (
        StatusCode::OK,
        Json(json!({
            "endpoint": "node0.jerffmar.com:51820",
            "subnet": "10.88.0.0/24",
            "peers": [
                {
                    "id": "headunit",
                    "label": "Central Android",
                    "address": "10.88.0.2/32",
                    "ready": hu_conf,
                    "has_qr": hu_qr
                },
                {
                    "id": "workstation",
                    "label": "Computador (PC)",
                    "address": "10.88.0.3/32",
                    "ready": ws_conf,
                    "has_qr": ws_qr
                }
            ]
        })),
    )
        .into_response()
}

pub async fn get_peer_conf(
    State(pool): State<PgPool>,
    headers: HeaderMap,
    Path(peer_raw): Path<String>,
    Query(auth): Query<AuthQuery>,
) -> impl IntoResponse {
    if let Err(resp) = resolve_cliente_id(&pool, &headers, auth.email.as_deref(), auth.device_id.as_deref()).await {
        return resp.into_response();
    }

    let peer = match resolve_peer_name(&peer_raw) {
        Ok(p) => p,
        Err(msg) => return (StatusCode::BAD_REQUEST, Json(json!({ "error": "invalid_peer", "message": msg }))).into_response(),
    };

    let path = peers_dir().join(format!("peer_{peer}.conf"));
    match tokio::fs::read(&path).await {
        Ok(bytes) => (
            StatusCode::OK,
            [
                (header::CONTENT_TYPE, "text/plain; charset=utf-8".to_string()),
                (header::CACHE_CONTROL, "no-store".to_string()),
                (header::CONTENT_DISPOSITION, format!("attachment; filename=\"peer_{peer}.conf\"")),
            ],
            bytes,
        )
            .into_response(),
        Err(e) => {
            error!("Erro ao ler {}: {e}", path.display());
            (StatusCode::NOT_FOUND, Json(json!({ "error": "not_found" }))).into_response()
        }
    }
}

pub async fn get_peer_qr(
    State(pool): State<PgPool>,
    headers: HeaderMap,
    Path(peer_raw): Path<String>,
    Query(auth): Query<AuthQuery>,
) -> impl IntoResponse {
    if let Err(resp) = resolve_cliente_id(&pool, &headers, auth.email.as_deref(), auth.device_id.as_deref()).await {
        return resp.into_response();
    }

    let peer = match resolve_peer_name(&peer_raw) {
        Ok(p) => p,
        Err(msg) => return (StatusCode::BAD_REQUEST, Json(json!({ "error": "invalid_peer", "message": msg }))).into_response(),
    };

    let path = peers_dir().join(format!("peer_{peer}.png"));
    match tokio::fs::read(&path).await {
        Ok(bytes) => (
            StatusCode::OK,
            [
                (header::CONTENT_TYPE, "image/png".to_string()),
                (header::CACHE_CONTROL, "no-store".to_string()),
            ],
            bytes,
        )
            .into_response(),
        Err(e) => {
            error!("Erro ao ler {}: {e}", path.display());
            (StatusCode::NOT_FOUND, Json(json!({ "error": "not_found" }))).into_response()
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn validates_peer_whitelist() {
        assert_eq!(resolve_peer_name("headunit").unwrap(), "headunit");
        assert_eq!(resolve_peer_name("WORKSTATION").unwrap(), "workstation");
        assert!(resolve_peer_name("../server").is_err());
        assert!(resolve_peer_name("").is_err());
    }
}
