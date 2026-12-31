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
pub struct DashboardPageRecord {
    pub id: String,
    pub cliente_id: i32,
    pub name: String,
    pub slug: String,
    pub layout_json: Value,
    pub viewport_preset: String,
    pub version: i32,
    pub is_active: bool,
    pub created_at: DateTime<Utc>,
    pub updated_at: DateTime<Utc>,
    pub deleted_at: Option<DateTime<Utc>>,
}

#[derive(Debug, Deserialize)]
pub struct ListDashboardsQuery {
    pub since: Option<DateTime<Utc>>,
    pub include_deleted: Option<bool>,
    pub email: Option<String>,
    pub device_id: Option<String>,
}

#[derive(Debug, Deserialize)]
pub struct AuthQuery {
    pub email: Option<String>,
    pub device_id: Option<String>,
}

#[derive(Debug, Deserialize)]
pub struct UpsertDashboardRequest {
    pub name: String,
    pub viewport_preset: Option<String>,
    pub layout_json: Value,
    pub is_active: Option<bool>,
    pub email: Option<String>,
    pub device_id: Option<String>,
}

pub async fn init_dashboards_schema(pool: &PgPool) -> anyhow::Result<()> {
    sqlx::query(
        r#"
        CREATE TABLE IF NOT EXISTS user_dashboard_pages (
            id              UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
            cliente_id      INTEGER NOT NULL REFERENCES clientes(id) ON DELETE CASCADE,
            name            VARCHAR(120) NOT NULL,
            slug            VARCHAR(140) NOT NULL,
            layout_json     JSONB NOT NULL,
            viewport_preset VARCHAR(64) NOT NULL DEFAULT '1024x600@160',
            version         INTEGER NOT NULL DEFAULT 1,
            is_active       BOOLEAN NOT NULL DEFAULT TRUE,
            created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
            updated_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
            deleted_at      TIMESTAMPTZ
        )
        "#,
    )
    .execute(pool)
    .await?;

    sqlx::query(
        r#"
        CREATE INDEX IF NOT EXISTS idx_dashboard_pages_cliente_updated
            ON user_dashboard_pages (cliente_id, updated_at DESC)
        "#,
    )
    .execute(pool)
    .await?;

    info!("Schema user_dashboard_pages verificado/inicializado.");
    Ok(())
}

fn slugify(name: &str) -> String {
    let mut out = String::new();
    let mut prev_dash = false;
    for ch in name.trim().to_lowercase().chars() {
        if ch.is_ascii_alphanumeric() {
            out.push(ch);
            prev_dash = false;
        } else if !prev_dash && !out.is_empty() {
            out.push('-');
            prev_dash = true;
        }
    }
    let trimmed = out.trim_end_matches('-');
    if trimmed.is_empty() {
        "pagina".to_string()
    } else {
        trimmed.chars().take(120).collect()
    }
}

/// Resolves `cliente_id` from `Authorization: Bearer tk_<cliente_id>_<ts>` (auth.rs format)
/// or fallback `email` + `device_id` via headers or query/body parameters.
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
            WHERE LOWER(c.email) = $1 AND d.device_id = $2 AND d.ativo = true
            LIMIT 1
            "#,
        )
        .bind(&email)
        .bind(&device)
        .fetch_optional(pool)
        .await
        .map_err(|e| {
            error!("Erro ao autenticar dashboard: {e}");
            (
                StatusCode::INTERNAL_SERVER_ERROR,
                Json(json!({ "error": "db_error" })),
            )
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
                error!("Erro ao buscar cliente por email: {e}");
                (
                    StatusCode::INTERNAL_SERVER_ERROR,
                    Json(json!({ "error": "db_error" })),
                )
            })?;
        if let Some(r) = row {
            return Ok(r.get::<i32, _>("id"));
        }
    }

    Err((
        StatusCode::UNAUTHORIZED,
        Json(json!({ "error": "unauthorized", "message": "Token ou credenciais (email + device_id) inválidos." })),
    ))
}

const ALLOWED_FUNCTIONS: &[&str] = &["min", "max", "abs", "clamp", "if", "round", "sqrt"];

