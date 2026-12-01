---
name: elm327-statemachine-architect
description: Implementa e depura a máquina de estados assíncrona do ELM327/STN1110, ISO-TP e recuperação determinística de falhas em ferrum-obd/crates/obd-protocol/.
---

# ELM327 State Machine Architect

## Gatilho
Use esta skill ao modificar `ferrum-obd/crates/obd-protocol/src/elm327.rs`, `isotp.rs`, `adapter_guard.rs` ou `scheduler.rs`, ou ao depurar `NO DATA`, `STOPPED`, `BUFFER FULL`, eco inesperado e travamentos no prompt `>`.

## Regras de Execução
1. **Sincronização Estrita de Prompt:** Nunca transmita novos bytes antes de consumir `b'>'` via `PromptFramer::read_until_prompt` (exceto `drain_rx` após `STOPPED`).
2. **Degradação Graciosa e Bad Adapter Guard:** Sempre execute `ATZ -> ATE0 -> ATL0 -> ATS0 -> ATH1 -> ATAT1` e sonde `STI`, `ATCRA` e `ATFCSH`. Alimente `assess_adapter` e bloqueie `ActionPid` / Coding se `risk == HighRiskBadAdapter` ou tensão < 11.8 V.
3. **Recuperação Determinística:**
   - `STOPPED` / `BUFFER FULL`: chamar `transport.drain_rx()`, limpar `ShadowAtState::last_tx_len` e reexecutar uma vez.
   - Eco inesperado (brownout de partida): chamar `warm_reinit()` para reaplicar `ATE0/ATL0/ATS0/ATH1`.
   - UDS `7F [SID] 0x78` (`ResponsePending`): estender leitura sem retransmitir TX.
   - UDS `7F [SID] 0x33/0x35/0x36`: retornar `ProtocolError::SecurityGatewayBlocked` (FCA SGW / VAG SFD).
4. **Validação Obrigatória:** Testar toda alteração contra `mcp-elm327-sim` (`cargo test -p obd-protocol` e `ferrum-daemon self-test`).
