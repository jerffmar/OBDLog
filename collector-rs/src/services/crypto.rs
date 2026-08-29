use crate::config::Config;
use crate::models::CotacaoResponse;
use serde::Deserialize;
use std::sync::Mutex;
use std::time::{Duration, Instant};
use tracing::{error, info};

static CACHE: Mutex<Option<(Instant, f64)>> = Mutex::new(None);
const CACHE_TTL_SECS: u64 = 120;

#[derive(Deserialize)]
struct BinanceTicker {
    price: String,
}

pub async fn get_crypto_price_brl(config: &Config, symbol: &str) -> f64 {
    if let Ok(guard) = CACHE.lock() {
        if let Some((time, price)) = *guard {
            if time.elapsed() < Duration::from_secs(CACHE_TTL_SECS) {
                return price;
            }
        }
    }

    let url = format!("{}/api/v3/ticker/price?symbol={}", config.binance_api_url, symbol);
    let client = reqwest::Client::builder()
        .timeout(Duration::from_secs(5))
        .build();

    if let Ok(client) = client {
        if let Ok(resp) = client.get(&url).send().await {
            if let Ok(data) = resp.json::<BinanceTicker>().await {
                if let Ok(price) = data.price.parse::<f64>() {
                    info!("Cotação {symbol} atualizada: R$ {price:.2}");
                    if let Ok(mut guard) = CACHE.lock() {
                        *guard = Some((Instant::now(), price));
                    }
                    return price;
                }
            }
        }
    }

    error!("Falha ao obter cotação da Binance para {symbol}. Usando fallback.");
    450.0 // fallback LTC
}

pub async fn calculate_quote(config: &Config, moeda: &str) -> CotacaoResponse {
    let symbol = format!("{}BRL", moeda.to_uppercase());
    let preco_brl = get_crypto_price_brl(config, &symbol).await;

    let valor_plano_brl = config.subscription_price_brl;
    let valor_crypto_exato = valor_plano_brl / preco_brl;
    let margem = config.quote_slippage_margin_pct / 100.0;
    let valor_crypto_com_margem = valor_crypto_exato * (1.0 - margem);

    CotacaoResponse {
        moeda: moeda.to_uppercase(),
        preco_brl: (preco_brl * 100.0).round() / 100.0,
        valor_plano_brl,
        valor_crypto_exato: (valor_crypto_exato * 1_000_000.0).round() / 1_000_000.0,
        valor_crypto_com_margem: (valor_crypto_com_margem * 1_000_000.0).round() / 1_000_000.0,
        endereco_deposito: if config.ltc_wallet_address.is_empty() {
            "ENDERECO_CARTEIRA_NAO_CONFIGURADO".to_string()
        } else {
            config.ltc_wallet_address.clone()
        },
        expira_em_segundos: CACHE_TTL_SECS,
    }
}
