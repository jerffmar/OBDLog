# AutoMetrics — Plano de Arquitetura e Implementação Detalhado

## Visão Geral

Plataforma SaaS de telemetria automotiva via OBD2/Torque Pro. Coleta dados de sensores em tempo real, armazena em VictoriaMetrics (séries temporais) e PostgreSQL (dados relacionais), e exibe dashboards via Grafana. Monetização via assinatura anual (R$ 50) com pagamento em criptomoedas.

### Infraestrutura Existente

| Recurso | Detalhes |
|---------|---------|
| **Servidor DB** | `db.jerffmar.com` — Oracle VPS, 1 vCore, 956MB RAM, 97GB SSD |
| **OS** | Ubuntu 22.04 (kernel 6.8.0-1047-oracle) |
| **PostgreSQL** | 16.15 já rodando nativamente na porta 5432 |
| **Proxy Reverso** | Caddy (HTTPS automático) com `db.jerffmar.com → pgAdmin:5050` |
| **RAM Disponível** | ~434MB |
| **Disco Disponível** | ~82GB |
| **Acesso SSH** | `ubuntu@db.jerffmar.com` (chave já configurada) |
| **Banco existente** | `easydontodb` (outro projeto) |

> [!IMPORTANT]
> **Decisão: Sem Docker para o PostgreSQL.** O servidor já possui PostgreSQL 16 rodando nativamente. Com apenas ~1GB RAM, instalar Docker para encapsular o banco seria desperdício de recursos. O banco `obdlog` será criado diretamente no PostgreSQL existente.

> [!IMPORTANT]
> **Decisão: VictoriaMetrics e Grafana na VPS principal.** Como o plano original previa limites de RAM para VM (100MB) e Grafana (250MB), esses serviços devem rodar na VPS principal (se houver uma separada para a aplicação) ou em containers Docker, conforme a Fase 2. O `db.jerffmar.com` será exclusivamente o servidor de banco de dados.

---

## Arquitetura do Sistema

```mermaid
graph TB
    subgraph "Veículo"
        OBD["Adaptador OBD2"]
        TORQUE["Torque Pro<br/>(Android)"]
        WIFI["Wi-Fi / 4G"]
    end

    subgraph "Servidor Aplicação<br/>(telemetria.jerffmar.com)"
        CADDY_APP["Caddy<br/>(HTTPS + Proxy)"]
        FASTAPI["FastAPI<br/>(Uvicorn)"]
        VM["VictoriaMetrics<br/>(Séries Temporais)"]
        GRAFANA["Grafana<br/>(Dashboards)"]
    end

    subgraph "Servidor Banco de Dados<br/>(db.jerffmar.com)"
        PG["PostgreSQL 16<br/>(obdlog DB)"]
        PGADMIN["pgAdmin<br/>(Gerenciamento)"]
        CADDY_DB["Caddy<br/>(HTTPS)"]
    end

    subgraph "Blockchain"
        LTC["Litecoin Network"]
        EXPLORER["BlockCypher API"]
    end

    OBD -->|PIDs| TORQUE
    TORQUE -->|HTTP GET| WIFI
    WIFI -->|/upload| CADDY_APP
    CADDY_APP -->|/upload| FASTAPI
    CADDY_APP -->|/| GRAFANA
    FASTAPI -->|Line Protocol| VM
    FASTAPI -->|sqlx| PG
    GRAFANA -->|DataSource| VM
    FASTAPI -->|Validação TXID| EXPLORER
    LTC -->|Confirmações| EXPLORER
    CADDY_DB -->|:443| PGADMIN
```

---

## User Review Required

> [!WARNING]
> **Servidor de Aplicação**: O plano original menciona uma VPS Oracle para hospedar o FastAPI, Grafana e VictoriaMetrics. O `db.jerffmar.com` será usado APENAS como banco de dados. Confirme se existe um segundo servidor para a aplicação ou se tudo rodará no mesmo `db.jerffmar.com`.

> [!CAUTION]
> **RAM limitada**: Com ~434MB disponíveis no `db.jerffmar.com`, hospedar Grafana (~250MB) + VictoriaMetrics (~100MB) + FastAPI (~50MB) no mesmo servidor do PostgreSQL pode causar OOM. Se tudo for no mesmo servidor, precisaremos de swap agressivo e tuning cuidadoso.

---

## Open Questions

