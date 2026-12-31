use chrono::{DateTime, TimeZone, Utc};
use serde_json::{Map, Value};
use std::collections::HashMap;

#[derive(Debug, Default)]
pub struct ParsedUpload {
    pub email: String,
    pub device_id: String,
    pub session_id: Option<String>,
    pub timestamp: DateTime<Utc>,
    pub rpm: Option<f32>,
    pub speed: Option<f32>,
    pub coolant_temp: Option<f32>,
    pub intake_temp: Option<f32>,
    pub voltage: Option<f32>,
    pub fuel_level: Option<f32>,
    pub fuel_rate: Option<f32>,
    pub engine_load: Option<f32>,
    pub throttle_pos: Option<f32>,
    pub ambient_temp: Option<f32>,
    pub latitude: Option<f64>,
    pub longitude: Option<f64>,
    pub raw_pids: Value,
}

fn parse_f32(v: &str) -> Option<f32> {
    v.parse::<f32>().ok()
}

fn parse_f64(v: &str) -> Option<f64> {
    v.parse::<f64>().ok()
}

pub fn parse_torque_query(params: &HashMap<String, String>) -> Option<ParsedUpload> {
    let email = params.get("eml")?.clone();
    let device_id = params.get("id")?.clone();
    let session_id = params.get("session").cloned();

    let timestamp = if let Some(time_str) = params.get("time") {
        if let Ok(ms) = time_str.parse::<i64>() {
            Utc.timestamp_millis_opt(ms).single().unwrap_or_else(Utc::now)
        } else {
            Utc::now()
        }
    } else {
        Utc::now()
    };

    let mut upload = ParsedUpload {
        email,
        device_id,
        session_id,
        timestamp,
        ..Default::default()
    };

    let mut raw_map = Map::new();

    for (k, v) in params {
        let key_lower = k.to_lowercase();
        match key_lower.as_str() {
            "eml" | "id" | "session" | "time" => continue,
            // RPM
            "kff100c" | "k21" => upload.rpm = parse_f32(v),
            // Velocidade
            "kff1001" | "kd" => upload.speed = parse_f32(v),
            // Temperatura Arrefecimento
            "kff1005" | "k5" => upload.coolant_temp = parse_f32(v),
            // Temperatura Admissão
            "kff1006" | "kf" => upload.intake_temp = parse_f32(v),
            // Tensão Bateria
            "kff1238" | "kff1225" | "k42" => upload.voltage = parse_f32(v),
            // Nível Combustível
            "kff1239" | "k2f" => upload.fuel_level = parse_f32(v),
            // Consumo Instantâneo (L/h)
            "kff1257" | "kff1203" => upload.fuel_rate = parse_f32(v),
            // Carga Motor (%)
            "kff1249" | "kff1204" | "k4" => upload.engine_load = parse_f32(v),
            // Posição Borboleta TPS (%)
            "kff1250" | "kff1007" | "k11" => upload.throttle_pos = parse_f32(v),
            // Temp Ambiente
            "kff1008" | "k46" => upload.ambient_temp = parse_f32(v),
            // GPS Latitude
            "lat" | "latitude" | "kff1010" => upload.latitude = parse_f64(v),
            // GPS Longitude
            "lon" | "longitude" | "kff1011" => upload.longitude = parse_f64(v),
            _ => {
                raw_map.insert(k.clone(), Value::String(v.clone()));
            }
        }
    }

    upload.raw_pids = Value::Object(raw_map);
    Some(upload)
}
