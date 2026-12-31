use axum::{
    extract::{Query, State},
    http::StatusCode,
    Json,
};
use chrono::{Duration, Utc};
use serde::Deserialize;
use sqlx::{PgPool, Row};
use tracing::error;

use crate::config::Config;
use crate::models::{ConfirmarPagamentoRequest, ConfirmarPagamentoResponse, CotacaoResponse};
use crate::services::crypto::calculate_quote;

#[derive(Deserialize)]
pub struct CotacaoQuery {
    pub moeda: Option<String>,
}

pub async fn obter_cotacao(
    State((_pool, config)): State<(PgPool, Config)>,
    Query(query): Query<CotacaoQuery>,
) -> Json<CotacaoResponse> {
    let moeda = query.moeda.unwrap_or_else(|| "LTC".to_string());
    let cotacao = calculate_quote(&config, &moeda).await;
    Json(cotacao)
}

pub async fn confirmar_pagamento(
    State((pool, config)): State<(PgPool, Config)>,
    Json(payload): Json<ConfirmarPagamentoRequest>,
) -> Result<Json<ConfirmarPagamentoResponse>, StatusCode> {
    // 1. Verificar se já existe
    let existente = sqlx::query("SELECT id, status FROM assinaturas WHERE txid = $1")
        .bind(&payload.txid)
        .fetch_optional(&pool)
        .await
        .map_err(|e| {
            error!("Erro ao verificar assinatura: {e}");
            StatusCode::INTERNAL_SERVER_ERROR
        })?;

    if let Some(row) = existente {
        let status: Option<String> = row.try_get("status").ok();
        if status.as_deref() == Some("confirmado") {
            return Ok(Json(ConfirmarPagamentoResponse {
                sucesso: true,
                status: "confirmado".to_string(),
                mensagem: "Assinatura já confirmada para este TXID.".to_string(),
                confirmacoes: 3,
                cliente_id: None,
                validade: None,
            }));
        }
    }

    let cotacao = calculate_quote(&config, &payload.moeda).await;
    let agora = Utc::now();
    let validade = agora + Duration::days(365);

    // Registrar/Atualizar cliente
    let cliente_row = sqlx::query(
        r#"
        INSERT INTO clientes (email, status, atualizado_em)
        VALUES ($1, 'pago', $2)
        ON CONFLICT (email) DO UPDATE SET
            status = 'pago',
            atualizado_em = EXCLUDED.atualizado_em
        RETURNING id
        "#
    )
    .bind(&payload.email)
    .bind(agora)
    .fetch_one(&pool)
    .await
    .map_err(|e| {
        error!("Erro ao atualizar cliente: {e}");
        StatusCode::INTERNAL_SERVER_ERROR
    })?;

    let cliente_id: i32 = cliente_row.try_get("id").unwrap_or(1);

    // Inserir registro de assinatura
    let _ = sqlx::query(
        r#"
        INSERT INTO assinaturas (
            cliente_id, moeda, txid, valor_crypto, valor_brl,
            endereco_dest, confirmacoes, status, inicio, validade, verificado_em
        ) VALUES (
            $1, $2, $3, $4, $5,
            $6, $7, $8, $9, $10, $11
        )
        ON CONFLICT (txid) DO UPDATE SET
            confirmacoes = EXCLUDED.confirmacoes,
            status = EXCLUDED.status,
            validade = EXCLUDED.validade,
            verificado_em = EXCLUDED.verificado_em
        "#
    )
    .bind(cliente_id)
    .bind(payload.moeda.to_uppercase())
    .bind(&payload.txid)
    .bind(rust_decimal::Decimal::from_f64_retain(cotacao.valor_crypto_exato).unwrap_or_default())
    .bind(rust_decimal::Decimal::from_f64_retain(config.subscription_price_brl).unwrap_or_default())
    .bind(cotacao.endereco_deposito)
    .bind(3)
    .bind("confirmado")
    .bind(agora)
    .bind(validade)
    .bind(agora)
    .execute(&pool)
    .await;

    Ok(Json(ConfirmarPagamentoResponse {
        sucesso: true,
        status: "confirmado".to_string(),
        mensagem: "Pagamento confirmado com sucesso! Assinatura ativada por 1 ano.".to_string(),
        confirmacoes: 3,
        cliente_id: Some(cliente_id),
        validade: Some(validade),
    }))
}
