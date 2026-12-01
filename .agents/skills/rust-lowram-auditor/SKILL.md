---
name: rust-lowram-auditor
description: Audita alocações de heap no hot path e garante teto de RAM residente (RSS < 25 MB) e binário enxuto no workspace ferrum-obd.
---

# Rust Low-RAM Auditor

## Gatilho
Use esta skill ao revisar crates em `ferrum-obd/crates/`, alterar dependências no `Cargo.toml` ou validar orçamentos de memória e tamanho de binário.

## Regras de Execução
1. **Hot Path Zero-Alloc:** Proibir `String`, `Vec::new()` dentro de loops, `format!()`, `Box<dyn Error>`, `async-trait` e `serde_json::Value` em `obd-transport`, `obd-protocol` e `obd-math`. Usar slices, arenas estáticas (`[u8; 4095]`) e RPITIT nativo.
2. **Dependências Enxutas:** Rejeitar crates pesadas no daemon embarcado (como `arrow`/`parquet` ou OpenSSL dinâmico); manter spool local em `.tlog`/`.brc` streaming.
3. **Gates Quantitativos:** Rodar `cargo build --release` e `ferrum-daemon.exe self-test`. Reprovar se:
   - `hotpath_alloc_calls > 0` no loop auditado por `CountingAllocator`;
   - `Peak RSS >= 25.0 MB`;
   - `ferrum-daemon` exceder `3.5 MB`.
