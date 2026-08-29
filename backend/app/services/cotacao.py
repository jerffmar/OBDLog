import httpx
import time
from typing import Dict, Any
from loguru import logger
from app.config import settings

_cache: Dict[str, Any] = {
    "timestamp": 0,
    "prices": {}
}
CACHE_TTL = 120  # 2 minutos

async def obter_preco_crypto(symbol: str = "LTCBRL") -> float:
    """
    Obtém preço atual do par na Binance REST API pública com cache.
    """
    now = time.time()
    if now - _cache["timestamp"] < CACHE_TTL and symbol in _cache["prices"]:
        return _cache["prices"][symbol]

    url = f"{settings.BINANCE_API_URL}/api/v3/ticker/price"
    try:
        async with httpx.AsyncClient(timeout=5.0) as client:
            resp = await client.get(url, params={"symbol": symbol})
            if resp.status_code == 200:
                data = resp.json()
                price = float(data["price"])
                _cache["prices"][symbol] = price
                _cache["timestamp"] = now
                logger.info(f"Cotação {symbol} atualizada: R$ {price:.2f}")
                return price
            else:
                logger.error(f"Erro ao obter cotação Binance: {resp.text}")
    except Exception as e:
        logger.error(f"Exceção ao consultar cotação Binance: {e}")

    # Fallback se a API falhar
    if symbol in _cache["prices"]:
        return _cache["prices"][symbol]
    
    # Preço padrão aproximado de fallback caso sem internet
    fallbacks = {"LTCBRL": 450.0, "ETHBRL": 18000.0, "BTCBRL": 350000.0}
    return fallbacks.get(symbol, 450.0)

async def calcular_cotacao_plano(moeda: str = "LTC") -> Dict[str, Any]:
    symbol = f"{moeda.upper()}BRL"
    preco_brl = await obter_preco_crypto(symbol)
    
    valor_brl = settings.SUBSCRIPTION_PRICE_BRL
    valor_crypto_exato = valor_brl / preco_brl
    
    # Adicionar margem de tolerância para oscilações durante o envio
    margem = settings.QUOTE_SLIPPAGE_MARGIN_PCT / 100.0
    valor_crypto_com_margem = valor_crypto_exato * (1.0 - margem)

    endereco_deposito = getattr(settings, f"{moeda.upper()}_WALLET_ADDRESS", "") or "ENDERECO_CARTEIRA_NAO_CONFIGURADO"

    return {
        "moeda": moeda.upper(),
        "preco_brl": round(preco_brl, 2),
        "valor_plano_brl": valor_brl,
        "valor_crypto_exato": round(valor_crypto_exato, 6),
        "valor_crypto_com_margem": round(valor_crypto_com_margem, 6),
        "endereco_deposito": endereco_deposito,
        "expira_em_segundos": CACHE_TTL
    }
