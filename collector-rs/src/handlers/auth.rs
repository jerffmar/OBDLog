use axum::{extract::State, http::StatusCode, Json};
use serde::{Deserialize, Serialize};
use sqlx::{PgPool, Row};
use tracing::{error, info};

#[derive(Debug, Deserialize)]
pub struct LoginRequest {
    pub email: String,
    pub device_id: String,
}

#[derive(Debug, Serialize)]
pub struct LoginResponse {
    pub sucesso: bool,
    pub mensagem: String,
    pub token: Option<String>,
    pub cliente_id: Option<i32>,
    pub email: Option<String>,
    pub device_id: Option<String>,
    pub veiculo_apelido: Option<String>,
    pub modelo: Option<String>,
}

pub async fn login_handler(
    State(pool): State<PgPool>,
    Json(payload): Json<LoginRequest>,
) -> Result<Json<LoginResponse>, (StatusCode, Json<LoginResponse>)> {
    let email = payload.email.trim().to_lowercase();
    let device_id = payload.device_id.trim().to_string();

    if email.is_empty() || device_id.is_empty() {
        return Err((
            StatusCode::BAD_REQUEST,
            Json(LoginResponse {
                sucesso: false,
                mensagem: "E-mail (login) e Device ID (senha) são obrigatórios.".into(),
                token: None,
                cliente_id: None,
                email: None,
                device_id: None,
                veiculo_apelido: None,
                modelo: None,
            }),
        ));
    }

    let query = r#"
        SELECT 
            c.id AS cliente_id, 
            c.email, 
            d.device_id, 
            d.apelido AS veiculo_apelido, 
            d.modelo
        FROM clientes c
        JOIN dispositivos d ON d.cliente_id = c.id
        WHERE LOWER(c.email) = $1 AND d.device_id = $2 AND d.ativo = true
        LIMIT 1
    "#;

    let row = sqlx::query(query)
        .bind(&email)
        .bind(&device_id)
        .fetch_optional(&pool)
        .await
        .map_err(|e| {
            error!("Erro ao validar login: {e}");
            (
                StatusCode::INTERNAL_SERVER_ERROR,
                Json(LoginResponse {
                    sucesso: false,
                    mensagem: "Erro interno no servidor ao consultar credenciais.".into(),
                    token: None,
                    cliente_id: None,
                    email: None,
                    device_id: None,
                    veiculo_apelido: None,
                    modelo: None,
                }),
            )
        })?;

    match row {
        Some(r) => {
            let cliente_id: i32 = r.get("cliente_id");
            let email_ret: String = r.get("email");
            let device_ret: String = r.get("device_id");
            let apelido: Option<String> = r.get("veiculo_apelido");
            let modelo: Option<String> = r.get("modelo");

            let token = format!("tk_{}_{}", cliente_id, chrono::Utc::now().timestamp());

            info!("✅ Login realizado com sucesso para {} (Dispositivo: {})", email, device_id);

            Ok(Json(LoginResponse {
                sucesso: true,
                mensagem: "Autenticação realizada com sucesso!".into(),
                token: Some(token),
                cliente_id: Some(cliente_id),
                email: Some(email_ret),
                device_id: Some(device_ret),
                veiculo_apelido: apelido,
                modelo,
            }))
        }
        None => {
            info!("❌ Tentativa de login inválida: {} com Device ID {}", email, device_id);
            Err((
                StatusCode::UNAUTHORIZED,
                Json(LoginResponse {
                    sucesso: false,
                    mensagem: "E-mail ou Device ID incorreto. Verifique as credenciais configuradas no Torque Pro.".into(),
                    token: None,
                    cliente_id: None,
                    email: None,
                    device_id: None,
                    veiculo_apelido: None,
                    modelo: None,
                }),
            ))
        }
    }
}