> [!IMPORTANT]
> 1. **Segundo servidor**: Existe um segundo VPS para hospedar a aplicação (FastAPI + Grafana + VictoriaMetrics), ou tudo roda no `db.jerffmar.com`?
> 2. **Domínio `telemetria.jerffmar.com`**: O DNS já aponta para algum IP? Precisa ser configurado?
> 3. **Endereço LTC**: Qual é o endereço público da carteira Litecoin para receber pagamentos?
> 4. **Docker no servidor de aplicação**: Docker já está instalado no servidor de aplicação (se diferente do db)?

---

## Etapas de Implementação

---

### Etapa 1 — Banco de Dados PostgreSQL (`db.jerffmar.com`)

**Objetivo**: Criar o banco `obdlog`, o usuário dedicado, e o schema relacional multi-tenant.

#### 1.1 — Criação do Banco e Usuário

```sql
-- Executar como postgres via SSH
CREATE USER obdlog_user WITH PASSWORD '<senha-segura>';
CREATE DATABASE obdlog OWNER obdlog_user ENCODING 'UTF8';
GRANT ALL PRIVILEGES ON DATABASE obdlog TO obdlog_user;
```

#### 1.2 — Schema Relacional

```sql
-- Tabela de clientes/assinantes
CREATE TABLE clientes (
    id              SERIAL PRIMARY KEY,
    email           VARCHAR(255) UNIQUE NOT NULL,
    nome            VARCHAR(255),
    status          VARCHAR(20) DEFAULT 'pendente' CHECK (status IN ('pendente', 'pago', 'expirado', 'cancelado')),
    plano           VARCHAR(50) DEFAULT 'anual',
    grafana_org_id  INTEGER,
    criado_em       TIMESTAMPTZ DEFAULT NOW(),
    atualizado_em   TIMESTAMPTZ DEFAULT NOW()
);

-- Tabela de dispositivos (veículos)
CREATE TABLE dispositivos (
    id              SERIAL PRIMARY KEY,
    cliente_id      INTEGER REFERENCES clientes(id) ON DELETE CASCADE,
    device_id       VARCHAR(255) NOT NULL,
    apelido         VARCHAR(255),  -- ex: "Sandero 2012"
    placa           VARCHAR(20),
    ativo           BOOLEAN DEFAULT TRUE,
    criado_em       TIMESTAMPTZ DEFAULT NOW(),
    UNIQUE(cliente_id, device_id)
);

-- Tabela de assinaturas (histórico de pagamentos)
CREATE TABLE assinaturas (
    id              SERIAL PRIMARY KEY,
    cliente_id      INTEGER REFERENCES clientes(id) ON DELETE CASCADE,
    moeda           VARCHAR(10) NOT NULL,  -- 'LTC', 'ETH', 'BTC'
    txid            VARCHAR(255) UNIQUE NOT NULL,
    valor_crypto    DECIMAL(18, 8) NOT NULL,
    valor_brl       DECIMAL(10, 2) NOT NULL,
    confirmacoes    INTEGER DEFAULT 0,
    status          VARCHAR(20) DEFAULT 'pendente' CHECK (status IN ('pendente', 'confirmado', 'rejeitado')),
    inicio          TIMESTAMPTZ,
    validade        TIMESTAMPTZ,
    criado_em       TIMESTAMPTZ DEFAULT NOW()
);

-- Tabela de log de ingestão (auditoria)
CREATE TABLE ingestao_log (
    id              BIGSERIAL PRIMARY KEY,
    cliente_id      INTEGER REFERENCES clientes(id),
    device_id       VARCHAR(255),
    pids_recebidos  INTEGER,
    ip_origem       INET,
    timestamp       TIMESTAMPTZ DEFAULT NOW()
);

-- Índices para performance
CREATE INDEX idx_clientes_email ON clientes(email);
CREATE INDEX idx_clientes_status ON clientes(status);
CREATE INDEX idx_dispositivos_device_id ON dispositivos(device_id);
CREATE INDEX idx_assinaturas_txid ON assinaturas(txid);
CREATE INDEX idx_assinaturas_status ON assinaturas(status);
CREATE INDEX idx_ingestao_log_timestamp ON ingestao_log(timestamp);
```

#### 1.3 — Configuração de Acesso Remoto

Editar `pg_hba.conf` para permitir conexões do servidor de aplicação:

```
# Em /etc/postgresql/16/main/pg_hba.conf
# Adicionar linha para o IP do servidor de aplicação
host    obdlog    obdlog_user    <IP_APP_SERVER>/32    scram-sha-256
```

