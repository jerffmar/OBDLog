# Documento de Arquitetura e Planejamento: AutoMetrics (SaaS de Telemetria)

Este documento detalha o planejamento completo e a infraestrutura em produção da plataforma **AutoMetrics** — um SaaS de telemetria automotiva em tempo real via **Torque Pro**, com API de alto desempenho em **Rust (Axum + Tokio + sqlx + rustls)** e **PostgreSQL 16 Nativo** hospedado em `db.jerffmar.com` (porta padrão `5432`).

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
│                                           HTTPS GET /OBDLog/upload       │
└────────────────────────────────────────────────┬─────────────────────────┘
                                                 │
                        ┌────────────────────────┴────────────────────────┐
                        │                                                 │
                        ▼                                                 ▼
┌──────────────────────────────────────────────┐  ┌──────────────────────────────────────────────┐
│       SERVIDOR WEB / APP (node0.jerffmar.com) │  │       SERVIDOR DE BANCO (db.jerffmar.com)    │
│                                              │  │                                              │
│  ┌────────────────────────────────────────┐  │  │  ┌────────────────────────────────────────┐  │
│  │ Caddy Web Server (SSL Let's Encrypt)   │  │  │  │ Caddy Web Server (SSL Let's Encrypt)   │  │
│  │  • / (Landing / Login / Dashboard)     │  │  │  │  • / (pgAdmin 4 Nativo -> 127.0.0.1:5050│  │
│  │  • /OBDLog/* /api/* /upload -> Rust    │  │  │  │  • /OBDLog/* -> Coletor Rust Local     │  │
│  └──────────────────┬─────────────────────┘  │  │  └────────────────────────────────────────┘  │
│                     │                        │  │                                              │
│  ┌──────────────────▼─────────────────────┐  │  │  ┌────────────────────────────────────────┐  │
│  │ obdlog-collector (Rust Axum Service)   │  │  │  │ PostgreSQL 16 Nativo (127.0.0.1:5432)  │  │
│  │ - Consumo: ~1.1 MB RAM                 │  │  │  │  - Database: obdlog                    │  │
│  │ - Porta: 127.0.0.1:8080                │  │  │  │  - Database: easydontodb               │  │
│  └──────────────────┬─────────────────────┘  │  │  │  - Admin Superuser: jerffmar           │  │
│                     │                        │  │  │  - Dedicated App User: obdlog_user     │  │
│                     │ (Conexão Remota 5432)  │  │  └──────────────────▲─────────────────────┘  │
│                     └────────────────────────┼────────────────────────┘                        │
└──────────────────────────────────────────────┘  └──────────────────────────────────────────────┘
```

---

## 3. URLs e Endpoints da Aplicação em Produção

### 3.1 Aplicação Web Principal (`node0.jerffmar.com`)

| URL | Descrição |
|---|---|
| **`https://node0.jerffmar.com/login`** | **Tela de Login / Acesso Seguro (E-mail + Device ID)** |
| **`https://node0.jerffmar.com/dashboard`** | **Dashboard Protegido em Tempo Real (Mostradores & Gráficos)** |
| **`https://node0.jerffmar.com/checkout`** | **Checkout & Ativação de Assinatura Web3 (LTC / Crypto)** |
| **`https://node0.jerffmar.com/instrucoes`** | **Manual Passo a Passo de Configuração do Torque Pro** |
| **`https://node0.jerffmar.com/`** | **Landing Page / Apresentação da Plataforma** |
| **`https://node0.jerffmar.com/health`** | **Healthcheck & Latência de Conexão com o PostgreSQL** |
| **`https://node0.jerffmar.com/OBDLog/upload`** | **Endpoint de Ingestão de Dados do Torque Pro** |

---

## 4. Credenciais e Acesso Cadastrado

* **E-mail de Login**: `jerffson.marinheiro@gmail.com`
* **Senha / Device ID**: `039c93`
* **Veículo**: `Sandero 2012 (Renault Sandero 2012)`
* **Status**: Ativo / Pago (Plano Anual)

---

## 5. Como Configurar o Torque Pro no Veículo

No aplicativo **Torque Pro** na central multimídia ou smartphone:

1. Acesse **Configurações (Settings) -> Data Logging & Upload**.
2. Marque a opção **Log when Torque is started**.
3. No campo **Webserver URL**, insira:
   ```text
   https://node0.jerffmar.com/OBDLog/upload
   ```
4. No campo **User Email / ID**, insira seu e-mail:
   ```text
   jerffson.marinheiro@gmail.com
   ```
5. Em **Select which sensors to log**, selecione os PIDs desejados (RPM, Speed, Coolant Temp, Battery Voltage, Fuel Level, etc.).
6. Em **File logging interval**, selecione **`1s`** (ou tempo real).

---

## 6. Teste com o Simulador de Telemetria

Para enviar dados automotivos simulados utilizando suas credenciais cadastradas:

```powershell
python scripts\simulador_torque.py --url "https://node0.jerffmar.com/OBDLog/upload" --email jerffson.marinheiro@gmail.com --device 039c93 --interval 1.0
```

Abra **`https://node0.jerffmar.com/login`**, insira seu login e acesse seu painel exclusivo!
