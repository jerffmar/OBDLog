use axum::{
    extract::{Path, Query, State},
    http::{HeaderMap, StatusCode},
    response::IntoResponse,
    Json,
};
use chrono::{DateTime, Utc};
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use sqlx::{PgPool, Row};
use tracing::{error, info};

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct GeofenceRecord {
    pub id: String,
    pub cliente_id: i32,
    pub kind: String,
    pub name: String,
    pub data_json: Value,
    pub created_at: DateTime<Utc>,
    pub updated_at: DateTime<Utc>,
}

#[derive(Debug, Deserialize)]
pub struct AuthQuery {
    pub email: Option<String>,
    pub device_id: Option<String>,
}

#[derive(Debug, Deserialize)]
pub struct UpsertGeofenceRequest {
    pub kind: String,
    pub name: String,
    pub data_json: Value,
    pub email: Option<String>,
    pub device_id: Option<String>,
}

pub async fn init_geofences_schema(pool: &PgPool) -> anyhow::Result<()> {
    sqlx::query(
        r#"
        CREATE TABLE IF NOT EXISTS user_map_geofences (
            id          UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
            cliente_id  INTEGER NOT NULL REFERENCES clientes(id) ON DELETE CASCADE,
            kind        VARCHAR(16) NOT NULL,
            name        VARCHAR(120) NOT NULL,
            data_json   JSONB NOT NULL,
            created_at  TIMESTAMPTZ NOT NULL DEFAULT NOW(),
            updated_at  TIMESTAMPTZ NOT NULL DEFAULT NOW()
        )
        "#,
    )
    .execute(pool)
    .await?;

    sqlx::query(
        r#"
        CREATE INDEX IF NOT EXISTS idx_map_geofences_cliente
            ON user_map_geofences (cliente_id, updated_at DESC)
        "#,
    )
    .execute(pool)
    .await?;

    info!("Schema user_map_geofences verificado/inicializado.");
    Ok(())
}