Editar `postgresql.conf` para listen_addresses (já deve estar `*` pois porta 5432 escuta em `0.0.0.0`).

#### Plano de Execução
1. SSH no servidor `db.jerffmar.com`
2. Executar SQL de criação do banco/usuário via `sudo -u postgres psql`
3. Executar script de schema
4. Configurar `pg_hba.conf` se necessário
5. Recarregar PostgreSQL: `sudo systemctl reload postgresql`
6. Testar conexão remota

#### Arquivos Produzidos
- `infra/schema_obdlog.sql` — Schema completo
- `infra/setup_db.sh` — Script de provisionamento automatizado

---

### Etapa 2 — Infraestrutura Docker (Servidor de Aplicação)

**Objetivo**: Levantar VictoriaMetrics e Grafana com limites rígidos de memória.

#### 2.1 — Docker Compose

```yaml
version: "3.8"

services:
  victoriametrics:
    image: victoriametrics/victoria-metrics:latest
    container_name: obdlog-vm
    ports:
      - "127.0.0.1:8428:8428"
    volumes:
      - ./data/vm:/victoria-metrics-data
    command:
      - "-retentionPeriod=365d"
      - "-memory.allowedPercent=10"
    deploy:
      resources:
        limits:
          memory: 100M
    restart: unless-stopped

  grafana:
    image: grafana/grafana-oss:latest
    container_name: obdlog-grafana
    ports:
      - "127.0.0.1:3000:3000"
    volumes:
      - ./data/grafana:/var/lib/grafana
      - ./config/grafana/provisioning:/etc/grafana/provisioning
    environment:
      - GF_SERVER_ROOT_URL=https://telemetria.jerffmar.com
      - GF_SECURITY_ADMIN_PASSWORD=${GRAFANA_ADMIN_PASSWORD}
      - GF_USERS_ALLOW_SIGN_UP=false
      - GF_AUTH_ANONYMOUS_ENABLED=false
    deploy:
      resources:
        limits:
          memory: 250M
    restart: unless-stopped
```

#### 2.2 — Provisionamento Automático do Grafana

Criar datasource VictoriaMetrics via provisioning YAML:

```yaml
# config/grafana/provisioning/datasources/victoriametrics.yml
apiVersion: 1
datasources:
  - name: VictoriaMetrics
    type: prometheus
    access: proxy
    url: http://obdlog-vm:8428
    isDefault: true
    editable: false
```

#### Plano de Execução
1. Instalar Docker e Docker Compose no servidor de aplicação (se necessário)
2. Criar estrutura de diretórios: `data/vm`, `data/grafana`, `config/grafana/provisioning`
3. Deploy com `docker compose up -d`
4. Verificar saúde: `curl http://127.0.0.1:8428/health` e `curl http://127.0.0.1:3000/api/health`

#### Arquivos Produzidos
- `docker-compose.yml`
- `config/grafana/provisioning/datasources/victoriametrics.yml`
- `.env.example` (template de variáveis de ambiente)

---

### Etapa 3 — API de Ingestão (FastAPI)

**Objetivo**: Backend que recebe dados do Torque Pro, valida assinatura e envia ao VictoriaMetrics.

#### 3.1 — Estrutura do Projeto

```
backend/
├── app/
│   ├── __init__.py
│   ├── main.py           # App FastAPI + lifespan
│   ├── config.py          # Settings via pydantic-settings
│   ├── database.py        # Pool asyncpg para PostgreSQL
│   ├── dependencies.py    # Injeção de dependências
│   ├── routers/
│   │   ├── __init__.py
│   │   ├── upload.py      # GET /upload (Torque Pro)
│   │   ├── pagamento.py   # POST /validar_pagamento
│   │   ├── clientes.py    # CRUD de clientes (admin)
│   │   └── health.py      # GET /health
│   ├── services/
│   │   ├── __init__.py
│   │   ├── ingestao.py    # Lógica de formatação Line Protocol
│   │   ├── validador.py   # Validação de assinatura
│   │   ├── blockchain.py  # Client BlockCypher/Mempool
│   │   └── grafana.py     # Client API Grafana (criar orgs)
│   └── models/
│       ├── __init__.py
│       └── schemas.py     # Pydantic models
├── requirements.txt
├── Dockerfile
└── tests/
    ├── test_upload.py
    ├── test_pagamento.py
    └── conftest.py
```

#### 3.2 — Rota de Ingestão (`GET /upload`)