/// Validates a formula expression compatible with `obd-math` (`formula.rs` / `rpn.rs`).
pub fn validate_formula_expr(expr: &str) -> Result<(), String> {
    let s = expr.trim();
    if s.is_empty() {
        return Err("Fórmula vazia".into());
    }
    if s.len() > 512 {
        return Err("Fórmula excede 512 caracteres".into());
    }

    let bytes = s.as_bytes();
    let mut i = 0;
    let mut paren_depth: i32 = 0;
    let mut saw_value = false;

    while i < bytes.len() {
        let c = bytes[i];
        if c.is_ascii_whitespace() {
            i += 1;
            continue;
        }
        match c {
            b'(' => {
                paren_depth += 1;
                i += 1;
            }
            b')' => {
                paren_depth -= 1;
                if paren_depth < 0 {
                    return Err("Parêntese ')' sem abertura correspondente".into());
                }
                i += 1;
            }
            b'+' | b'-' | b'*' | b'/' | b',' => {
                i += 1;
            }
            b'=' | b'!' | b'<' | b'>' => {
                if i + 1 < bytes.len() && bytes[i + 1] == b'=' {
                    i += 2;
                } else {
                    if c == b'!' || c == b'=' {
                        return Err(format!("Operador inválido próximo a '{}'", c as char));
                    }
                    i += 1;
                }
            }
            b'0'..=b'9' | b'.' => {
                saw_value = true;
                while i < bytes.len() && (bytes[i].is_ascii_digit() || bytes[i] == b'.') {
                    i += 1;
                }
            }
            b'a'..=b'z' | b'A'..=b'Z' | b'_' => {
                let start = i;
                while i < bytes.len()
                    && (bytes[i].is_ascii_alphanumeric() || bytes[i] == b'_')
                {
                    i += 1;
                }
                let ident = &s[start..i];
                let mut next_j = i;
                while next_j < bytes.len() && bytes[next_j].is_ascii_whitespace() {
                    next_j += 1;
                }
                let is_call = next_j < bytes.len() && bytes[next_j] == b'(';
                if is_call {
                    let lower = ident.to_lowercase();
                    if !ALLOWED_FUNCTIONS.contains(&lower.as_str()) {
                        return Err(format!("Função não suportada: '{}'", ident));
                    }
                } else {
                    let is_pid = ident.starts_with("PID_") || ident.starts_with("CALC_");
                    let is_byte = ident.len() == 1 && ident.as_bytes()[0].is_ascii_uppercase();
                    if !is_pid && !is_byte {
                        return Err(format!("Identificador desconhecido: '{}'", ident));
                    }
                    saw_value = true;
                }
            }
            _ => {
                return Err(format!("Caractere não permitido na fórmula: '{}'", c as char));
            }
        }
    }

    if paren_depth != 0 {
        return Err("Parênteses desbalanceados".into());
    }
    if !saw_value {
        return Err("Fórmula não contém valores ou PIDs".into());
    }
    Ok(())
}

/// Validates a `DashboardLayoutSpec` JSON payload (`schema_version == 1`).
pub fn validate_layout_spec(layout: &Value) -> Result<(), String> {
    let obj = layout
        .as_object()
        .ok_or_else(|| "layout_json deve ser um objeto JSON".to_string())?;

    let schema_version = obj
        .get("schema_version")
        .and_then(|v| v.as_i64())
        .ok_or_else(|| "schema_version ausente ou inválido".to_string())?;
    if schema_version != 1 {
        return Err(format!("schema_version não suportado: {}", schema_version));
    }

    let vp = obj
        .get("viewport")
        .and_then(|v| v.as_object())
        .ok_or_else(|| "viewport ausente".to_string())?;
    let w = vp.get("width_px").and_then(|v| v.as_f64()).unwrap_or(0.0);
    let h = vp.get("height_px").and_then(|v| v.as_f64()).unwrap_or(0.0);
    let dpi = vp.get("dpi").and_then(|v| v.as_f64()).unwrap_or(0.0);
    if w <= 0.0 || h <= 0.0 || dpi <= 0.0 {
        return Err("viewport.width_px, height_px e dpi devem ser > 0".into());
    }

    if let Some(calcs) = obj.get("calculated_fields").and_then(|v| v.as_array()) {
        for (idx, cf) in calcs.iter().enumerate() {
            let formula = cf
                .get("formula")
                .and_then(|v| v.as_str())
                .ok_or_else(|| format!("calculated_fields[{}] sem campo 'formula'", idx))?;
            validate_formula_expr(formula)
                .map_err(|e| format!("Erro em calculated_fields[{}]: {}", idx, e))?;
        }
    }

    let widgets = obj
        .get("widgets")
        .and_then(|v| v.as_array())
        .ok_or_else(|| "widgets deve ser um array".to_string())?;

    let allowed_types = [
        "KPI_CARD",
        "RADIAL_GAUGE",
        "LINEAR_BAR",
        "SPARKLINE_CHART",
        "STATUS_BADGE",
        "ACTION_STEPPER",
    ];
    for (idx, wg) in widgets.iter().enumerate() {
        let wobj = wg
            .as_object()
            .ok_or_else(|| format!("widgets[{}] deve ser um objeto", idx))?;
        if wobj.get("id").and_then(|v| v.as_str()).unwrap_or("").is_empty() {
            return Err(format!("widgets[{}] sem 'id'", idx));
        }
        let wtype = wobj.get("type").and_then(|v| v.as_str()).unwrap_or("");
        if !allowed_types.contains(&wtype) {
            return Err(format!("widgets[{}] tipo inválido: '{}'", idx, wtype));
        }
        let wd = wobj.get("w_dp").and_then(|v| v.as_f64()).unwrap_or(0.0);
        let hd = wobj.get("h_dp").and_then(|v| v.as_f64()).unwrap_or(0.0);
        if wd <= 0.0 || hd <= 0.0 {
            return Err(format!("widgets[{}] w_dp e h_dp devem ser > 0", idx));
        }
    }

    Ok(())
}

