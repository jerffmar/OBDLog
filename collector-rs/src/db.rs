use sqlx::postgres::{PgPool, PgPoolOptions};
use std::time::Duration;
use tracing::info;

pub async fn init_pool(database_url: &str) -> anyhow::Result<PgPool> {
    info!("Conectando pool PostgreSQL sqlx...");
    let pool = PgPoolOptions::new()
        .max_connections(10)
        .min_connections(2)
        .acquire_timeout(Duration::from_secs(5))
        .idle_timeout(Duration::from_secs(60))
        .connect(database_url)
        .await?;

    info!("Pool PostgreSQL conectado com sucesso!");
    Ok(pool)
}
