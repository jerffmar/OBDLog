# Documento de Arquitetura e Planejamento: AutoMetrics (SaaS de Telemetria)

Este documento detalha o planejamento completo para construir, desenvolver localmente e monetizar a plataforma **AutoMetrics** — um SaaS de telemetria automotiva em tempo real via **Torque Pro**, utilizando **PostgreSQL 16** hospedado em um **container Docker dedicado** em `db.jerffmar.com` (porta `5433`), gerenciável pelo **pgAdmin 4** existente, e backend assíncrono em **FastAPI**.

---

## 1. Visão Geral do Produto

- **Proposta de Valor**: Dashboard web em tempo real e relatórios históricos de sensores automotivos OBD2, voltado para entusiastas automotivos, preparadores, oficinas e donos de frotas leves.
- **Origem dos Dados**: Aplicativo **Torque Pro** instalado em centrais multimídia Android (como a do Renault Sandero 2012) ou smartphones, utilizando adaptadores Bluetooth/Wi-Fi OBD2 (ELM327) e roteamento de internet via 4G/Wi-Fi.
- **Modelo de Negócio (MEI)**: Assinatura anual de **R$ 50,00**, sem intermediários tradicionais de pagamento ou taxas de gateways.
- **Recebimento Web3**: Pagamentos diretos em criptomoedas (foco em **Litecoin/LTC** por taxas irrisórias e confirmação rápida; suporte a ETH e BTC), depositados diretamente na carteira de destino e validados automaticamente via consulta à blockchain pública por **TXID**.

---

## 2. Topologia de Infraestrutura

```
┌──────────────────────────────────────────────────────────────────────────┐
│                             VEÍCULO                                      │
│  [Adaptador OBD2 ELM327] ──Bluetooth──> [Torque Pro / Central Android]  │
│                                                │                         │
│                                           HTTP GET /upload               │
└────────────────────────────────────────────────┬─────────────────────────┘
                                                 │
                                                 ▼
┌──────────────────────────────────────────────────────────────────────────┐
│                   DESENVOLVIMENTO LOCAL (Seu Computador)                 │
│                                                                          │
│  ┌─────────────────────────┐         ┌────────────────────────────────┐  │
│  │   FastAPI Ingestion     │         │       Frontend / Checkout      │  │
│  │   - GET /upload         │         │   - Landing Page               │  │
│  │   - POST /validar_pgto  │         │   - Cotação em tempo real LTC  │  │
│  │   - GET /api/telemetria │         │   - Gerador QR Code + TXID     │  │
│  │   - Port: 8000          │         │   - Port: 5500 / Live Server   │  │
│  └────────────┬────────────┘         └────────────────────────────────┘  │
│               │                                                          │
│               │ (asyncpg pool / SSL)                                     │
└───────────────┼──────────────────────────────────────────────────────────┘
                │
                ▼ (TCP 5433)
┌──────────────────────────────────────────────────────────────────────────┐
│             SERVIDOR REMOTO DE BANCO (db.jerffmar.com)                   │
│                                                                          │
│  ┌────────────────────────────────────────────────────────────────────┐  │
│  │ DOCKER CONTAINER DEDICADO: obdlog-postgres (Porta Host: 5433)      │  │
│  │                                                                    │  │
│  │  • Banco: obdlog                                                   │  │
│  │  • Usuário: obdlog_user                                            │  │
│  │  • Volume: /opt/obdlog-db/data                                     │  │
│  │                                                                    │  │
│  │  ┌─────────────────────────┐     ┌──────────────────────────────┐  │  │
│  │  │    Dados Relacionais    │     │   Séries Temporais (OBD2)    │  │  │
│  │  │  - clientes             │     │  - obd_telemetria            │  │  │
│  │  │  - dispositivos         │     │    • RPM, Speed, Temp, Volt  │  │  │
│  │  │  - assinaturas (TXID)   │     │    • Fuel, Load, GPS Lat/Lon │  │  │
│  │  │  - ingestao_log         │     │    • raw_pids (JSONB GIN)    │  │  │
│  │  │  - config               │     │    • BRIN Index (Timestamp)  │  │  │
│  │  └─────────────────────────┘     └──────────────────────────────┘  │  │
│  └───────────────────▲────────────────────────────────────────────────┘  │
│                      │                                                   │
│                      │ (Conexão interna: 127.0.0.1:5433)                 │
│  ┌───────────────────┴────────────────────────────────────────────────┐  │
│  │ pgAdmin 4 Existente (127.0.0.1:5050) -> Caddy: db.jerffmar.com     │  │
│  │ - Gerencia easydontodb (5432) e obdlog (5433)                      │  │
│  └────────────────────────────────────────────────────────────────────┘  │
└──────────────────────────────────────────────────────────────────────────┘
```

---

## 3. Stack Tecnológica