pub fn build_catalog() -> Value {
    json!({
        "schema_version": 1,
        "functions": [
            { "name": "min", "signature": "min(a, b)", "desc": "Menor valor entre a e b" },
            { "name": "max", "signature": "max(a, b)", "desc": "Maior valor entre a e b" },
            { "name": "abs", "signature": "abs(x)", "desc": "Valor absoluto" },
            { "name": "clamp", "signature": "clamp(x, min, max)", "desc": "Limita x ao intervalo [min, max]" },
            { "name": "if", "signature": "if(cond, a, b)", "desc": "Retorna a se cond != 0, senão b" },
            { "name": "round", "signature": "round(x)", "desc": "Arredonda para o inteiro mais próximo" },
            { "name": "sqrt", "signature": "sqrt(x)", "desc": "Raiz quadrada" }
        ],
        "viewport_presets": [
            { "id": "1024x600@160", "label": "1024×600 @ 160dpi (mdpi)", "width_px": 1024, "height_px": 600, "dpi": 160 },
            { "id": "1280x720@240", "label": "1280×720 @ 240dpi (hdpi)", "width_px": 1280, "height_px": 720, "dpi": 240 },
            { "id": "1280x800@160", "label": "1280×800 @ 160dpi", "width_px": 1280, "height_px": 800, "dpi": 160 },
            { "id": "1920x720@240", "label": "1920×720 @ 240dpi (ultrawide)", "width_px": 1920, "height_px": 720, "dpi": 240 }
        ],
        "vehicle_presets": [
            { "id": "all", "label": "Todos os PIDs (Catálogo Completo)", "protocol": "Universal", "maf_strategy": "Todos", "supported_pids": ["*"] },
            { "id": "renault-d4d", "label": "Renault/Dacia 1.0 16V D4D (Sandero/Logan/Clio)", "protocol": "CAN 11b / KWP2000", "maf_strategy": "Speed-Density (MAP+IAT)", "supported_pids": ["PID_010C","PID_010D","PID_0105","PID_010B","PID_010F","PID_0111","PID_0104","PID_010E","PID_0142","PID_0106","PID_0107","PID_0114","PID_0115","PID_0152","PID_INJ_PULSE_MS","PID_FUEL_LPH","PID_INSTANT_KML","PID_AVG_KML","PID_TRIP_DIST","PID_ENGINE_TIME","PID_ACCEL_0_100"] },
            { "id": "renault-k7m", "label": "Renault/Dacia 1.6 8V K7M (Sirius 32 / EMS3132)", "protocol": "KWP2000 Fast (ATSP5)", "maf_strategy": "Speed-Density (MAP+IAT)", "supported_pids": ["PID_010C","PID_010D","PID_0105","PID_010B","PID_010F","PID_0111","PID_0104","PID_010E","PID_0142","PID_0106","PID_0107","PID_0114","PID_0115","PID_0152","PID_INJ_PULSE_MS","PID_FUEL_LPH","PID_INSTANT_KML","PID_AVG_KML","PID_TRIP_DIST","PID_ENGINE_TIME","PID_ACCEL_0_100"] },
            { "id": "renault-b4d", "label": "Renault/Dacia B4D 1.0 SCe / H4M 1.6 SCe / TCe (CAN)", "protocol": "CAN 11b/29b", "maf_strategy": "Speed-Density (MAP+IAT)", "supported_pids": ["PID_010C","PID_010D","PID_0105","PID_010B","PID_010F","PID_0111","PID_0104","PID_010E","PID_0142","PID_0146","PID_0106","PID_0107","PID_0114","PID_0115","PID_012F","PID_0152","PID_BOOST_KPA","PID_FUEL_LPH","PID_INSTANT_KML","PID_AVG_KML","PID_TRIP_DIST","PID_ENGINE_TIME","PID_ACCEL_0_100"] },
            { "id": "vag-kline", "label": "VW/Audi K-Line (EA111 / ME7.5 / IAW 4BV-4GV)", "protocol": "KWP2000 / ISO 9141", "maf_strategy": "Speed-Density (MAP+IAT)", "supported_pids": ["PID_010C","PID_010D","PID_0105","PID_010B","PID_010F","PID_0111","PID_0104","PID_010E","PID_0142","PID_0106","PID_0107","PID_0114","PID_0115","PID_0152","PID_FUEL_LPH","PID_INSTANT_KML","PID_AVG_KML","PID_TRIP_DIST","PID_ENGINE_TIME","PID_ACCEL_0_100"] },
            { "id": "vag-uds", "label": "VW/Audi/Skoda MQB UDS (EA211 TSI / EA888)", "protocol": "CAN 11b UDS", "maf_strategy": "MAF Físico + MAP", "supported_pids": ["PID_010C","PID_010D","PID_0105","PID_010B","PID_010F","PID_0111","PID_0104","PID_010E","PID_0110","PID_0142","PID_0146","PID_0106","PID_0107","PID_0114","PID_0115","PID_012F","PID_0152","PID_BOOST_KPA","PID_FUEL_LPH","PID_INSTANT_KML","PID_AVG_KML","PID_TRIP_DIST","PID_ENGINE_TIME","PID_ACCEL_0_100"] },
            { "id": "fiat-stellantis", "label": "Fiat/Jeep/Ram Stellantis (Fire / Firefly / T200-T270)", "protocol": "CAN 29b/11b", "maf_strategy": "Speed-Density (MAP+IAT)", "supported_pids": ["PID_010C","PID_010D","PID_0105","PID_010B","PID_010F","PID_0111","PID_0104","PID_010E","PID_0142","PID_0146","PID_0106","PID_0107","PID_0114","PID_0115","PID_012F","PID_0152","PID_BOOST_KPA","PID_FUEL_LPH","PID_INSTANT_KML","PID_AVG_KML","PID_TRIP_DIST","PID_ENGINE_TIME","PID_ACCEL_0_100"] },
            { "id": "psa", "label": "Peugeot/Citroën PSA (TU5 / EC5 / PureTech / THP)", "protocol": "CAN 11b / KWP2000", "maf_strategy": "Speed-Density (MAP+IAT)", "supported_pids": ["PID_010C","PID_010D","PID_0105","PID_010B","PID_010F","PID_0111","PID_0104","PID_010E","PID_0142","PID_0146","PID_0106","PID_0107","PID_0114","PID_0115","PID_012F","PID_0152","PID_BOOST_KPA","PID_FUEL_LPH","PID_INSTANT_KML","PID_AVG_KML","PID_TRIP_DIST","PID_ENGINE_TIME","PID_ACCEL_0_100"] },
            { "id": "gm", "label": "GM/Chevrolet (Multec / ACDelco E83 / CSS Prime Turbo)", "protocol": "GMLAN CAN / K-Line", "maf_strategy": "MAF Físico / MAP", "supported_pids": ["PID_010C","PID_010D","PID_0105","PID_010B","PID_010F","PID_0111","PID_0104","PID_010E","PID_0110","PID_0142","PID_0146","PID_0106","PID_0107","PID_0114","PID_0115","PID_012F","PID_0152","PID_BOOST_KPA","PID_FUEL_LPH","PID_INSTANT_KML","PID_AVG_KML","PID_TRIP_DIST","PID_ENGINE_TIME","PID_ACCEL_0_100"] },
            { "id": "ford", "label": "Ford (Zetec Rocam / Sigma / Dragon / EcoBoost)", "protocol": "CAN 11b / J1850 PWM", "maf_strategy": "MAF Físico (01 10)", "supported_pids": ["PID_010C","PID_010D","PID_0105","PID_010B","PID_010F","PID_0111","PID_0104","PID_010E","PID_0110","PID_0142","PID_0146","PID_0106","PID_0107","PID_0114","PID_0115","PID_012F","PID_0152","PID_BOOST_KPA","PID_FUEL_LPH","PID_INSTANT_KML","PID_AVG_KML","PID_TRIP_DIST","PID_ENGINE_TIME","PID_ACCEL_0_100"] },
            { "id": "toyota", "label": "Toyota/Lexus (Corolla / Etios / Yaris / Hilux)", "protocol": "CAN 11b / ISO 9141", "maf_strategy": "MAF Físico (01 10)", "supported_pids": ["PID_010C","PID_010D","PID_0105","PID_010B","PID_010F","PID_0111","PID_0104","PID_010E","PID_0110","PID_0142","PID_0146","PID_0106","PID_0107","PID_0114","PID_0115","PID_012F","PID_0152","PID_BOOST_KPA","PID_FUEL_LPH","PID_INSTANT_KML","PID_AVG_KML","PID_TRIP_DIST","PID_ENGINE_TIME","PID_ACCEL_0_100"] },
            { "id": "honda-29bit", "label": "Honda PGM-FI CAN 29-bit (Civic / Fit / City / HR-V)", "protocol": "CAN 29b", "maf_strategy": "MAF Físico / MAP", "supported_pids": ["PID_010C","PID_010D","PID_0105","PID_010B","PID_010F","PID_0111","PID_0104","PID_010E","PID_0110","PID_0142","PID_0146","PID_0106","PID_0107","PID_0114","PID_0115","PID_012F","PID_0152","PID_BOOST_KPA","PID_FUEL_LPH","PID_INSTANT_KML","PID_AVG_KML","PID_TRIP_DIST","PID_ENGINE_TIME","PID_ACCEL_0_100"] },
            { "id": "hyundai-kia", "label": "Hyundai/Kia (HB20 / Creta / Kappa TGDI / Gamma)", "protocol": "CAN 11b UDS", "maf_strategy": "Speed-Density (MAP+IAT)", "supported_pids": ["PID_010C","PID_010D","PID_0105","PID_010B","PID_010F","PID_0111","PID_0104","PID_010E","PID_0142","PID_0146","PID_0106","PID_0107","PID_0114","PID_0115","PID_012F","PID_0152","PID_BOOST_KPA","PID_FUEL_LPH","PID_INSTANT_KML","PID_AVG_KML","PID_TRIP_DIST","PID_ENGINE_TIME","PID_ACCEL_0_100"] },
            { "id": "nissan", "label": "Nissan Consult-III+ (March / Versa / Kicks / Sentra)", "protocol": "CAN 11b", "maf_strategy": "MAF Físico (01 10)", "supported_pids": ["PID_010C","PID_010D","PID_0105","PID_010B","PID_010F","PID_0111","PID_0104","PID_010E","PID_0110","PID_0142","PID_0146","PID_0106","PID_0107","PID_0114","PID_0115","PID_012F","PID_0152","PID_BOOST_KPA","PID_FUEL_LPH","PID_INSTANT_KML","PID_AVG_KML","PID_TRIP_DIST","PID_ENGINE_TIME","PID_ACCEL_0_100"] },
            { "id": "ev-bms", "label": "EV/PHEV BMS Forense (VW MEB / BYD / E-GMP / E-Tech)", "protocol": "CAN UDS (0x7E4/0x7EC)", "maf_strategy": "BMS Elétrico", "supported_pids": ["PID_010D","PID_0142","PID_0146","PID_EV_SOH","PID_EV_SOC","PID_EV_MIN_CELL_MV","PID_EV_MAX_CELL_MV","PID_EV_CELL_DELTA_MV","PID_TRIP_DIST","PID_ACCEL_0_100"] },
            { "id": "generic-auto", "label": "Universal OBD-II / EOBD (SAE J1979 Padrão)", "protocol": "Auto-Negociação", "maf_strategy": "Auto (MAF ou MAP)", "supported_pids": ["PID_010C","PID_010D","PID_0105","PID_010B","PID_010F","PID_0111","PID_0104","PID_010E","PID_0110","PID_0142","PID_0146","PID_0106","PID_0107","PID_0114","PID_0115","PID_012F","PID_0152","PID_FUEL_LPH","PID_INSTANT_KML","PID_AVG_KML","PID_TRIP_DIST","PID_ENGINE_TIME","PID_ACCEL_0_100"] }
        ],
        "pids": [
            { "id": "PID_010C", "category": "Motor", "label": "RPM do Motor", "unit": "rpm", "min": 0, "max": 7000, "sample_value": 2450 },
            { "id": "PID_010D", "category": "Transmissão", "label": "Velocidade", "unit": "km/h", "min": 0, "max": 200, "sample_value": 72 },
            { "id": "PID_0105", "category": "Motor", "label": "Temp. Água (ECT)", "unit": "°C", "min": 20, "max": 120, "sample_value": 89 },
            { "id": "PID_010B", "category": "Motor", "label": "MAP (Admissão)", "unit": "kPa", "min": 10, "max": 120, "sample_value": 46 },
            { "id": "PID_010F", "category": "Motor", "label": "Temp. Admissão (IAT)", "unit": "°C", "min": -10, "max": 80, "sample_value": 36 },
            { "id": "PID_0111", "category": "Motor", "label": "Borboleta (TPS)", "unit": "%", "min": 0, "max": 100, "sample_value": 24 },
            { "id": "PID_0104", "category": "Motor", "label": "Carga do Motor", "unit": "%", "min": 0, "max": 100, "sample_value": 38 },
            { "id": "PID_010E", "category": "Motor", "label": "Avanço de Ignição", "unit": "°", "min": -10, "max": 45, "sample_value": 16.5 },
            { "id": "PID_0110", "category": "Motor", "label": "Fluxo de Ar (MAF)", "unit": "g/s", "min": 0, "max": 100, "sample_value": 7.8 },
            { "id": "PID_0142", "category": "Motor", "label": "Tensão Bateria", "unit": "V", "min": 10, "max": 16, "sample_value": 13.8 },
            { "id": "PID_0146", "category": "Motor", "label": "Temp. Ambiente", "unit": "°C", "min": -20, "max": 60, "sample_value": 27 },
            { "id": "PID_BOOST_KPA", "category": "Motor", "label": "Pressão Turbo (Boost)", "unit": "kPa", "min": -100, "max": 200, "sample_value": 42 },
            { "id": "PID_0106", "category": "Combustível", "label": "STFT Curto (B1)", "unit": "%", "min": -25, "max": 25, "sample_value": 1.6 },
            { "id": "PID_0107", "category": "Combustível", "label": "LTFT Longo (B1)", "unit": "%", "min": -25, "max": 25, "sample_value": 0.8 },
            { "id": "PID_012F", "category": "Combustível", "label": "Nível de Combustível", "unit": "%", "min": 0, "max": 100, "sample_value": 62 },
            { "id": "PID_0152", "category": "Combustível", "label": "Etanol Estimado", "unit": "%", "min": 0, "max": 100, "sample_value": 27 },
            { "id": "PID_0114", "category": "Catalisador", "label": "Sonda Lambda B1S1 (Pré)", "unit": "V", "min": 0, "max": 1.2, "sample_value": 0.48 },
            { "id": "PID_0115", "category": "Catalisador", "label": "Sonda Lambda B1S2 (Pós)", "unit": "V", "min": 0, "max": 1.2, "sample_value": 0.66 },
            { "id": "PID_INJ_PULSE_MS", "category": "OEM / Injeção", "label": "Tempo de Injeção (OEM)", "unit": "ms", "min": 0, "max": 30, "sample_value": 3.4 },
            { "id": "PID_FUEL_LPH", "category": "Sensores Virtuais", "label": "Vazão Combustível", "unit": "L/h", "min": 0, "max": 20, "sample_value": 4.2 },
            { "id": "PID_INSTANT_KML", "category": "Sensores Virtuais", "label": "Consumo Instantâneo", "unit": "km/L", "min": 0, "max": 30, "sample_value": 14.8 },
            { "id": "PID_AVG_KML", "category": "Sensores Virtuais", "label": "Consumo Médio", "unit": "km/L", "min": 0, "max": 30, "sample_value": 12.6 },
            { "id": "PID_TRIP_DIST", "category": "Sensores Virtuais", "label": "Distância Viagem", "unit": "km", "min": 0, "max": 500, "sample_value": 18.4 },
            { "id": "PID_ENGINE_TIME", "category": "Sensores Virtuais", "label": "Tempo Motor Ligado", "unit": "s", "min": 0, "max": 7200, "sample_value": 1420 },
            { "id": "PID_ACCEL_0_100", "category": "Sensores Virtuais", "label": "Aceleração 0–100", "unit": "s", "min": 0, "max": 30, "sample_value": 11.8 },
            { "id": "PID_EV_SOH", "category": "EV / BMS", "label": "Saúde Bateria HV (SoH)", "unit": "%", "min": 0, "max": 100, "sample_value": 96.4 },
            { "id": "PID_EV_SOC", "category": "EV / BMS", "label": "Carga Bateria HV (SoC)", "unit": "%", "min": 0, "max": 100, "sample_value": 78.5 },
            { "id": "PID_EV_MIN_CELL_MV", "category": "EV / BMS", "label": "Célula Mínima HV", "unit": "mV", "min": 2500, "max": 4300, "sample_value": 3912 },
            { "id": "PID_EV_MAX_CELL_MV", "category": "EV / BMS", "label": "Célula Máxima HV", "unit": "mV", "min": 2500, "max": 4300, "sample_value": 3924 },
            { "id": "PID_EV_CELL_DELTA_MV", "category": "EV / BMS", "label": "Delta Células HV", "unit": "mV", "min": 0, "max": 200, "sample_value": 12 }
        ]
    })
}

