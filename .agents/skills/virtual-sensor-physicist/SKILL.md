---
name: virtual-sensor-physicist
description: Modela e valida sensores calculados em obd-math (Speed-Density MAF, % Etanol Flex via LTFT, L/h com DFCO, 0-100 km/h e forense EV BMS).
---

# Virtual Sensor Physicist

## Gatilho
Use esta skill ao editar `ferrum-obd/crates/obd-math/src/virtual_sensors.rs` ou ajustar pipelines de consumo, etanol, performance e diagnóstico de bateria EV.

## Regras de Execução
1. **Dependências em DAG:** Garantir que cada sensor virtual leia suas entradas do `SensorTable` (`LVC`) validando `FLAG_VALID` e coerência temporal.
2. **Regimes Transientes ICE/Flex:**
   - Zerar vazão em *Deceleration Fuel Cut-Off* (`is_dfco_active`: `ECT >= 55 °C`, `RPM > 1300`, `TPS < 1.5%`, `MAP < 26 kPa`).
   - Atualizar estimativa de etanol via `LTFT` somente com `ECT >= 70 °C` e malha fechada ativa.
3. **Forense EV BMS:** Em packs de alta tensão, calcular `min_cell_mv`, `max_cell_mv` e `delta_mv`, disparando `red_flag_imbalance = true` sempre que `delta_mv > 50 mV`.
