from pydantic_settings import BaseSettings, SettingsConfigDict
from typing import Optional
from pathlib import Path

ENV_PATH = Path(__file__).resolve().parent.parent.parent / ".env"

class Settings(BaseSettings):
    model_config = SettingsConfigDict(env_file=str(ENV_PATH), extra="ignore")

    # Database (PostgreSQL 16 Dedicated Container)
    DATABASE_HOST: str = "db.jerffmar.com"
    DATABASE_PORT: int = 5433
    DATABASE_NAME: str = "obdlog"
    DATABASE_USER: str = "obdlog_user"
    DATABASE_PASSWORD: str = "obdlog_secure_2026#pass"
    DATABASE_URL: str = "postgresql://obdlog_user:obdlog_secure_2026%23pass@db.jerffmar.com:5433/obdlog"

    # Server
    APP_HOST: str = "0.0.0.0"
    APP_PORT: int = 8000
    ENVIRONMENT: str = "development"
    DEBUG: bool = True

    # Web3 / Crypto
    LTC_WALLET_ADDRESS: Optional[str] = ""
    ETH_WALLET_ADDRESS: Optional[str] = ""
    BTC_WALLET_ADDRESS: Optional[str] = ""
    BLOCKCYPHER_TOKEN: Optional[str] = ""
    BINANCE_API_URL: str = "https://api.binance.com"

    # Pricing
    SUBSCRIPTION_PRICE_BRL: float = 50.00
    MIN_CONFIRMATIONS: int = 3
    QUOTE_SLIPPAGE_MARGIN_PCT: float = 2.0

settings = Settings()