pub async fn get_catalog() -> impl IntoResponse {
    (StatusCode::OK, Json(build_catalog()))
}

fn map_row(r: sqlx::postgres::PgRow) -> DashboardPageRecord {
    DashboardPageRecord {
        id: r.get("id"),
        cliente_id: r.get("cliente_id"),
        name: r.get("name"),
        slug: r.get("slug"),
        layout_json: r.get("layout_json"),
        viewport_preset: r.get("viewport_preset"),
        version: r.get("version"),
        is_active: r.get("is_active"),
        created_at: r.get("created_at"),
        updated_at: r.get("updated_at"),
        deleted_at: r.get("deleted_at"),
    }
}

pub async fn list_dashboards(
    State(pool): State<PgPool>,
    headers: HeaderMap,
    Query(query): Query<ListDashboardsQuery>,
) -> impl IntoResponse {
    let cliente_id = match resolve_cliente_id(
        &pool,
        &headers,
        query.email.as_deref(),
        query.device_id.as_deref(),
    )
    .await
    {
        Ok(id) => id,
        Err(resp) => return resp.into_response(),
    };

    let include_deleted = query.include_deleted.unwrap_or(false);
    let rows = match (query.since, include_deleted) {
        (Some(since), true) => {
            sqlx::query(
                r#"SELECT id::text AS id, cliente_id, name, slug, layout_json, viewport_preset, version, is_active, created_at, updated_at, deleted_at
                   FROM user_dashboard_pages
                   WHERE cliente_id = $1 AND updated_at > $2
                   ORDER BY updated_at ASC"#,
            )
            .bind(cliente_id)
            .bind(since)
            .fetch_all(&pool)
            .await
        }
        (Some(since), false) => {
            sqlx::query(
                r#"SELECT id::text AS id, cliente_id, name, slug, layout_json, viewport_preset, version, is_active, created_at, updated_at, deleted_at
                   FROM user_dashboard_pages
                   WHERE cliente_id = $1 AND updated_at > $2 AND deleted_at IS NULL
                   ORDER BY updated_at ASC"#,
            )
            .bind(cliente_id)
            .bind(since)
            .fetch_all(&pool)
            .await
        }
        (None, true) => {
            sqlx::query(
                r#"SELECT id::text AS id, cliente_id, name, slug, layout_json, viewport_preset, version, is_active, created_at, updated_at, deleted_at
                   FROM user_dashboard_pages
                   WHERE cliente_id = $1
                   ORDER BY created_at ASC"#,
            )
            .bind(cliente_id)
            .fetch_all(&pool)
            .await
        }
        (None, false) => {
            sqlx::query(
                r#"SELECT id::text AS id, cliente_id, name, slug, layout_json, viewport_preset, version, is_active, created_at, updated_at, deleted_at
                   FROM user_dashboard_pages
                   WHERE cliente_id = $1 AND deleted_at IS NULL
                   ORDER BY created_at ASC"#,
            )
            .bind(cliente_id)
            .fetch_all(&pool)
            .await
        }
    };

    match rows {
        Ok(list) => {
            let pages: Vec<DashboardPageRecord> = list.into_iter().map(map_row).collect();
            (
                StatusCode::OK,
                Json(json!({ "pages": pages, "server_time": Utc::now().to_rfc3339() })),
            )
                .into_response()
        }
        Err(e) => {
            error!("Erro ao listar dashboards: {e}");
            (StatusCode::INTERNAL_SERVER_ERROR, Json(json!({ "error": "db_error" }))).into_response()
        }
    }
}

