import pytest
from httpx import AsyncClient, ASGITransport
from app.main import app

@pytest.mark.asyncio
async def test_health():
    async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as ac:
        res = await ac.get("/health")
        assert res.status_code == 200
        data = res.json()
        assert data["status"] in ("healthy", "degraded")
        assert data["db_name"] == "obdlog"
        assert "db_latency_ms" in data

@pytest.mark.asyncio
async def test_torque_upload():
    async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as ac:
        params = {
            "eml": "teste@autometrics.com",
            "id": "SANDERO_2012_TEST",
            "session": "test_session_1",
            "time": 1724945000000,
            "kff100c": 3200.0,
            "kff1001": 85.0,
            "kff1005": 90.5,
            "kff1238": 14.1
        }
        res = await ac.get("/upload", params=params)
        assert res.status_code == 200
        assert res.text == "OK!"

@pytest.mark.asyncio
async def test_listar_veiculos():
    async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as ac:
        res = await ac.get("/api/telemetria/veiculos")
        assert res.status_code == 200
        data = res.json()
        assert isinstance(data, list)

@pytest.mark.asyncio
async def test_cotacao_pagamento():
    async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as ac:
        res = await ac.get("/api/pagamento/cotacao?moeda=LTC")
        assert res.status_code == 200
        data = res.json()
        assert data["moeda"] == "LTC"
        assert data["valor_plano_brl"] == 50.0
        assert data["preco_brl"] > 0
        assert data["valor_crypto_exato"] > 0

@pytest.mark.asyncio
async def test_ultimo_status_veiculo():
    async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as ac:
        res = await ac.get("/api/telemetria/veiculos/SANDERO_2012_TEST/ultimo")
        assert res.status_code == 200
        data = res.json()
        assert data["device_id"] == "SANDERO_2012_TEST"
        assert data["rpm"] == 3200.0
