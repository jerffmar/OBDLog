# Documento de Arquitetura e Planejamento: AutoMetrics (SaaS de Telemetria & GPS)

Este documento detalha o planejamento completo e a infraestrutura em produção da plataforma **AutoMetrics** — um SaaS de telemetria automotiva em tempo real via **Torque Pro**, com API de alto desempenho em **Rust (Axum + Tokio + sqlx + rustls)** e **PostgreSQL 16 Nativo** hospedado em `db.jerffmar.com` (porta padrão `5432`).

---

## 1. Visão Geral do Produto

- **Proposta de Valor**: Cockpit web em tempo real, mapas interativos GPS (com OpenStreetMap nativo e tema escuro sem dependência de chaves de API externas), agregação inteligente de viagens (intervalo < 15 min somadas como uma só) e relatórios de telemetria automotiva.
- **Origem dos Dados**: Aplicativo **Torque Pro** instalado em centrais multimídia Android ou smartphones, utilizando adaptadores Bluetooth/Wi-Fi OBD2 (ELM327) e GPS integrado.
- **Modelo de Negócio (MEI)**: Assinatura anual de **R$ 50,00**, com recebimento direto em criptomoedas (**Litecoin/LTC** e outros).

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

## 3. URLs e Recursos em Produção

| URL | Descrição |
|---|---|
| **`https://node0.jerffmar.com/login`** | **Tela de Login / Autenticação (E-mail + Device ID)** |
| **`https://node0.jerffmar.com/dashboard`** | **Cockpit com Navegação Lateral, Mapa GPS Split e Seleção Multi-Viagem** |
| **`https://node0.jerffmar.com/checkout`** | **Checkout & Ativação de Assinatura Web3 (LTC / Crypto)** |
| **`https://node0.jerffmar.com/instrucoes`** | **Manual Passo a Passo de Configuração do Torque Pro** |
| **`https://node0.jerffmar.com/`** | **Landing Page / Apresentação da Plataforma** |
| **`https://node0.jerffmar.com/health`** | **Healthcheck & Latência de Conexão com o PostgreSQL** |
| **`https://node0.jerffmar.com/OBDLog/upload`** | **Endpoint de Ingestão de Dados do Torque Pro** |

---

## 4. Funcionalidades do Dashboard

1. **Navegação Lateral Esquerda**:
   - Menu vertical fixo com seletor de dispositivos, perfil do usuário e botão de logout.
2. **Mapa GPS & Trajetos (MapView)**:
   - Baseado em **OpenStreetMap nativo** com estilização Dark Mode via CSS (sem API key).
   - Lista lateral de viagens gravadas com **checkboxes para seleção múltipla** e combinação de trajetos em tempo real.
   - Cálculo dinâmico e soma das distâncias, velocidades médias/máximas e amostras para os trajetos selecionados.
3. **Agregação Inteligente de Viagens (< 15 minutos)**:
   - Amostras com intervalo menor que 15 minutos entre si são agrupadas automaticamente na mesma sessão de condução.
4. **Exportação & Diagnóstico**:
   - Visualização de dados brutos e exportação de relatórios em CSV.