pub async fn get_dashboard(
    State(pool): State<PgPool>,
    headers: HeaderMap,
    Path(id_str): Path<String>,
    Query(auth): Query<AuthQuery>,
) -> impl IntoResponse {
    let cliente_id = match resolve_cliente_id(
        &pool,
        &headers,
        auth.email.as_deref(),
        auth.device_id.as_deref(),
    )
    .await
    {
        Ok(id) => id,
        Err(resp) => return resp.into_response(),
    };

    let row = sqlx::query(
        r#"SELECT id::text AS id, cliente_id, name, slug, layout_json, viewport_preset, version, is_active, created_at, updated_at, deleted_at
           FROM user_dashboard_pages
           WHERE id = $1::uuid AND cliente_id = $2
           LIMIT 1"#,
    )
    .bind(&id_str)
    .bind(cliente_id)
    .fetch_optional(&pool)
    .await;

    match row {
        Ok(Some(r)) => (StatusCode::OK, Json(map_row(r))).into_response(),
        Ok(None) => (StatusCode::NOT_FOUND, Json(json!({ "error": "not_found" }))).into_response(),
        Err(e) => {
            error!("Erro ao buscar dashboard {id_str}: {e}");
            (StatusCode::INTERNAL_SERVER_ERROR, Json(json!({ "error": "db_error" }))).into_response()
        }
    }
}

