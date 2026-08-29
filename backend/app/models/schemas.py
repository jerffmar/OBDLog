from pydantic import BaseModel, EmailStr, Field
from typing import Optional, Dict, Any, List
from datetime import datetime

class ClienteCreate(BaseModel):
    email: EmailStr
    nome: Optional[str] = None
    apelido_veiculo: Optional[str] = "Meu Veículo"
    marca: Optional[str] = None
    modelo: Optional[str] = None
    ano: Optional[int] = None

class ClienteResponse(BaseModel):
    id: int
    email: str
    nome: Optional[str]
    status: str
    plano: str
    criado_em: datetime

class CotacaoResponse(BaseModel):
    moeda: str
    preco_brl: float
    valor_plano_brl: float
    valor_crypto_exato: float
    valor_crypto_com_margem: float
    endereco_deposito: str
    expira_em_segundos: int

class ConfirmarPagamentoRequest(BaseModel):
    email: EmailStr
    txid: str
    moeda: str = "LTC"

class ConfirmarPagamentoResponse(BaseModel):
    sucesso: bool
    status: str
    mensagem: str
    confirmacoes: int
    cliente_id: Optional[int] = None
    validade: Optional[datetime] = None

class TelemetriaPonto(BaseModel):
    timestamp: datetime
    rpm: Optional[float]
    speed: Optional[float]
    coolant_temp: Optional[float]
    voltage: Optional[float]
    fuel_level: Optional[float]
    fuel_rate: Optional[float]
    engine_load: Optional[float]
    throttle_pos: Optional[float]
    latitude: Optional[float]
    longitude: Optional[float]

class VeiculoStatusResponse(BaseModel):
    device_id: str
    cliente_email: str
    apelido: Optional[str]
    ultimo_contato: Optional[datetime]
    rpm: Optional[float]
    speed: Optional[float]
    coolant_temp: Optional[float]
    voltage: Optional[float]
    fuel_level: Optional[float]
    latitude: Optional[float]
    longitude: Optional[float]