| Camada | Tecnologia | Detalhes / Justificativa |
|---|---|---|
| **Banco de Dados (Relacional + Séries Temporais)** | **PostgreSQL 16 (Docker Container)** | Container dedicado `obdlog-postgres` em `db.jerffmar.com:5433`. Unifica metadados de assinantes e telemetria automotiva de alta frequência utilizando indexação **BRIN** e colunas **JSONB** com índices GIN. Totalmente isolado do banco existente. |
| **Gerenciamento do Banco** | **pgAdmin 4 (Existente)** | Interface web já disponível em `db.jerffmar.com`. Conecta no novo container através do host `127.0.0.1` e porta `5433`. |
| **Backend / Ingestão** | **FastAPI (Python 3.12)** | Assíncrono com `asyncpg` e `httpx`. Altíssimo throughput com consumo < 40MB de RAM. Resposta em < 5ms para manter o Torque Pro transmitindo continuamente. |
| **Validação Blockchain** | **BlockCypher API / Mempool.space** | Leitura de transações públicas na rede Litecoin/Bitcoin para confirmação autônoma do pagamento via TXID. |
| **Cotação de Cripto** | **Binance Public REST API** | Cotação do par LTC/BRL em tempo real com margem de tolerância a slippage. |
| **Visualização / Dashboards** | **Dashboard Web Nativo / Grafana** | Dashboards em tempo real consumindo o PostgreSQL diretamente. |
| **Desenvolvimento Local** | **Google Antigravity IDE** | Pair-programming assistido com MCPs integrados (PostgreSQL MCP + Filesystem MCP). |

---

## 4. Conexão ao pgAdmin 4 Existente

Para gerenciar o banco `obdlog` no **pgAdmin 4** existente em `https://db.jerffmar.com`:

1. Faça login no pgAdmin 4.
2. Clique com botão direito em **Servers** > **Register** > **Server...**
3. Na aba **General**:
   - **Name**: `AutoMetrics OBDLog (Container)`
4. Na aba **Connection**:
   - **Host name/address**: `127.0.0.1`
   - **Port**: `5433`
   - **Maintenance database**: `obdlog`
   - **Username**: `obdlog_user`
   - **Password**: `obdlog_secure_2026#pass`
   - Marque **Save password?**
5. Clique em **Save**. Você terá acesso visual completo a todas as tabelas (`clientes`, `dispositivos`, `assinaturas`, `obd_telemetria`, `ingestao_log`, `config`) e views (`vw_ultimos_dados`, `vw_resumo_viagens`).

---

## 5. Catálogo de Mapeamento de PIDs (Torque Pro)

O Torque Pro envia requisições `GET /upload` com parâmetros codificados na URL. A tabela abaixo documenta o mapeamento direto para colunas no PostgreSQL:

| Parâmetro Torque Pro | Significado / Sensor | Unidade | Coluna em `obd_telemetria` | Tipo PostgreSQL |
|---|---|---|---|---|
| `eml` | E-mail do Assinante | string | lookup em `clientes(email)` | `INTEGER` (`cliente_id`) |
| `id` | Identificador do Dispositivo | string | `device_id` | `VARCHAR(255)` |
| `session` | ID da Sessão/Viagem | string | `session_id` | `VARCHAR(255)` |
| `time` | Timestamp do Envio | Epoch ms | `timestamp` | `TIMESTAMPTZ` |
| `kff100c` / `k21` | Rotação do Motor (RPM) | RPM | `rpm` | `REAL` |
| `kff1001` / `kd` | Velocidade do Veículo | km/h | `speed` | `REAL` |
| `kff1005` / `k5` | Temp. Líquido Arrefecimento | °C | `coolant_temp` | `REAL` |
| `kff1006` / `kf` | Temp. Ar de Admissão | °C | `intake_temp` | `REAL` |
| `kff1238` / `k42` | Tensão da Bateria (Módulo) | Volts | `voltage` | `REAL` |
| `kff1239` / `k2f` | Nível de Combustível | % | `fuel_level` | `REAL` |
| `kff1203` | Consumo Instantâneo | L/h | `fuel_rate` | `REAL` |
| `kff1204` / `k4` | Carga do Motor | % | `engine_load` | `REAL` |
| `kff1007` / `k11` | Posição da Borboleta (TPS) | % | `throttle_pos` | `REAL` |
| `kff1008` / `k46` | Temperatura Ambiente | °C | `ambient_temp` | `REAL` |
| `kff1006` (GPS) | Latitude GPS | Graus | `latitude` | `DOUBLE PRECISION` |
| `kff1007` (GPS) | Longitude GPS | Graus | `longitude` | `DOUBLE PRECISION` |
| *Outros `k*` / `kff*`* | Quaisquer outros PIDs extras | variado | `raw_pids` | `JSONB` |

> **IMPORTANTE**: O Torque Pro exige estritamente que o endpoint `/upload` retorne código HTTP `200` com corpo contendo a string exata **`OK!`** em texto puro (`text/plain`). Qualquer outro retorno faz o app interromper os envios.