pub fn validate_geofence_kind(kind: &str) -> Result<&'static str, String> {
    match kind.trim().to_ascii_lowercase().as_str() {
        "place" => Ok("place"),
        "area" => Ok("area"),
        other => Err(format!("kind inválido: '{}' (use 'place' ou 'area')", other)),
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
            error!("Erro ao autenticar geofence: {e}");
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
                error!("Erro ao buscar cliente para geofence: {e}");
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

fn map_row(r: sqlx::postgres::PgRow) -> GeofenceRecord {
    GeofenceRecord {
        id: r.get("id"),
        cliente_id: r.get("cliente_id"),
        kind: r.get("kind"),
        name: r.get("name"),
        data_json: r.get("data_json"),
        created_at: r.get("created_at"),
        updated_at: r.get("updated_at"),
    }
}

pub async fn list_geofences(
    State(pool): State<PgPool>,
    headers: HeaderMap,
    Query(auth): Query<AuthQuery>,
) -> impl IntoResponse {
    let cliente_id = match resolve_cliente_id(&pool, &headers, auth.email.as_deref(), auth.device_id.as_deref()).await {
        Ok(id) => id,
        Err(resp) => return resp.into_response(),
    };

    let rows = sqlx::query(
        r#"SELECT id::text AS id, cliente_id, kind, name, data_json, created_at, updated_at
           FROM user_map_geofences
           WHERE cliente_id = $1
           ORDER BY created_at ASC"#,
    )
    .bind(cliente_id)
    .fetch_all(&pool)
    .await;

    match rows {
        Ok(list) => {
            let items: Vec<GeofenceRecord> = list.into_iter().map(map_row).collect();
            (StatusCode::OK, Json(json!({ "items": items }))).into_response()
        }
        Err(e) => {
            error!("Erro ao listar geofences: {e}");
            (StatusCode::INTERNAL_SERVER_ERROR, Json(json!({ "error": "db_error" }))).into_response()
        }
    }
}

pub async fn create_geofence(
    State(pool): State<PgPool>,
    headers: HeaderMap,
    Json(payload): Json<UpsertGeofenceRequest>,
) -> impl IntoResponse {
    let cliente_id = match resolve_cliente_id(&pool, &headers, payload.email.as_deref(), payload.device_id.as_deref()).await {
        Ok(id) => id,
        Err(resp) => return resp.into_response(),
    };

    let kind = match validate_geofence_kind(&payload.kind) {
        Ok(k) => k,
        Err(msg) => return (StatusCode::BAD_REQUEST, Json(json!({ "error": "invalid_kind", "message": msg }))).into_response(),
    };
    let name = payload.name.trim();
    if name.is_empty() || name.len() > 120 {
        return (StatusCode::BAD_REQUEST, Json(json!({ "error": "invalid_name" }))).into_response();
    }

    let row = sqlx::query(
        r#"INSERT INTO user_map_geofences (cliente_id, kind, name, data_json)
           VALUES ($1, $2, $3, $4)
           RETURNING id::text AS id, cliente_id, kind, name, data_json, created_at, updated_at"#,
    )
    .bind(cliente_id)
    .bind(kind)
    .bind(name)
    .bind(&payload.data_json)
    .fetch_one(&pool)
    .await;

    match row {
        Ok(r) => (StatusCode::CREATED, Json(map_row(r))).into_response(),
        Err(e) => {
            error!("Erro ao criar geofence: {e}");
            (StatusCode::INTERNAL_SERVER_ERROR, Json(json!({ "error": "db_error" }))).into_response()
        }
    }
}

pub async fn update_geofence(
    State(pool): State<PgPool>,
    headers: HeaderMap,
    Path(id_str): Path<String>,
    Json(payload): Json<UpsertGeofenceRequest>,
) -> impl IntoResponse {
    let cliente_id = match resolve_cliente_id(&pool, &headers, payload.email.as_deref(), payload.device_id.as_deref()).await {
        Ok(id) => id,
        Err(resp) => return resp.into_response(),
    };

    let kind = match validate_geofence_kind(&payload.kind) {
        Ok(k) => k,
        Err(msg) => return (StatusCode::BAD_REQUEST, Json(json!({ "error": "invalid_kind", "message": msg }))).into_response(),
    };
    let name = payload.name.trim();
    if name.is_empty() || name.len() > 120 {
        return (StatusCode::BAD_REQUEST, Json(json!({ "error": "invalid_name" }))).into_response();
    }

    let row = sqlx::query(
        r#"UPDATE user_map_geofences
           SET kind = $1, name = $2, data_json = $3, updated_at = NOW()
           WHERE id = $4::uuid AND cliente_id = $5
           RETURNING id::text AS id, cliente_id, kind, name, data_json, created_at, updated_at"#,
    )
    .bind(kind)
    .bind(name)
    .bind(&payload.data_json)
    .bind(&id_str)
    .bind(cliente_id)
    .fetch_optional(&pool)
    .await;

    match row {
        Ok(Some(r)) => (StatusCode::OK, Json(map_row(r))).into_response(),
        Ok(None) => (StatusCode::NOT_FOUND, Json(json!({ "error": "not_found" }))).into_response(),
        Err(e) => {
            error!("Erro ao atualizar geofence {id_str}: {e}");
            (StatusCode::INTERNAL_SERVER_ERROR, Json(json!({ "error": "db_error" }))).into_response()
        }
    }
}

pub async fn delete_geofence(
    State(pool): State<PgPool>,
    headers: HeaderMap,
    Path(id_str): Path<String>,
    Query(auth): Query<AuthQuery>,
) -> impl IntoResponse {
    let cliente_id = match resolve_cliente_id(&pool, &headers, auth.email.as_deref(), auth.device_id.as_deref()).await {
        Ok(id) => id,
        Err(resp) => return resp.into_response(),
    };

    let res = sqlx::query("DELETE FROM user_map_geofences WHERE id = $1::uuid AND cliente_id = $2")
        .bind(&id_str)
        .bind(cliente_id)
        .execute(&pool)
        .await;

    match res {
        Ok(done) if done.rows_affected() > 0 => {
            (StatusCode::OK, Json(json!({ "deleted": true, "id": id_str }))).into_response()
        }
        Ok(_) => (StatusCode::NOT_FOUND, Json(json!({ "error": "not_found" }))).into_response(),
        Err(e) => {
            error!("Erro ao excluir geofence {id_str}: {e}");
            (StatusCode::INTERNAL_SERVER_ERROR, Json(json!({ "error": "db_error" }))).into_response()
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn validates_geofence_kinds() {
        assert_eq!(validate_geofence_kind("place").unwrap(), "place");
        assert_eq!(validate_geofence_kind("AREA").unwrap(), "area");
        assert!(validate_geofence_kind("circle").is_err());
        assert!(validate_geofence_kind("").is_err());
    }
}
