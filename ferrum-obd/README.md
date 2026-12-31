# FerrumOBD

Core embarcado open-source em Rust que combina a modularidade enxuta do **AndrOBD** com os protocolos estendidos, motor de fórmulas e sensores virtuais do **Car Scanner ELM OBD2**, mantendo consumo de RAM residente **< 25 MB (RSS)** e integração nativa com o **`AutoMetrics / OBDLog`** (`collector-rs`).

Referência arquitetural completa: [whitepaper.md](../whitepaper.md).

## Estrutura do Workspace

| Crate / App | Papel |
| :--- | :--- |
| `crates/obd-transport` | Abstração zero-alloc (`RawByteTransport`, `CanFrameTransport`, `TcpElmTransport`, `SerialElmTransport`, `PromptFramer`, `ScriptedRingTransport`). |
| `crates/obd-protocol` | FSM ELM327/STN1110, `HEX_LUT`, `IsoTpReassembler` (arena estática 4 KB + CEA), `adapter_guard` (*Bad Adapters* & bloqueio SGW/SFD `NRC 0x33`), escalonador `HeaderAwareScheduler`. |
| `crates/obd-math` | `#![forbid(unsafe_code)]`. `SensorTable` SeqLock lock-free, `SharedVarBank`, VM RPN, compilador de fórmulas Car Scanner (`A..BZ`, `SIGNED`, `ShortSigned`, `GetBit`, `if`, `SetVar`, `PID(id)`), Speed-Density MAF, Flex % Etanol via LTFT, L/h com DFCO, `AccelTimer` 0–100 km/h e forense EV BMS (`ΔV > 50 mV`). |
| `crates/obd-pids` | Catálogo SAE `01`/`02`/`03`/`06`, `SupportedPidsBitmap`, I/M Readiness (`0101`), perfis zero-copy `rkyv` (`ArchivedEcuProfile`) com *Co-Frame Harvesting* e `ActionPidSpec`. |
| `crates/obd-telemetry` | `FixedSampleRing`, spool `.tlog` com CRC32, leitor/escritor streaming **`.BRC` v2** (Car Scanner), VictoriaMetrics Line Protocol e ponte **`OBDLog`** (`SessionConsolidator` `< 15 min`, `/OBDLog/upload`, `/api/import/batch`). |
| `crates/obd-plugin-api` | C-ABI estável `#[repr(C)] PluginVTable` para extensões nativas `.so`/`.dll`. |
| `apps/mcp-elm327-sim` | Simulador ELM327/STN/Clone v1.5 + Multi-ECU (`7E8`/`7E9`) + servidor MCP JSON-RPC 2.0 via `stdio`. |
| `apps/ferrum-daemon` | Daemon CLI com `CountingAllocator` + leitor de RSS (`self-test`, `inspect-brc`, `poll`). |
| `apps/ferrum-android-jni` + `android-app/` | JNI zero-copy, app Jetpack Compose, conexão Bluetooth Classic/SPP em serviço foreground e dashboard de telemetria Android. |

## Compilação e Testes

### Ambiente Nativo (Linux / Windows com MSVC)
```bash
cd ferrum-obd
cargo test --workspace
cargo build --release --bin ferrum-daemon --bin mcp-elm327-sim
```

### Via Docker (`rust:latest` ou `rust:alpine` musl estático)
```bash
# Testes completos
docker run --rm -v "${PWD}/..:/workspace" -w /workspace/ferrum-obd rust:latest cargo test --workspace

# Build release + gates de execução
docker run --rm -v "${PWD}/..:/workspace" -w /workspace/ferrum-obd rust:latest bash -lc '
  cargo build --release --bin ferrum-daemon --bin mcp-elm327-sim &&
  ./target/release/ferrum-daemon self-test &&
  ./target/release/ferrum-daemon inspect-brc "../2018-10-15 08-01-45.brc"
'
```

## Uso Rápido

- `ferrum-daemon self-test` — Executa o ciclo completo contra o simulador TCP + prova de **0 alocações no hot path** + verificação **RSS < 25 MB**.
- `ferrum-daemon inspect-brc <arquivo.brc>` — Analisa gravações `.BRC` v2 do Car Scanner em memória constante.
- `ferrum-daemon poll --tcp <host:port>` — Inicia coleta ao vivo via TCP/Wi-Fi ELM327.
- `mcp-elm327-sim` — Inicia o servidor MCP JSON-RPC 2.0 sobre `stdio`.
- `ferrum-elm327-sim.exe` — Simulador visível para Windows, por TCP loopback ou Bluetooth Classic/SPP.

### Simulador ELM327 no Windows

Compile e execute o simulador de desenvolvimento:

```powershell
cd ferrum-obd
cargo build --release --bin ferrum-elm327-sim
.\target\release\ferrum-elm327-sim.exe
```

Sem argumentos, o endpoint TCP padrão é `127.0.0.1:35000`; altere a porta com `--port <número>`. Esse modo é restrito ao loopback. Para testar em outro dispositivo, inicie explicitamente `.\target\release\ferrum-elm327-sim.exe --bluetooth-spp`. O modo anuncia o serviço RFCOMM/SPP **FerrumOBD Simulator**, torna o rádio temporariamente visível/aceitável para conexões e restaura as configurações anteriores ao encerrar com Ctrl+C. O nome Bluetooth do computador não é alterado; o rótulo identifica o serviço anunciado. Emparelhe o PC pelo fluxo normal do Windows e conecte o cliente ao serviço anunciado. O app exibe claramente que é um simulador, responde a comandos ELM327/OBD e varia RPM/velocidade em um ciclo demonstrativo. Ele não tenta se identificar como veículo real nem como adaptador ELM327. O modo Bluetooth requer Windows, um rádio Bluetooth Classic funcional e suporte do driver a servidores RFCOMM; pareamento/SDP devem ser confirmados no hardware usado no teste.

## Aplicativo Android

O projeto `android-app/` fornece um dashboard Jetpack Compose, sessão de coleta em foreground e ponte JNI para o motor Rust. O APK inclui bibliotecas nativas `arm64-v8a`, `armeabi-v7a` e `x86_64`; a versão mínima é Android 8 (API 26).

O modo ao vivo atualmente aceita adaptadores ELM327 Bluetooth Classic já pareados que exponham o perfil serial SPP. Pareie o adaptador em **Configurações do Android > Bluetooth**, conceda a permissão Bluetooth ao aplicativo e selecione o veículo e o adaptador. O app encaminha a conexão RFCOMM para o transporte TCP local usado pelo motor Rust. **Run simulator** inicia uma sessão de demonstração sem adaptador.

Para compilar e executar os testes locais no Windows:

```powershell
cd android-app
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug
```

No Linux ou macOS, use `./gradlew` com as mesmas tarefas. O APK de depuração é gerado em `android-app/app/build/outputs/apk/debug/app-debug.apk`. As bibliotecas Rust são incluídas como `jniLibs`; para recompilá-las, use o script `ferrum-obd/scripts/build-android-jni.sh` em um ambiente Linux configurado com Android NDK e os três targets Rust Android.