Fluxo detalhado:
1. Torque Pro envia: `GET /upload?eml=user@email.com&id=DEVICE123&kff1005=14.7&kff1006=95&...`
2. FastAPI extrai `eml` e `id` dos query params
3. Consulta PostgreSQL (pool asyncpg) para verificar:
   - Cliente existe com `status = 'pago'`
   - Assinatura válida (dentro da `validade`)
   - Dispositivo registrado (ou auto-registra se é o primeiro)
4. Se inválido → retorna `"OK!"` (Torque Pro espera isso)
5. Se válido:
   - Separa os parâmetros OBD2 (chaves `kff*`, `k*`)
   - Formata em InfluxDB Line Protocol:
     ```
     obd2_data,cliente=user@email.com,device=DEVICE123 kff1005=14.7,kff1006=95 1693000000000000000
     ```
   - POST assíncrono (httpx) para `http://127.0.0.1:8428/write`
   - Registra no `ingestao_log`
6. Retorna `"OK!"` em texto puro

#### 3.3 — Rota de Pagamento (`POST /validar_pagamento`)

```json
{
  "email": "cliente@email.com",
  "txid": "abc123def456...",
  "moeda": "LTC"
}
```

Fluxo:
1. Busca TXID na API do BlockCypher (`https://api.blockcypher.com/v1/ltc/main/txs/{txid}`)
2. Verifica: destino = endereço fixo (env var), valor ≥ cotação do plano, confirmações ≥ 3
3. Cria/atualiza registro em `assinaturas`
4. Atualiza `clientes.status = 'pago'`
5. Chama API do Grafana para criar Organização + Dashboard do cliente
6. Retorna status da operação

#### Plano de Execução
1. Criar projeto Python com virtualenv
2. Implementar `config.py` e `database.py` (conexão asyncpg ao PostgreSQL remoto)
3. Implementar rota `/upload` com testes
4. Implementar rota `/validar_pagamento` com testes
5. Implementar serviço Grafana (criar organizações automaticamente)
6. Containerizar com Dockerfile
7. Adicionar ao `docker-compose.yml`

#### Arquivos Produzidos
- Diretório `backend/` completo com todos os módulos
- `backend/requirements.txt`
- `backend/Dockerfile`
- Testes unitários

---

### Etapa 4 — Validador Web3 (Blockchain)

**Objetivo**: Módulo de confirmação de pagamentos lendo a blockchain pública.

#### 4.1 — APIs de Blockchain Suportadas

| Moeda | API Primária | API Fallback |
|-------|-------------|-------------|
| LTC | BlockCypher (`/v1/ltc/main/txs/`) | SoChain |
| ETH | Etherscan | BlockCypher |
| BTC | Mempool.space | BlockCypher |

#### 4.2 — Lógica de Validação

```python
async def validar_transacao(txid: str, moeda: str, endereco_destino: str, valor_esperado: Decimal) -> dict:
    """
    1. Buscar TX na API do explorer
    2. Verificar endereço de destino
    3. Verificar valor (com margem de 2% para taxas)
    4. Verificar confirmações >= 3
    5. Retornar resultado estruturado
    """
```

#### 4.3 — Cotação em Tempo Real

- Consultar API da Binance: `GET https://api.binance.com/api/v3/ticker/price?symbol=LTCBRL`
- Cache de 5 minutos para evitar rate limiting
- Margem de 2% para flutuação entre cotação e envio

#### Plano de Execução
1. Implementar client BlockCypher com retry e timeout
2. Implementar módulo de cotação (Binance API)
3. Implementar lógica de validação com margem
4. Worker assíncrono para verificar TXIDs pendentes periodicamente
5. Testes com TXIDs reais (testnet)

#### Arquivos Produzidos
- `backend/app/services/blockchain.py`
- `backend/app/services/cotacao.py`
- `backend/app/workers/verificar_pagamentos.py`

---

### Etapa 5 — Proxy Reverso e SSL (Caddy)

**Objetivo**: Expor a aplicação na internet com HTTPS automático.

#### 5.1 — Caddyfile do Servidor de Aplicação

```caddyfile
telemetria.jerffmar.com {
    # Rota de ingestão Torque Pro
    handle /upload* {
        reverse_proxy 127.0.0.1:8000
    }

    # API REST
    handle /api/* {
        reverse_proxy 127.0.0.1:8000
    }

    # Grafana (dashboard principal)
    handle {
        reverse_proxy 127.0.0.1:3000
    }
}
```

#### 5.2 — Caddyfile do Servidor de Banco (atualizado)

