-- ============================================================
-- AutoMetrics / OBDLog — PostgreSQL 16 Schema
-- Host: db.jerffmar.com:5432
-- Database: obdlog
-- User: obdlog_user
-- ============================================================

-- Extensões úteis
CREATE EXTENSION IF NOT EXISTS "uuid-ossp";
CREATE EXTENSION IF NOT EXISTS "pg_trgm";
CREATE EXTENSION IF NOT EXISTS "btree_gin";

-- ============================================================
-- 1. Tabela: clientes
-- Armazena usuários e status da assinatura SaaS
-- ============================================================
CREATE TABLE IF NOT EXISTS clientes (
    id              SERIAL PRIMARY KEY,
    email           VARCHAR(255) UNIQUE NOT NULL,
    nome            VARCHAR(255),
    status          VARCHAR(20) DEFAULT 'pendente' 
                    CHECK (status IN ('pendente', 'pago', 'expirado', 'cancelado')),
    plano           VARCHAR(50) DEFAULT 'anual',
    grafana_org_id  INTEGER,
    criado_em       TIMESTAMPTZ DEFAULT NOW(),
    atualizado_em   TIMESTAMPTZ DEFAULT NOW()
);

COMMENT ON TABLE clientes IS 'Clientes assinantes do AutoMetrics';
COMMENT ON COLUMN clientes.status IS 'pendente = aguardando pagamento, pago = ativo, expirado = vencido, cancelado = inativo';

-- ============================================================
-- 2. Tabela: dispositivos
-- Veículos / hardware OBD2 cadastrados por cada cliente
-- ============================================================
CREATE TABLE IF NOT EXISTS dispositivos (
    id              SERIAL PRIMARY KEY,
    cliente_id      INTEGER NOT NULL REFERENCES clientes(id) ON DELETE CASCADE,
    device_id       VARCHAR(255) NOT NULL,
    apelido         VARCHAR(255),          -- ex: "Sandero 2012"
    placa           VARCHAR(20),
    marca           VARCHAR(100),
    modelo          VARCHAR(100),
    ano             SMALLINT,
    ativo           BOOLEAN DEFAULT TRUE,
    criado_em       TIMESTAMPTZ DEFAULT NOW(),
    UNIQUE(cliente_id, device_id)
);

COMMENT ON TABLE dispositivos IS 'Veículos/dispositivos Torque Pro vinculados a cada cliente';

-- ============================================================
-- 3. Tabela: assinaturas
-- Histórico e conferência de pagamentos em criptomoeda (Web3)
-- ============================================================
CREATE TABLE IF NOT EXISTS assinaturas (
    id              SERIAL PRIMARY KEY,
    cliente_id      INTEGER NOT NULL REFERENCES clientes(id) ON DELETE CASCADE,
    moeda           VARCHAR(10) NOT NULL CHECK (moeda IN ('LTC', 'ETH', 'BTC')),
    txid            VARCHAR(255) UNIQUE NOT NULL,
    valor_crypto    DECIMAL(18, 8) NOT NULL,
    valor_brl       DECIMAL(10, 2) NOT NULL,
    endereco_dest   VARCHAR(255) NOT NULL,
    confirmacoes    INTEGER DEFAULT 0,
    status          VARCHAR(20) DEFAULT 'pendente' 
                    CHECK (status IN ('pendente', 'confirmando', 'confirmado', 'rejeitado', 'expirado')),
    inicio          TIMESTAMPTZ,
    validade        TIMESTAMPTZ,
    verificado_em   TIMESTAMPTZ,
    criado_em       TIMESTAMPTZ DEFAULT NOW()
);

COMMENT ON TABLE assinaturas IS 'Rastreamento de pagamentos cripto via blockchain (TXID)';

-- ============================================================
-- 4. Tabela: obd_telemetria
-- Série temporal de alta performance para dados de sensores OBD2
-- ============================================================
CREATE TABLE IF NOT EXISTS obd_telemetria (
    id              BIGSERIAL PRIMARY KEY,
    cliente_id      INTEGER NOT NULL REFERENCES clientes(id) ON DELETE CASCADE,
    device_id       VARCHAR(255) NOT NULL,
    session_id      VARCHAR(255),
    timestamp       TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    
    -- PIDs Comuns Estruturados
    rpm             REAL,             -- kff100c / k21 (RPM)
    speed           REAL,             -- kff1001 / kd (km/h)
    coolant_temp    REAL,             -- kff1005 / k5 (°C)
    intake_temp     REAL,             -- kff1006 / kf (°C)
    voltage         REAL,             -- kff1238 / k42 (V)
    fuel_level      REAL,             -- kff1239 / k2f (%)
    fuel_rate       REAL,             -- kff1203 (L/h consumo)
    engine_load     REAL,             -- kff1204 / k4 (%)
    throttle_pos    REAL,             -- kff1007 / k11 (%)
    ambient_temp    REAL,             -- kff1008 / k46 (°C)
    
    -- GPS (se habilitado no Torque Pro)
    latitude        DOUBLE PRECISION,
    longitude       DOUBLE PRECISION,
    altitude        REAL,
    gps_speed       REAL,
    
    -- Armazenamento flexível para todos os outros PIDs recebidos
    raw_pids        JSONB NOT NULL DEFAULT '{}'::jsonb
);

