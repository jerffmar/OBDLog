use std::env;

#[derive(Clone, Debug)]
pub struct Config {
    pub host: String,
    pub port: u16,
    pub database_url: String,
    pub ltc_wallet_address: String,
    pub binance_api_url: String,
    pub subscription_price_brl: f64,
    pub min_confirmations: i32,
    pub quote_slippage_margin_pct: f64,
}

impl Config {
    pub fn from_env() -> Self {
        dotenvy::dotenv().ok();

        Self {
            host: env::var("APP_HOST").unwrap_or_else(|_| "0.0.0.0".to_string()),
            port: env::var("APP_PORT")
                .ok()
                .and_then(|p| p.parse().ok())
                .unwrap_or(8080),
            database_url: env::var("DATABASE_URL").unwrap_or_else(|_| {
                "postgresql://obdlog_user:obdlog_secure_2026%23pass@127.0.0.1:5432/obdlog"
                    .to_string()
            }),
            ltc_wallet_address: env::var("LTC_WALLET_ADDRESS").unwrap_or_default(),
            binance_api_url: env::var("BINANCE_API_URL")
                .unwrap_or_else(|_| "https://api.binance.com".to_string()),
            subscription_price_brl: env::var("SUBSCRIPTION_PRICE_BRL")
                .ok()
                .and_then(|p| p.parse().ok())
                .unwrap_or(50.0),
            min_confirmations: env::var("MIN_CONFIRMATIONS")
                .ok()
                .and_then(|c| c.parse().ok())
                .unwrap_or(3),
            quote_slippage_margin_pct: env::var("QUOTE_SLIPPAGE_MARGIN_PCT")
                .ok()
                .and_then(|m| m.parse().ok())
                .unwrap_or(2.0),
        }
    }
}
