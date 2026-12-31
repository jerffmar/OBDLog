# OBDLog / AutoMetrics

Plataforma completa de telemetria automotiva, diagnóstico OBD-II e cockpit Android embarcado, composta por:

- **App Android (`android-app/`):** `com.autometrics.ferrumobd` (**v0.6.0**), em Jetpack Compose + Kotlin, otimizado para centrais multimídia automotivas (Android 8.1+ / 1 GB RAM) e smartphones.
- **Núcleo Rust embarcado (`ferrum-obd/`):** workspace de baixa latência e baixo uso de RAM com máquina de estados ELM327/STN1110, VM matemática RPN, sensores virtuais Speed-Density/Flex/DFCO, diagnóstico ativo de Sondas Lambda e Catalisador (`P0420`), gravação `.BRC` v2 e ponte JNI lock-free.
- **Servidor Coletor (`collector-rs/`):** API em Rust (Axum + Tokio + sqlx + PostgreSQL) para ingestão de telemetria, catálogo de códigos de erro DTC, histórico de viagens e distribuição OTA.
- **Painel Web (`frontend/`):** dashboard HTML/JS com gauges ao vivo, mapa GPS (Leaflet), replay de trajetos, tabela de diagnóstico e exportação CSV.

---

## Estrutura do Repositório

| Pasta / Arquivo | Descrição |
| :--- | :--- |
| `android-app/` | Aplicativo Android (Jetpack Compose, Kotlin, JNI, OTA, `MediaMonitorService`) |
| `ferrum-obd/` | Workspace Rust embarcado (`obd-protocol`, `obd-math`, `obd-pids`, `obd-telemetry`, `obd-transport`, `ferrum-android-jni`) |
| `collector-rs/` | Servidor API em Rust (Axum + PostgreSQL) |
| `frontend/` | Dashboard web estático (`dashboard.html`, `index.html`, `login.html`, `upload.html`, `checkout.html`, `instrucoes.html`) |
| `infra/` | Configurações de infraestrutura e deploy |
| `scripts/` | Automação de build/OTA (`publish_apk.ps1`), conversão `.brc → .csv` (`brc_to_csv.py`) e probes ADB somente leitura |

---

## Núcleo Rust (`ferrum-obd/`)

- **`obd-protocol`:** máquina de estados ELM327/STN1110, auto-seleção de protocolo por perfil (CAN 11-bit 500k `ATSP6`, KWP2000 Fast/5-baud), timeouts adaptativos para stacks Bluetooth lentas.
- **`obd-math`:**
  - Compilador/VM RPN zero-alloc para fórmulas customizadas.
  - Sensores virtuais Speed-Density (`MAP` + `RPM` + `IAT`), inferência de % de etanol via `LTFT`/`STFT` em malha fechada e detecção de DFCO.
  - **`catalyst_diag.rs`:** rotina guiada de diagnóstico ativo (`PreCheck` → `IdleBaseline` → `SteadyCruise2500` → `SnapThrottle` → `GenerateReport`) com algoritmo de **Welford** (streaming zero-alloc), motor determinístico de regras para `B1S1`, `B1S2`, `P0420`, `STFT/LTFT` e `MAP`, exportação JSON/CSV e 4 testes unitários cobrindo cenários sintéticos.
- **`obd-pids`:** catálogo com 15 famílias de veículos (incluindo `renault-d4d` calibrado para Sandero 1.0 16V Hi-Flex com `VE = 0.67`).
- **`obd-telemetry`:** parser e gravador `.BRC` v2 e uploader compatível com protocolo Torque Pro (`/upload`).
- **`ferrum-android-jni`:** memória compartilhada (`SharedTelemetryPage`) com flags separadas para `ELM_CONNECTED` e `ECU_CONNECTED`.

---

## App Android (`android-app/`)