```caddyfile
db.jerffmar.com {
    reverse_proxy 127.0.0.1:5050
}
```

> [!NOTE]
> O Caddy já está instalado no `db.jerffmar.com` e gerencia SSL automaticamente via Let's Encrypt. O mesmo padrão será usado no servidor de aplicação (se separado).

#### Plano de Execução
1. Configurar DNS para `telemetria.jerffmar.com`
2. Instalar Caddy no servidor de aplicação (se necessário)
3. Criar Caddyfile
4. Testar HTTPS e rotas
5. Verificar que Torque Pro consegue acessar `/upload` via HTTPS

---

### Etapa 6 — Página de Vendas e Checkout Cripto

**Objetivo**: Landing page para captação de clientes e checkout com pagamento em criptomoeda.

#### 6.1 — Funcionalidades

- **Landing page**: Apresentação do produto, preço, features
- **Cadastro**: Formulário com email + dados do veículo
- **Checkout**: 
  - Consulta cotação em tempo real
  - Exibe valor exato em LTC/ETH/BTC
  - Exibe QR Code do endereço + valor
  - Campo para colar TXID
- **Status**: Página de acompanhamento do pagamento (polling da blockchain)
- **Pós-pagamento**: Instruções de configuração do Torque Pro

#### 6.2 — Stack do Frontend

- HTML + CSS + JavaScript vanilla (sem framework)
- Design moderno, dark mode, responsivo
- Componentes: Hero, Pricing, Checkout, Status Tracker

#### Plano de Execução
1. Design da landing page
2. Implementar checkout com cotação em tempo real
3. Gerador de QR Code (client-side)
4. Polling de status do pagamento
5. Página de instruções pós-pagamento

#### Arquivos Produzidos
- `frontend/index.html`
- `frontend/checkout.html`
- `frontend/styles.css`
- `frontend/app.js`

---

### Etapa 7 — Dashboard Grafana Multi-Tenant

**Objetivo**: Configurar Grafana com dashboards automatizados por cliente.

#### 7.1 — Template de Dashboard

Dashboard padrão incluindo:
- **RPM** (kff100C) — Gauge + gráfico temporal
- **Velocidade** (kff1001) — Gauge + gráfico temporal  
- **Temperatura do Motor** (kff1005) — Gauge com alertas
- **Voltagem da Bateria** (kff1238) — Gauge
- **Consumo Instantâneo** (kff1203) — Gráfico
- **Mapa de Viagens** (kff1006/kff1007 — lat/lon se disponível) — Geomap

#### 7.2 — Automação via API Grafana

```python
async def provisionar_cliente(email: str, org_name: str):
    """
    1. POST /api/orgs → criar organização
    2. POST /api/orgs/{id}/users → adicionar viewer
    3. POST /api/dashboards/db → importar template
    4. Configurar datasource com filtro por tag email
    """
```

#### Plano de Execução
1. Criar template JSON do dashboard
2. Implementar serviço de provisionamento automático
3. Testar fluxo completo: pagamento → org → dashboard
4. Configurar alertas (temperatura > 110°C, voltagem < 12V)

#### Arquivos Produzidos
- `config/grafana/dashboards/obd2_template.json`
- `backend/app/services/grafana.py`

---

### Etapa 8 — Testes, Monitoramento e Deploy

**Objetivo**: Garantir estabilidade e observabilidade.

#### 8.1 — Testes

| Tipo | Ferramenta | Cobertura |
|------|-----------|-----------|
| Unitários | pytest | Services, validators |
| Integração | pytest + httpx | Rotas FastAPI |
| E2E | Script simulando Torque Pro | Fluxo completo upload → VM |
| Carga | locust | Simular 50+ veículos simultâneos |

#### 8.2 — Monitoramento

- **Health checks**: `/health` no FastAPI, `/health` no VictoriaMetrics
- **Logs**: stdout + arquivo com rotação (loguru)
- **Alertas Grafana**: CPU > 80%, RAM > 90%, disco > 85%
- **Uptime**: Cron job verificando endpoints a cada 5 minutos

#### 8.3 — Deploy Automatizado

Script de deploy que:
1. Puxa últimas mudanças do Git
2. Rebuild containers (se necessário)
3. Roda migrations do banco
4. Restart serviços
5. Verifica health checks

#### Plano de Execução
1. Escrever testes unitários para cada serviço
2. Criar script E2E simulando Torque Pro
3. Configurar alertas no Grafana
4. Criar script de deploy (`deploy.sh`)
5. Documentar runbook operacional

