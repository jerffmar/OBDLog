---
name: ecu-protocol-reverser
description: Analisa capturas brutas (candump, logs ELM327 ATH1 e arquivos .BRC Car Scanner) para reconstruir sessões KWP2000/UDS e mapas de DIDs OEM.
---

# ECU Protocol Reverser

## Gatilho
Use esta skill ao inspecionar logs brutos CAN/ELM327, arquivos `.BRC` (`ferrum-daemon inspect-brc`) ou adicionar suporte a novas ECUs Bosch/Continental/Siemens/Marelli/EV BMS.

## Regras de Execução
1. **Separação de Camadas:** Isolar CAN TX/RX headers, opcional CAN Extended Addressing (`cea_prefix`) e PCI ISO-TP antes de interpretar o SDU.
2. **Sessão e Keep-Alive:** Identificar comandos de entrada (`10 03`, `10 89`, `10 C0`) e intervalo de `TesterPresent` (`3E 80`).
3. **Classificação de Barreiras:** Documentar `NRC 0x33` / `0x35` / `0x36` como bloqueio `SGW` (FCA/Stellantis) ou `SFD/SFD2` (VAG).
4. **Validação Empírica:** Conferir paridade contra vetores conhecidos (ex.: `2018-10-15 08-01-45.brc`) e registrar novas definições em `obd-pids`.