---

## 6. Configuração dos MCPs (Model Context Protocol)

Para garantir autonomia e fluidez na execução, os seguintes MCP servers estão configurados em `~/.gemini/config/mcp_config.json`:

```json
{
  "mcpServers": {
    "postgres-obdlog": {
      "command": "npx",
      "args": [
        "-y",
        "@modelcontextprotocol/server-postgres",
        "postgresql://obdlog_user:obdlog_secure_2026%23pass@db.jerffmar.com:5433/obdlog"
      ]
    },
    "filesystem-obdlog": {
      "command": "npx",
      "args": [
        "-y",
        "@modelcontextprotocol/server-filesystem",
        "C:\\Users\\jerff\\Documents\\OBDLog"
      ]
    }
  }
}
```

---

## 7. Fases de Implementação e Planos de Execução

---

### Fase 1: Provisionamento do Container PostgreSQL Dedicado (`db.jerffmar.com:5433`) — [CONCLUÍDO]

- **Objetivo**: Subir container Docker `obdlog-postgres` isolado na porta 5433 com volume `/opt/obdlog-db/data`.
- **Ações Executadas**:
  1. Instalação do Docker e Docker Compose no servidor Ubuntu.
  2. Criação do diretório `/opt/obdlog-db/` com `docker-compose.yml` e scripts de inicialização.
  3. Deploy do container `postgres:16-alpine` mapeado para a porta host `5433:5432`.
  4. Execução do schema DDL com tabelas, índices BRIN/GIN, views e seeds.
  5. Abertura da porta 5433 no iptables e teste de conexão externa via `asyncpg`.

---

### Fase 2: Backend de Ingestão e API Core (FastAPI Local) — [CONCLUÍDO]

- **Objetivo**: Servidor FastAPI local para receber requisições do Torque Pro, processar dados de sensores e persistir no container PostgreSQL remoto.
- **Módulos Criados**:
  1. `backend/app/config.py`: Variáveis de ambiente e porta 5433.
  2. `backend/app/database.py`: Pool de conexões assíncronas com `asyncpg`.
  3. `backend/app/routers/upload.py`: Rota `GET /upload` com resposta `OK!`.
  4. `backend/app/routers/telemetria.py`: Endpoints de veículos, histórico e viagens.
  5. `backend/app/routers/health.py`: Verificação de saúde e latência do banco.

---

### Fase 3: Validador de Pagamento Web3 (Blockchain & Cotação) — [CONCLUÍDO]

- **Objetivo**: Automação de checkout cripto sem intermediários, validando pagamentos diretamente na blockchain.
- **Módulos Criados**:
  1. `backend/app/services/cotacao.py`: Client da API pública da Binance (LTC/BRL).
  2. `backend/app/services/blockchain.py`: Validador de TXID no BlockCypher e SoChain.
  3. `backend/app/routers/pagamento.py`: Endpoints `GET /api/pagamento/cotacao` e `POST /api/pagamento/confirmar`.

---

### Fase 4: Frontend de Checkout e Landing Page — [CONCLUÍDO]

- **Objetivo**: Interface moderna para apresentação do produto e checkout com QR Code e acompanhamento em tempo real.
- **Páginas Criadas**:
  1. `frontend/index.html`: Landing page com visual dark premium.
  2. `frontend/checkout.html`: Checkout com cotação LTC em tempo real e gerador de QR Code.
  3. `frontend/instrucoes.html`: Guia de configuração passo a passo do Torque Pro.

---

### Fase 5: Dashboard Web em Tempo Real — [CONCLUÍDO]

- **Objetivo**: Interface visual para exibição de mostradores, gráficos de linha temporais (RPM x Velocidade) e resumo de viagens.
- **Página Criada**:
  1. `frontend/dashboard.html`: Painel com mostradores digitais e gráficos Chart.js conectados aos endpoints da API.

---

### Fase 6: Simulador de Torque Pro — [CONCLUÍDO]

- **Objetivo**: Script para simulação contínua de telemetria OBD2 sem necessidade de estar no veículo.
- **Script Criado**:
  1. `scripts/simulador_torque.py`: Emulador de trajetos com variações realistas de RPM, velocidade, temperatura, tensão e GPS.

---

## 8. Guia de Execução e Testes Locais

```bash
# 1. Ativar ambiente virtual Python
cd backend
.\venv\Scripts\Activate.ps1

# 2. Executar testes automatizados
pytest tests/ -v

# 3. Iniciar o servidor FastAPI
uvicorn app.main:app --reload --port 8000

# 4. Em outro terminal, executar o simulador de Torque Pro
python scripts/simulador_torque.py --email teste@autometrics.com --device SANDERO_2012_TEST --interval 1.0

# 5. Abrir o Dashboard no navegador
# Abra o arquivo frontend/dashboard.html no seu navegador ou via Live Server
```
