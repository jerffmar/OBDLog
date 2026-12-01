---
name: pid-compiler-codegen
description: Converte especificações de PIDs (SAE, OBDb JSON e fórmulas Car Scanner) para bytecode RPN em obd-math e perfis zero-copy rkyv em obd-pids.
---

# PID Compiler & Codegen

## Gatilho
Use esta skill ao adicionar PIDs/DIDs em `ferrum-obd/crates/obd-pids/` ou estender o compilador de fórmulas em `ferrum-obd/crates/obd-math/src/formula.rs`.

## Regras de Execução
1. **Normalização de Notação:** Suportar variáveis case-sensitive `A..Z`, `AA..BZ` (`0..77`), `SIGNED(A)`, `ShortSigned(A,B)`, `GetBit(A,N)`, `And`, `Shr`, `Shl`, `if(cond;v;f)`, `SetVar`/`SetVarOnce`/`GetVar`, `PID(id)` e bitfields OBDb (`bit_offset`/`bit_len`).
2. **Segurança Numérica:** Nunca propagar divisão por zero ou `NaN`/`Inf` do bytecode RPN; sempre validar limites físicos `[min, max]`.
3. **Zero Strings no Payload:** Mapear unidades para `Unit` (`#[repr(u8)]`) e compilar perfis OEM para `.fobd` (`rkyv::access::<ArchivedEcuProfile>` = 0 bytes de heap).
4. **Co-Frame Harvesting:** Quando um único DID/PID retorna múltiplos sinais no mesmo quadro CAN, agrupá-los em `ProfileCommand::signals` sem duplicar requisições no barramento.