- **Menu inicial (`Home`):** grade 4×2 com status separado `ELM` / `ECU`, relógio, fila offline e conexão direta com o scanner pareado padrão.
- **Dashboard em tela cheia (`HorizontalPager`):**
  - Navegação por deslize lateral com barra superior em overlay que oculta automaticamente após **3 segundos**.
  - Páginas customizáveis: **`Condução`**, **`Consumo`** e **`Motor`** (controles `MIL`, `Apagar erros` e `Reset` exibidos exclusivamente na página `Motor`).
  - Página **`Corrida`** (5 colunas): `KM Cost`, `Meta`, `Fuel Used`, `KM Price`, `KM Meta`, `Fuel Price`, **`Consumo Inst.`** (arco 270°), **`Revenue`** (± R$ 1), **`Combustível`** (± R$ 0,10), **`Médio (hoje)`**, **`Distância (dia)`**, **`Vel. Média`**, **`Médio (semana)`**, **`Tempo direção`** e **`Temp. Motor`** (arco 270° com degradê Azul→Verde→Laranja→Vermelho e alarme sonoro de 1 s acima de **105 °C**). Edição manual ao tocar e segurar em `Revenue` e `Combustível`. Reset diário automático às **04:00**.
  - Página **`Mídia`**: exibe faixa, artista, álbum e app (Spotify, YouTube Music, Bluetooth) via `MediaMonitorService` (`NotificationListenerService` + `MediaSessionManager`) com controles `⏮`, `▶/❚❚`, `⏭` e fallback AVRCP legado.
- **Códigos de Erro (`DiagnosticsScreen`):** lista limpa de DTCs com catálogo local de ~106 códigos em português e consulta automática ao servidor (`/api/dtc/:code`) quando um código não existe localmente.
- **Outros recursos:** `Todos os Sensores` (scan real exibindo `N/A` em vermelho para sensores sem resposta), gerenciador Bluetooth nativo, modo HUD, auto-sync de logs `.BRC` do Car Scanner e atualização automática **OTA**.

---

## Servidor & API (`collector-rs/`)

Base pública: `https://node0.jerffmar.com`

| Método / Rota | Descrição |
| :--- | :--- |
| `GET /upload` | Ingestão de telemetria (formato Torque Pro, retorna `OK!`) |
| `GET /health` | Healthcheck e latência do PostgreSQL |
| `GET /api/veiculos` | Lista veículos e último status |
| `GET /api/veiculos/:device_id/ultimo` | Último ponto completo (`rpm`, `speed`, `coolant_temp`, `intake_temp`, `voltage`, `fuel_rate`, `engine_load`, `throttle_pos`, `raw_pids`, GPS) |
| `GET /api/veiculos/:device_id/historico` | Série temporal para gráficos e tabela |
| `GET /api/veiculos/:device_id/viagens` | Resumo consolidado de viagens |
| `GET /api/veiculos/:device_id/rota` | Pontos GPS por sessão |
| `GET /api/dtc` / `GET /api/dtc/:code` | Catálogo de códigos de erro OBD-II em português |
| `GET /downloads/version.json` / `obdlog.apk` | Manifesto e APK para atualização OTA |

---

## Build, Testes e Deploy

### Testes Rust (via Docker)
```powershell
docker run --rm -e CARGO_TARGET_DIR=/tmp/target -v "c:\Users\jerff\Documents\OBDLog\ferrum-obd:/usr/src/app" -w /usr/src/app rust:alpine sh -c "apk add --no-cache musl-dev && cargo test -p obd-math -p obd-pids"
```

### Build do Servidor (`collector-rs`)
```powershell
docker run --rm -e CARGO_TARGET_DIR=/tmp/target -v "c:\Users\jerff\Documents\OBDLog\collector-rs:/usr/src/app" -w /usr/src/app rust:alpine sh -c "apk add --no-cache musl-dev && cargo build --release && mkdir -p /usr/src/app/target/release && cp /tmp/target/release/obdlog-collector /usr/src/app/target/release/obdlog-collector"
```

### Build e Testes Android
```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
cd c:\Users\jerff\Documents\OBDLog\android-app
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug --no-daemon
```

### Publicação OTA
```powershell
powershell -ExecutionPolicy Bypass -File c:\Users\jerff\Documents\OBDLog\scripts\publish_apk.ps1
```

### Conversão de Logs `.BRC` para `.CSV`
```powershell
python c:\Users\jerff\Documents\OBDLog\scripts\brc_to_csv.py --max-mb 100 --bucket-sec 1.0
```