pub async fn create_dashboard(
    State(pool): State<PgPool>,
    headers: HeaderMap,
    Json(payload): Json<UpsertDashboardRequest>,
) -> impl IntoResponse {
    let cliente_id = match resolve_cliente_id(
        &pool,
        &headers,
        payload.email.as_deref(),
        payload.device_id.as_deref(),
    )
    .await
    {
        Ok(id) => id,
        Err(resp) => return resp.into_response(),
    };

    let name = payload.name.trim();
    if name.is_empty() || name.len() > 120 {
        return (StatusCode::BAD_REQUEST, Json(json!({ "error": "invalid_name" }))).into_response();
    }
    if let Err(msg) = validate_layout_spec(&payload.layout_json) {
        return (StatusCode::BAD_REQUEST, Json(json!({ "error": "invalid_layout", "message": msg }))).into_response();
    }

    let slug = slugify(name);
    let preset = payload.viewport_preset.as_deref().unwrap_or("1024x600@160");
    let is_active = payload.is_active.unwrap_or(true);

    let row = sqlx::query(
        r#"INSERT INTO user_dashboard_pages (cliente_id, name, slug, layout_json, viewport_preset, version, is_active)
           VALUES ($1, $2, $3, $4, $5, 1, $6)
           RETURNING id::text AS id, cliente_id, name, slug, layout_json, viewport_preset, version, is_active, created_at, updated_at, deleted_at"#,
    )
    .bind(cliente_id)
    .bind(name)
    .bind(&slug)
    .bind(&payload.layout_json)
    .bind(preset)
    .bind(is_active)
    .fetch_one(&pool)
    .await;

    match row {
        Ok(r) => (StatusCode::CREATED, Json(map_row(r))).into_response(),
        Err(e) => {
            error!("Erro ao criar dashboard: {e}");
            (StatusCode::INTERNAL_SERVER_ERROR, Json(json!({ "error": "db_error" }))).into_response()
        }
    }
}