---

## MCP Servers Necessários

Para dar fluidez ao desenvolvimento, os seguintes MCP servers serão configurados:

### MCP 1 — PostgreSQL (`mcp-postgres`)

Acesso direto ao banco `obdlog` para queries, inspeção de schema, e debugging.

```json
{
  "mcpServers": {
    "postgres-obdlog": {
      "command": "npx",
      "args": ["-y", "@modelcontextprotocol/server-postgres", "postgresql://obdlog_user:<senha>@db.jerffmar.com:5432/obdlog"]
    }
  }
}
```

**Uso**: Consultar tabelas, testar queries, verificar dados inseridos, debugar schema.

### MCP 2 — SSH Server (`mcp-ssh`)

Acesso SSH ao servidor `db.jerffmar.com` para administração remota.

> [!NOTE]
> Como o SSH já funciona via chave, podemos executar comandos remotos diretamente pelo terminal. Um MCP SSH é opcional mas pode agilizar operações repetitivas.

### MCP 3 — Filesystem (`mcp-filesystem`)

Acesso ao diretório do projeto para leitura/escrita de arquivos.

```json
{
  "mcpServers": {
    "filesystem-obdlog": {
      "command": "npx",
      "args": ["-y", "@modelcontextprotocol/server-filesystem", "C:\\Users\\jerff\\Documents\\OBDLog"]
    }
  }
}
```

---

## Estrutura Final do Projeto

```
OBDLog/
├── main.md                         # Este documento (plano mestre)
├── .env                            # Variáveis de ambiente (NÃO commitar)
├── .env.example                    # Template
├── docker-compose.yml              # VM + Grafana + FastAPI
│
├── backend/                        # FastAPI (Python)
│   ├── app/
│   │   ├── main.py
│   │   ├── config.py
│   │   ├── database.py
│   │   ├── routers/
│   │   │   ├── upload.py
│   │   │   ├── pagamento.py
│   │   │   ├── clientes.py
│   │   │   └── health.py
│   │   ├── services/
│   │   │   ├── ingestao.py
│   │   │   ├── validador.py
│   │   │   ├── blockchain.py
│   │   │   ├── cotacao.py
│   │   │   └── grafana.py
│   │   ├── workers/
│   │   │   └── verificar_pagamentos.py
│   │   └── models/
│   │       └── schemas.py
│   ├── requirements.txt
│   ├── Dockerfile
│   └── tests/
│
├── frontend/                       # Landing page + Checkout
│   ├── index.html
│   ├── checkout.html
│   ├── styles.css
│   └── app.js
│
├── infra/                          # Scripts de infraestrutura
│   ├── schema_obdlog.sql
│   ├── setup_db.sh
│   ├── deploy.sh
│   └── Caddyfile
│
├── config/
│   └── grafana/
│       ├── provisioning/
│       │   └── datasources/
│       │       └── victoriametrics.yml
│       └── dashboards/
│           └── obd2_template.json
│
└── data/                           # Volumes Docker (gitignored)
    ├── vm/
    └── grafana/
```

---

## Verification Plan

### Automated Tests
```bash
# Testes unitários do backend
cd backend && pytest tests/ -v

# Teste de conexão com PostgreSQL
python -c "import asyncpg; asyncio.run(asyncpg.connect('postgresql://obdlog_user:***@db.jerffmar.com:5432/obdlog'))"

# Teste E2E simulando Torque Pro
curl "https://telemetria.jerffmar.com/upload?eml=teste@email.com&id=TEST001&kff100C=3500&kff1005=92"
```

### Manual Verification
- Verificar que o Torque Pro consegue enviar dados para `/upload`
- Confirmar que dados aparecem no Grafana em tempo real
- Testar fluxo completo de pagamento (testnet LTC)
- Stress test com múltiplos clientes simultâneos

---

## Cronograma Estimado

| Etapa | Descrição | Duração |
|-------|-----------|---------|
| 1 | Banco de Dados PostgreSQL | 1-2 horas |
| 2 | Infraestrutura Docker (VM + Grafana) | 2-3 horas |
| 3 | API de Ingestão (FastAPI) | 4-6 horas |
| 4 | Validador Web3 | 3-4 horas |
| 5 | Proxy Reverso e SSL | 1 hora |
| 6 | Página de Vendas | 4-6 horas |
| 7 | Dashboard Grafana | 3-4 horas |
| 8 | Testes e Deploy | 2-3 horas |
| **Total** | | **~20-29 horas** |
