mod config;
mod db;
mod handlers;
mod models;
mod services;

use axum::{
    routing::{get, post, put},
    Router,
};
use std::net::SocketAddr;
use tower_http::cors::{Any, CorsLayer};
use tower_http::trace::TraceLayer;
use tracing::info;
use tracing_subscriber::{layer::SubscriberExt, util::SubscriberInitExt};

use crate::config::Config;
use crate::handlers::{auth, dashboards, dtc, geofences, health, import, payment, telemetry, upload, wireguard};

#[tokio::main]
async fn main() -> anyhow::Result<()> {
    // 1. Logs
    tracing_subscriber::registry()
        .with(
            tracing_subscriber::EnvFilter::try_from_default_env()
                .unwrap_or_else(|_| "obdlog_collector=info,tower_http=info".into()),
        )
        .with(tracing_subscriber::fmt::layer())
        .init();

    // 2. Config & DB
    let config = Config::from_env();
    let pool = db::init_pool(&config.database_url).await?;
    handlers::dtc::init_dtc_catalog(&pool).await?;
    handlers::dashboards::init_dashboards_schema(&pool).await?;
    handlers::geofences::init_geofences_schema(&pool).await?;

    info!("🚀 Iniciando OBDLog Rust Collector em {}:{}", config.host, config.port);

    // 3. CORS
    let cors = CorsLayer::new()
        .allow_origin(Any)
        .allow_methods(Any)
        .allow_headers(Any);

    // 4. Rotas da API
    let api_routes = Router::new()
        // Ingestão Torque Pro
        .route("/upload", get(upload::upload_handler))
        // Health
        .route("/health", get(health::health_handler))
        // Autenticação (useremail + deviceid)
        .route("/api/auth/login", post(auth::login_handler))
        .route("/api/login", post(auth::login_handler))
        // Telemetria & Veículos
        .route("/api/veiculos", get(telemetry::listar_veiculos))
        .route("/api/veiculos/:device_id/ultimo", get(telemetry::ultimo_status))
        .route("/api/veiculos/:device_id/historico", get(telemetry::historico_telemetria))
        .route("/api/veiculos/:device_id/viagens", get(telemetry::listar_viagens))
        .route("/api/veiculos/:device_id/viagens/:session_id/amostras", get(telemetry::obter_amostras_viagem))
        .route("/api/veiculos/:device_id/rota", get(telemetry::obter_rota_gps))
        .route("/api/import/batch", post(import::import_batch_handler))
        .route("/api/dtc", get(dtc::list_dtcs))
        .route("/api/dtc/:code", get(dtc::get_dtc_by_code))
        .route("/api/dashboards/catalog", get(dashboards::get_catalog))
        .route("/api/dashboards", get(dashboards::list_dashboards).post(dashboards::create_dashboard))
        .route(
            "/api/dashboards/:id",
            get(dashboards::get_dashboard)
                .put(dashboards::update_dashboard)
                .delete(dashboards::delete_dashboard),
        )
        .route("/api/geofences", get(geofences::list_geofences).post(geofences::create_geofence))
        .route(
            "/api/geofences/:id",
            put(geofences::update_geofence).delete(geofences::delete_geofence),
        )
        .route("/api/wireguard/status", get(wireguard::wireguard_status))
        .route("/api/wireguard/peer/:peer/conf", get(wireguard::get_peer_conf))
        .route("/api/wireguard/peer/:peer/qr", get(wireguard::get_peer_qr))
        .route("/api/telemetria/veiculos", get(telemetry::listar_veiculos))
        .route("/api/telemetria/veiculos/:device_id/ultimo", get(telemetry::ultimo_status))
        .route("/api/telemetria/veiculos/:device_id/historico", get(telemetry::historico_telemetria))
        .route("/api/telemetria/veiculos/:device_id/viagens", get(telemetry::listar_viagens))
        .route("/api/telemetria/veiculos/:device_id/viagens/:session_id/amostras", get(telemetry::obter_amostras_viagem))
        .route("/api/telemetria/veiculos/:device_id/rota", get(telemetry::obter_rota_gps))
        .with_state(pool.clone())
        // Pagamentos Web3
        .route("/api/pagamento/cotacao", get(payment::obter_cotacao))
        .route("/api/pagamento/confirmar", post(payment::confirmar_pagamento))
        .with_state((pool, config.clone()));

    // Wrapper que aceita rotas diretas e /OBDLog/* simultaneamente
    let app = Router::new()
        .merge(api_routes.clone())
        .nest("/OBDLog", api_routes)
        .layer(cors)
        .layer(TraceLayer::new_for_http());

    // 5. Iniciar Servidor
    let addr: SocketAddr = format!("{}:{}", config.host, config.port).parse()?;
    let listener = tokio::net::TcpListener::bind(addr).await?;
    info!("⚡ Servidor Rust rodando em http://{}", addr);

    axum::serve(
        listener,
        app.into_make_service_with_connect_info::<SocketAddr>(),
    )
    .await?;

    Ok(())
}

