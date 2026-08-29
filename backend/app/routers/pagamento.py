from fastapi import APIRouter, HTTPException, Query
from datetime import datetime, timedelta, timezone
from app.database import db
from app.config import settings
from app.models.schemas import CotacaoResponse, ConfirmarPagamentoRequest, ConfirmarPagamentoResponse
from app.services.cotacao import calcular_cotacao_plano
from app.services.blockchain import consultar_tx_ltc
from loguru import logger

router = APIRouter(prefix="/api/pagamento", tags=["Pagamento Web3"])

@router.get("/cotacao", response_model=CotacaoResponse)
async def obter_cotacao(moeda: str = Query("LTC", pattern="^(LTC|ETH|BTC)$")):
    """
    Retorna a cotação em tempo real e o valor exato em cripto para assinatura anual.
    """
    cotacao = await calcular_cotacao_plano(moeda)
    return CotacaoResponse(**cotacao)

@router.post("/confirmar", response_model=ConfirmarPagamentoResponse)
async def confirmar_pagamento(req: ConfirmarPagamentoRequest):
    """
    Valida a transação na blockchain pelo TXID e libera a assinatura do cliente.
    """
    # 1. Verificar se TXID já foi utilizado
    existe = await db.fetchrow("SELECT id, status FROM assinaturas WHERE txid = $1", req.txid)
    if existe and existe["status"] == "confirmado":
        return ConfirmarPagamentoResponse(
            sucesso=True,
            status="confirmado",
            mensagem="Assinatura já confirmada para este TXID",
            confirmacoes=3
        )

    # 2. Consultar Blockchain
    sucesso_tx, info_tx = await consultar_tx_ltc(req.txid)
    if not sucesso_tx:
        raise HTTPException(
            status_code=400,
            detail=f"Não foi possível localizar o TXID na rede {req.moeda}: {info_tx.get('erro')}"
        )

    confirmacoes = info_tx.get("confirmations", 0)
    valor_recebido = info_tx.get("valor_recebido", 0.0)

    # Obter valor esperado com tolerância
    cotacao = await calcular_cotacao_plano(req.moeda)
    valor_esperado = cotacao["valor_crypto_com_margem"]

    if valor_recebido < valor_esperado and valor_recebido > 0:
        logger.warning(f"Valor insuficiente para TXID {req.txid}: recebido={valor_recebido}, esperado={valor_esperado}")

    # Determinar status
    status = "confirmado" if confirmacoes >= settings.MIN_CONFIRMATIONS else "confirmando"
    agora = datetime.now(timezone.utc)
    validade = agora + timedelta(days=365) if status == "confirmado" else None

    # 3. Atualizar/Inserir cliente
    cliente = await db.fetchrow(
        """
        INSERT INTO clientes (email, status, atualizado_em)
        VALUES ($1, $2, $3)
        ON CONFLICT (email) DO UPDATE SET
            status = CASE WHEN EXCLUDED.status = 'confirmado' THEN 'pago' ELSE clientes.status END,
            atualizado_em = EXCLUDED.atualizado_em
        RETURNING id
        """,
        req.email,
        "pago" if status == "confirmado" else "pendente",
        agora
    )

    cliente_id = cliente["id"]

    # 4. Registrar assinatura
    await db.execute(
        """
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
        """,
        cliente_id,
        req.moeda.upper(),
        req.txid,
        valor_recebido,
        settings.SUBSCRIPTION_PRICE_BRL,
        cotacao["endereco_deposito"],
        confirmacoes,
        status,
        agora if status == "confirmado" else None,
        validade,
        agora
    )

    msg = "Pagamento confirmado com sucesso! Assinatura ativada por 1 ano." if status == "confirmado" else f"Transação encontrada com {confirmacoes} confirmação(ões). Aguarde a confirmação de 3 blocos."

    return ConfirmarPagamentoResponse(
        sucesso=True,
        status=status,
        mensagem=msg,
        confirmacoes=confirmacoes,
        cliente_id=cliente_id,
        validade=validade
    )
