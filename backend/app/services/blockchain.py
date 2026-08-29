import httpx
from typing import Dict, Any, Tuple
from loguru import logger
from app.config import settings

async def consultar_tx_ltc(txid: str) -> Tuple[bool, Dict[str, Any]]:
    """
    Consulta uma transação LTC no BlockCypher ou SoChain.
    """
    # 1. BlockCypher API
    url = f"https://api.blockcypher.com/v1/ltc/main/txs/{txid}"
    params = {}
    if settings.BLOCKCYPHER_TOKEN:
        params["token"] = settings.BLOCKCYPHER_TOKEN

    try:
        async with httpx.AsyncClient(timeout=8.0) as client:
            resp = await client.get(url, params=params)
            if resp.status_code == 200:
                data = resp.json()
                confirmations = data.get("confirmations", 0)
                outputs = data.get("outputs", [])
                
                # Somar valores enviados para o endereço destino
                valor_total_satoshis = sum(
                    out.get("value", 0)
                    for out in outputs
                    if settings.LTC_WALLET_ADDRESS in out.get("addresses", [])
                )
                valor_ltc = valor_total_satoshis / 1e8

                return True, {
                    "confirmations": confirmations,
                    "valor_recebido": valor_ltc,
                    "detalhes": data
                }
            else:
                logger.warning(f"BlockCypher retornou HTTP {resp.status_code}: {resp.text}")
    except Exception as e:
        logger.error(f"Erro ao consultar BlockCypher: {e}")

    # 2. Fallback: SoChain API
    try:
        url_fallback = f"https://sochain.com/api/v2/get_tx/LTC/{txid}"
        async with httpx.AsyncClient(timeout=8.0) as client:
            resp = await client.get(url_fallback)
            if resp.status_code == 200:
                data = resp.json().get("data", {})
                confirmations = data.get("confirmations", 0)
                outputs = data.get("outputs", [])
                valor_total = sum(
                    float(out.get("value", 0))
                    for out in outputs
                    if out.get("address") == settings.LTC_WALLET_ADDRESS
                )
                return True, {
                    "confirmations": confirmations,
                    "valor_recebido": valor_total,
                    "detalhes": data
                }
    except Exception as e:
        logger.error(f"Erro no fallback SoChain: {e}")

    return False, {"erro": "Transação não encontrada ou erro de rede"}