pub async fn update_dashboard(
    State(pool): State<PgPool>,
    headers: HeaderMap,
    Path(id_str): Path<String>,
    Json(payload): Json<UpsertDashboardRequest>,
) -> impl IntoResponse {
    let cliente_id = match resolve_cliente_id(
        &pool,
        &headers,
        payload.email.as_deref(),
        payload.device_id.as_deref(),
    )
    .await
    {
        Ok(id) => id,
        Err(resp) => return resp.into_response(),
    };

    let name = payload.name.trim();
    if name.is_empty() || name.len() > 120 {
        return (StatusCode::BAD_REQUEST, Json(json!({ "error": "invalid_name" }))).into_response();
    }
    if let Err(msg) = validate_layout_spec(&payload.layout_json) {
        return (StatusCode::BAD_REQUEST, Json(json!({ "error": "invalid_layout", "message": msg }))).into_response();
    }

    let slug = slugify(name);
    let preset = payload.viewport_preset.as_deref().unwrap_or("1024x600@160");
    let is_active = payload.is_active.unwrap_or(true);

    let row = sqlx::query(
        r#"UPDATE user_dashboard_pages
           SET name = $1, slug = $2, layout_json = $3, viewport_preset = $4,
               is_active = $5, version = version + 1, updated_at = NOW(), deleted_at = NULL
           WHERE id = $6::uuid AND cliente_id = $7
           RETURNING id::text AS id, cliente_id, name, slug, layout_json, viewport_preset, version, is_active, created_at, updated_at, deleted_at"#,
    )
    .bind(name)
    .bind(&slug)
    .bind(&payload.layout_json)
    .bind(preset)
    .bind(is_active)
    .bind(&id_str)
    .bind(cliente_id)
    .fetch_optional(&pool)
    .await;

    match row {
        Ok(Some(r)) => (StatusCode::OK, Json(map_row(r))).into_response(),
        Ok(None) => (StatusCode::NOT_FOUND, Json(json!({ "error": "not_found" }))).into_response(),
        Err(e) => {
            error!("Erro ao atualizar dashboard {id_str}: {e}");
            (StatusCode::INTERNAL_SERVER_ERROR, Json(json!({ "error": "db_error" }))).into_response()
        }
    }
}