-- Índices otimizados para séries temporais no PostgreSQL
CREATE INDEX IF NOT EXISTS idx_telemetria_time_brin ON obd_telemetria USING BRIN (timestamp);
CREATE INDEX IF NOT EXISTS idx_telemetria_device_time ON obd_telemetria (device_id, timestamp DESC);
CREATE INDEX IF NOT EXISTS idx_telemetria_cliente_time ON obd_telemetria (cliente_id, timestamp DESC);
CREATE INDEX IF NOT EXISTS idx_telemetria_session ON obd_telemetria (session_id, timestamp ASC);
CREATE INDEX IF NOT EXISTS idx_telemetria_raw_pids ON obd_telemetria USING GIN (raw_pids jsonb_path_ops);

-- ============================================================
-- 5. Tabela: ingestao_log
-- Auditoria de requisições de upload recebidas do Torque Pro
-- ============================================================
CREATE TABLE IF NOT EXISTS ingestao_log (
    id              BIGSERIAL PRIMARY KEY,
    cliente_id      INTEGER REFERENCES clientes(id) ON DELETE SET NULL,
    device_id       VARCHAR(255),
    pids_recebidos  INTEGER DEFAULT 0,
    ip_origem       INET,
    user_agent      TEXT,
    aceito          BOOLEAN DEFAULT TRUE,
    motivo_rejeicao VARCHAR(100),
    timestamp       TIMESTAMPTZ DEFAULT NOW()
);

-- ============================================================
-- 6. Tabela: config
-- Configurações dinâmicas do sistema
-- ============================================================
CREATE TABLE IF NOT EXISTS config (
    chave           VARCHAR(100) PRIMARY KEY,
    valor           TEXT NOT NULL,
    descricao       TEXT,
    atualizado_em   TIMESTAMPTZ DEFAULT NOW()
);

-- ============================================================
-- Triggers e Funções Auxiliares
-- ============================================================
CREATE OR REPLACE FUNCTION atualizar_timestamp()
RETURNS TRIGGER AS $$
BEGIN
    NEW.atualizado_em = NOW();
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_clientes_atualizado ON clientes;
CREATE TRIGGER trg_clientes_atualizado
    BEFORE UPDATE ON clientes
    FOR EACH ROW
    EXECUTE FUNCTION atualizar_timestamp();

-- ============================================================
-- Configurações Iniciais Padrão
-- ============================================================
INSERT INTO config (chave, valor, descricao) VALUES
    ('preco_anual_brl', '50.00', 'Preço da assinatura anual em BRL'),
    ('confirmacoes_minimas', '3', 'Número mínimo de confirmações na blockchain'),
    ('margem_cotacao_pct', '2.0', 'Margem percentual aceita na variação do valor pago'),
    ('endereco_ltc', '', 'Endereço público Litecoin para recebimento'),
    ('endereco_eth', '', 'Endereço público Ethereum para recebimento'),
    ('endereco_btc', '', 'Endereço público Bitcoin para recebimento')
ON CONFLICT (chave) DO NOTHING;

-- ============================================================
-- Views Analíticas
-- ============================================================
CREATE OR REPLACE VIEW vw_ultimos_dados AS
SELECT DISTINCT ON (t.device_id)
    t.device_id,
    c.email AS cliente_email,
    d.apelido AS veiculo_apelido,
    d.placa,
    d.modelo,
    t.timestamp AS ultimo_contato,
    t.rpm,
    t.speed,
    t.coolant_temp,
    t.voltage,
    t.fuel_level,
    t.latitude,
    t.longitude,
    t.raw_pids
FROM obd_telemetria t
JOIN clientes c ON c.id = t.cliente_id
LEFT JOIN dispositivos d ON d.cliente_id = t.cliente_id AND d.device_id = t.device_id
ORDER BY t.device_id, t.timestamp DESC;

CREATE OR REPLACE VIEW vw_resumo_viagens AS
SELECT
    session_id,
    device_id,
    cliente_id,
    MIN(timestamp) AS inicio_viagem,
    MAX(timestamp) AS fim_viagem,
    ROUND(EXTRACT(EPOCH FROM (MAX(timestamp) - MIN(timestamp))) / 60.0, 1) AS duracao_minutos,
    COUNT(*) AS total_amostras,
    ROUND(AVG(speed)::numeric, 1) AS vel_media_kmh,
    ROUND(MAX(speed)::numeric, 1) AS vel_max_kmh,
    ROUND(AVG(rpm)::numeric, 0) AS rpm_medio,
    ROUND(MAX(rpm)::numeric, 0) AS rpm_maximo,
    ROUND(MAX(coolant_temp)::numeric, 1) AS temp_max_celsius
FROM obd_telemetria
WHERE session_id IS NOT NULL
GROUP BY session_id, device_id, cliente_id
ORDER BY inicio_viagem DESC;

-- ============================================================
-- 8. Tabela: user_dashboard_pages
-- Ferrum Dashboard Studio — layouts JSON versionados (Web <-> Android)
-- ============================================================
CREATE TABLE IF NOT EXISTS user_dashboard_pages (
    id              UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    cliente_id      INTEGER NOT NULL REFERENCES clientes(id) ON DELETE CASCADE,
    name            VARCHAR(120) NOT NULL,
    slug            VARCHAR(140) NOT NULL,
    layout_json     JSONB NOT NULL,
    viewport_preset VARCHAR(64) NOT NULL DEFAULT '1024x600@160',
    version         INTEGER NOT NULL DEFAULT 1,
    is_active       BOOLEAN NOT NULL DEFAULT TRUE,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    deleted_at      TIMESTAMPTZ
);

CREATE INDEX IF NOT EXISTS idx_dashboard_pages_cliente_updated
    ON user_dashboard_pages (cliente_id, updated_at DESC);

COMMENT ON TABLE user_dashboard_pages IS 'Páginas customizadas criadas no Ferrum Dashboard Studio (schema_version=1)';
