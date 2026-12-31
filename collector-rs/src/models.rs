use chrono::{DateTime, Utc};
use serde::{Deserialize, Serialize};
use sqlx::postgres::PgRow;
use sqlx::{FromRow, Row};

#[derive(Debug, Serialize, Deserialize)]
pub struct VeiculoStatus {
    pub device_id: String,
    pub cliente_email: String,
    pub veiculo_apelido: Option<String>,
    pub placa: Option<String>,
    pub modelo: Option<String>,
    pub ultimo_contato: Option<DateTime<Utc>>,
    pub rpm: Option<f32>,
    pub speed: Option<f32>,
    pub coolant_temp: Option<f32>,
    pub intake_temp: Option<f32>,
    pub ambient_temp: Option<f32>,
    pub voltage: Option<f32>,
    pub fuel_level: Option<f32>,
    pub fuel_rate: Option<f32>,
    pub engine_load: Option<f32>,
    pub throttle_pos: Option<f32>,
    pub raw_pids: Option<serde_json::Value>,
    pub latitude: Option<f64>,
    pub longitude: Option<f64>,
}

impl<'r> FromRow<'r, PgRow> for VeiculoStatus {
    fn from_row(row: &'r PgRow) -> Result<Self, sqlx::Error> {
        Ok(Self {
            device_id: row.try_get("device_id")?,
            cliente_email: row.try_get("cliente_email")?,
            veiculo_apelido: row.try_get("veiculo_apelido").ok(),
            placa: row.try_get("placa").ok(),
            modelo: row.try_get("modelo").ok(),
            ultimo_contato: row.try_get("ultimo_contato").ok(),
            rpm: row.try_get("rpm").ok(),
            speed: row.try_get("speed").ok(),
            coolant_temp: row.try_get("coolant_temp").ok(),
            intake_temp: row.try_get("intake_temp").ok(),
            ambient_temp: row.try_get("ambient_temp").ok(),
            voltage: row.try_get("voltage").ok(),
            fuel_level: row.try_get("fuel_level").ok(),
            fuel_rate: row.try_get("fuel_rate").ok(),
            engine_load: row.try_get("engine_load").ok(),
            throttle_pos: row.try_get("throttle_pos").ok(),
            raw_pids: row.try_get("raw_pids").ok(),
            latitude: row.try_get("latitude").ok(),
            longitude: row.try_get("longitude").ok(),
        })
    }
}

#[derive(Debug, Serialize, Deserialize)]
pub struct ResumoViagem {
    pub session_id: Option<String>,
    pub device_id: String,
    pub cliente_id: i32,
    pub inicio_viagem: Option<DateTime<Utc>>,
    pub fim_viagem: Option<DateTime<Utc>>,
    pub duracao_minutos: Option<f64>,
    pub total_amostras: Option<i64>,
    pub vel_media_kmh: Option<f64>,
    pub vel_max_kmh: Option<f64>,
    pub rpm_medio: Option<f64>,
    pub rpm_maximo: Option<f64>,
    pub temp_max_celsius: Option<f64>,
}

impl<'r> FromRow<'r, PgRow> for ResumoViagem {
    fn from_row(row: &'r PgRow) -> Result<Self, sqlx::Error> {
        Ok(Self {
            session_id: row.try_get("session_id").ok(),
            device_id: row.try_get("device_id")?,
            cliente_id: row.try_get("cliente_id")?,
            inicio_viagem: row.try_get("inicio_viagem").ok(),
            fim_viagem: row.try_get("fim_viagem").ok(),
            duracao_minutos: row.try_get("duracao_minutos").ok(),
            total_amostras: row.try_get("total_amostras").ok(),
            vel_media_kmh: row.try_get("vel_media_kmh").ok(),
            vel_max_kmh: row.try_get("vel_max_kmh").ok(),
            rpm_medio: row.try_get("rpm_medio").ok(),
            rpm_maximo: row.try_get("rpm_maximo").ok(),
            temp_max_celsius: row.try_get("temp_max_celsius").ok(),
        })
    }
}

#[derive(Debug, Serialize, Deserialize)]
pub struct CotacaoResponse {
    pub moeda: String,
    pub preco_brl: f64,
    pub valor_plano_brl: f64,
    pub valor_crypto_exato: f64,
    pub valor_crypto_com_margem: f64,
    pub endereco_deposito: String,
    pub expira_em_segundos: u64,
}

#[derive(Debug, Deserialize)]
pub struct ConfirmarPagamentoRequest {
    pub email: String,
    pub txid: String,
    #[serde(default = "default_moeda")]
    pub moeda: String,
}

fn default_moeda() -> String {
    "LTC".to_string()
}

#[derive(Debug, Serialize)]
pub struct ConfirmarPagamentoResponse {
    pub sucesso: bool,
    pub status: String,
    pub mensagem: String,
    pub confirmacoes: i32,
    pub cliente_id: Option<i32>,
    pub validade: Option<DateTime<Utc>>,
}

#[derive(Debug, Serialize)]
pub struct TelemetriaPonto {
    pub timestamp: DateTime<Utc>,
    pub rpm: Option<f32>,
    pub speed: Option<f32>,
    pub coolant_temp: Option<f32>,
    pub intake_temp: Option<f32>,
    pub ambient_temp: Option<f32>,
    pub voltage: Option<f32>,
    pub fuel_level: Option<f32>,
    pub fuel_rate: Option<f32>,
    pub engine_load: Option<f32>,
    pub throttle_pos: Option<f32>,
    pub raw_pids: Option<serde_json::Value>,
    pub latitude: Option<f64>,
    pub longitude: Option<f64>,
}

impl<'r> FromRow<'r, PgRow> for TelemetriaPonto {
    fn from_row(row: &'r PgRow) -> Result<Self, sqlx::Error> {
        Ok(Self {
            timestamp: row.try_get("timestamp")?,
            rpm: row.try_get("rpm").ok(),
            speed: row.try_get("speed").ok(),
            coolant_temp: row.try_get("coolant_temp").ok(),
            intake_temp: row.try_get("intake_temp").ok(),
            ambient_temp: row.try_get("ambient_temp").ok(),
            voltage: row.try_get("voltage").ok(),
            fuel_level: row.try_get("fuel_level").ok(),
            fuel_rate: row.try_get("fuel_rate").ok(),
            engine_load: row.try_get("engine_load").ok(),
            throttle_pos: row.try_get("throttle_pos").ok(),
            raw_pids: row.try_get("raw_pids").ok(),
            latitude: row.try_get("latitude").ok(),
            longitude: row.try_get("longitude").ok(),
        })
    }
}