pub async fn delete_dashboard(
    State(pool): State<PgPool>,
    headers: HeaderMap,
    Path(id_str): Path<String>,
    Query(auth): Query<AuthQuery>,
) -> impl IntoResponse {
    let cliente_id = match resolve_cliente_id(
        &pool,
        &headers,
        auth.email.as_deref(),
        auth.device_id.as_deref(),
    )
    .await
    {
        Ok(id) => id,
        Err(resp) => return resp.into_response(),
    };

    let res = sqlx::query(
        r#"UPDATE user_dashboard_pages
           SET deleted_at = NOW(), is_active = FALSE, version = version + 1, updated_at = NOW()
           WHERE id = $1::uuid AND cliente_id = $2"#,
    )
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
            error!("Erro ao remover dashboard {id_str}: {e}");
            (StatusCode::INTERNAL_SERVER_ERROR, Json(json!({ "error": "db_error" }))).into_response()
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn validates_good_and_bad_formulas() {
        assert!(validate_formula_expr("((PID_010C * 0.25) / 1000)").is_ok());
        assert!(validate_formula_expr("if(PID_0105 > 105, 1, 0)").is_ok());
        assert!(validate_formula_expr("clamp(PID_010D / max(PID_FUEL_LPH, 0.1), 0, 30)").is_ok());
        assert!(validate_formula_expr("").is_err());
        assert!(validate_formula_expr("((PID_010C * 2)").is_err());
        assert!(validate_formula_expr("eval(PID_010C)").is_err());
        assert!(validate_formula_expr("PID_010C + unknownVar").is_err());
    }

    #[test]
    fn validates_layout_spec_rules() {
        let valid = json!({
            "schema_version": 1,
            "viewport": { "preset": "1024x600@160", "width_px": 1024, "height_px": 600, "dpi": 160 },
            "calculated_fields": [
                { "id": "CALC_RPM_K", "label": "RPM x1000", "formula": "PID_010C / 1000", "unit": "krpm" }
            ],
            "widgets": [
                { "id": "w1", "type": "RADIAL_GAUGE", "x_dp": 16, "y_dp": 16, "w_dp": 240, "h_dp": 240, "source_pid": "PID_010C" },
                { "id": "w2", "type": "ACTION_STEPPER", "x_dp": 280, "y_dp": 16, "w_dp": 220, "h_dp": 120, "source_pid": "ACTION_REVENUE" }
            ]
        });
        assert!(validate_layout_spec(&valid).is_ok());

        let bad_version = json!({ "schema_version": 2, "viewport": { "width_px": 1024, "height_px": 600, "dpi": 160 }, "widgets": [] });
        assert!(validate_layout_spec(&bad_version).is_err());

        let bad_formula = json!({
            "schema_version": 1,
            "viewport": { "width_px": 1024, "height_px": 600, "dpi": 160 },
            "calculated_fields": [{ "id": "CALC_BAD", "formula": "dropTable(1)" }],
            "widgets": []
        });
        assert!(validate_layout_spec(&bad_formula).is_err());
    }

    #[test]
    fn catalog_contains_pids_functions_and_presets() {
        let cat = build_catalog();
        assert_eq!(cat["schema_version"], 1);
        assert!(cat["pids"].as_array().unwrap().len() >= 15);
        assert!(cat["functions"].as_array().unwrap().len() >= 5);
        assert!(cat["viewport_presets"].as_array().unwrap().len() >= 4);
        assert!(cat["vehicle_presets"].as_array().unwrap().len() >= 15);
    }
}
