# WHITEPAPER TÉCNICO E ESTRATÉGICO: Ecossistema Car Scanner, AutoMetrics (OBDLog) & Core Embarcado `FerrumOBD`

> **Versão do Documento:** 3.0 (Edição Técnica Completa & Especificação Unificada de Produção)  
> **Data de Publicação:** Novembro de 2026  
> **Software Analisado:** Car Scanner ELM OBD2 — 0vZ (Stanislav Svistunov) | AndrOBD | AutoMetrics / OBDLog  
> **Plataformas:** Android, Apple iOS / iPadOS (Android Auto / Apple CarPlay), Linux Embarcado / Raspberry Pi Zero, Web Cockpit  
> **Público-Alvo:** Engenheiros automotivos, arquitetos de sistemas embarcados, gestores de frotas, mecânicos independentes, inspetores de veículos elétricos (EVs) e desenvolvedores do ecossistema `OBDLog` / `FerrumOBD`.

---

## 1. Sumário Executivo

O **Car Scanner ELM OBD2** consolidou-se como uma das plataformas móveis mais abrangentes para diagnóstico automotivo, telemetria em tempo real, codificação de módulos eletrônicos e análise de baterias de veículos elétricos. Com mais de 10 milhões de downloads apenas na Google Play Store e presença consolidada na Apple App Store, o aplicativo preenche uma lacuna crítica de mercado: a distância técnica e financeira entre leitores genéricos de códigos de falha e suítes proprietárias de concessionárias (como ODIS, Techstream ou GDS).

Diferentemente de aplicativos legados restritos ao padrão básico de emissões OBD-II, o Car Scanner opera sobre uma arquitetura extensível baseada em perfis de conexão específicos por fabricante, um motor de decodificação de PIDs customizados com suporte a expressões matemáticas e lógica condicional, e rotinas de codificação e serviço OEM. Nos últimos anos, assumiu protagonismo adicional na transição energética automotiva ao oferecer leitura profunda de sistemas de gerenciamento de bateria (BMS) em veículos elétricos e híbridos plug-in — um segmento no qual os protocolos OBD-II tradicionais são insuficientes.

Esta versão 3.0 do Whitepaper estabelece três pilares integrados:
1. **Análise de Referência (Seções 1–10):** Arquitetura de comunicação, matriz de hardware (ELM327 vs. STN vs. clones), motor de Custom PIDs, Action PIDs, diagnóstico de EVs e barreiras criptográficas (SGW/SFD).
2. **Especificação de Produção Atual `AutoMetrics / OBDLog` (Seção 11):** Documentação fiel da infraestrutura em produção para envio (`GET /OBDLog/upload` e `POST /api/import/batch` + formato binário `.BRC` v2), processamento em Rust (`collector-rs` + PostgreSQL 16) e exibição no Web Cockpit (`dashboard.html` + `upload.html`).
3. **Arquitetura do Core Embarcado `FerrumOBD` em Rust (Seção 12):** Especificação da nova engine open-source em Rust que une a modularidade leve do **AndrOBD** às capacidades estendidas do **Car Scanner** com orçamento determinístico **< 25 MB de RAM residente (RSS)**, conectando-se nativamente ao ecossistema `OBDLog`.

---

## 2. Contexto de Mercado e Evolução do Diagnóstico Veicular

A obrigatoriedade do padrão OBD-II (*On-Board Diagnostics II*) — introduzida a partir de 1996 nos Estados Unidos e amplamente adotada globalmente em veículos fabricados a partir de 2000 — padronizou o conector de 16 pinos (J1962) e o conjunto mínimo de dados voltados ao controle de emissões do motor. Contudo, os automóveis modernos evoluíram para redes distribuídas contendo dezenas de unidades de controle eletrônico (ECUs) responsáveis por freios ABS, airbags (SRS), transmissão automática (TCM), assistência ao motorista (ADAS), climatização e módulos de alta tensão.

Esses subsistemas secundários raramente respondem a requisições genéricas OBD-II; eles operam sobre endereçamentos proprietários e protocolos estendidos, como o UDS (*Unified Diagnostic Services*). O sucesso estrutural do Car Scanner ELM OBD2 deriva de sua capacidade de abstrair essa complexidade por meio de três pilares:

- **Democratização de dados ocultos:** Expõe dezenas de parâmetros monitorados continuamente pela ECU que são omitidos do painel de instrumentos convencional do motorista.
- **Manutenção preventiva orientada por dados:** Permite identificar desvios em sensores, correções de combustível (*fuel trims*) e falhas incipientes antes mesmo do acionamento da luz de anomalia no motor (MIL / Check Engine).
- **Portabilidade multiplataforma:** Entrega paridade funcional robusta tanto em Android quanto em iOS, superando a fragmentação histórica do mercado de aplicativos OBD.

---

## 3. Arquitetura Técnica, Protocolos e Ecossistema de Hardware

### 3.1 Pilha de Comunicação e Protocolos Suportados

O aplicativo atua como camada de aplicação e decodificação lógica, comunicando-se com uma ponte de hardware (adaptador OBD-II compatível com o conjunto de comandos `ELM327`/`STN`), que por sua vez traduz comandos seriais em quadros elétricos no barramento do veículo:

1. **Camada de Aplicação (Smartphone / Central Multimídia / Daemon):** Carrega o perfil de conexão do veículo, gera as requisições (Modos OBD padrão ou cabeçalhos proprietários CAN/KWP/UDS) e decodifica os bytes recebidos em grandezas físicas.
2. **Camada de Transporte:** Transmite sequências de comandos `AT`/`ST`/OBD via Bluetooth Clássico (RFCOMM), Bluetooth Low Energy (BLE), Bluetooth MFi ou Wi-Fi (e, no `FerrumOBD`, também via USB Serial e `SocketCAN` nativo).
3. **Camada de Ponte (Adaptador OBD-II):** O microcontrolador do adaptador gerencia temporização (`P2`/`ATST`), controle de fluxo ISO-TP (`Flow Control`), filtragem de cabeçalhos (`ATCRA`) e buffers de memória.
4. **Camada Física e de Enlace Veicular:** Comunicação direta com as ECUs por meio dos protocolos padronizados:
   - **ISO 15765-4 CAN (11-bit e 29-bit):** Padrão dominante em veículos modernos e essencial para EVs, UDS e codificação.
   - **ISO 14230-4 (KWP2000):** Fast Init e 5-baud Init, além de variantes KWP2000-over-CAN (ex.: Renault, Fiat, VAG TP 2.0).
   - **ISO 9141-2:** Legado europeu/asiático pré-2008.
   - **SAE J1850 PWM e SAE J1850 VPW:** Legado Ford e GM.

### 3.2 Matriz de Interfaces de Conexão

| Interface de Conexão | Compatibilidade Android | Compatibilidade iOS / iPadOS | Características Técnicas e Restrições |
| :--- | :--- | :--- | :--- |
| **Bluetooth Clássico (1.x / 2.x / 3.x)** | Total (recomendado pelo desenvolvedor) | Incompatível (exceto MFi) | Exige pareamento prévio no SO (PIN padrão `1234` ou `0000`); boa largura de banda contínua via RFCOMM. |
| **Bluetooth LE (BLE 4.0+)** | Total | Total (recomendado para custo-benefício) | Baixo consumo energético; no iOS pareia diretamente dentro do app via GATT sem ajustes do sistema. |
| **Bluetooth MFi** | Total (atua como BT regular) | Total (desempenho máximo) | Bluetooth Clássico certificado pela Apple; restrito a modelos premium (ex.: OBDLink MX+, vLinker FS/MS). |
| **Wi-Fi (TCP/IP)** | Total | Total | Frequentemente desaconselhado em smartphones por causar instabilidade de rede e conflitar com dados móveis 4G/5G simultâneos. |
| **USB / Cabo Serial (COM) & SocketCAN** | Não suportado no Car Scanner | Não suportado | O Car Scanner suporta estritamente adaptadores sem fio; o **`FerrumOBD`** supera essa limitação suportando USB/Serial e SocketCAN nativamente (paridade AndrOBD). |

### 3.3 Engenharia de Hardware: O Problema dos Clones ELM327 ("Bad Adapters")

Um dos fatores mais críticos documentados pelo desenvolvedor do Car Scanner é a qualidade do adaptador físico. A maioria dos problemas relatados por usuários — quedas de conexão, alta latência de leitura, incapacidade de codificação e até funcionamento instável do motor durante o diagnóstico — decorre de clones falsificados de baixo custo.

- **O mito da "versão 2.1" e dos "chips PIC":** Critérios antigos (como buscar especificamente `"v1.5"` ou *"duas placas com chip PIC"*) tornaram-se obsoletos porque fabricantes de clones falsificam a string de identificação `ATI` do firmware. Contudo, clones baratos marcados como `v2.1` frequentemente utilizam microcontroladores piratas com buffers de memória minúsculos que estouram (`BUFFER FULL`) imediatamente sob o alto volume de quadros CAN de veículos modernos e carros elétricos.
- **Indicadores de hardware de risco (*Bad Adapters*):**
  - Adaptadores abaixo de US$ 10 ou dispositivos com a palavra `"mini"` no nome comercial;
  - Endereço MAC Bluetooth iniciado em `11:22:33` ou `00:00:00`;
  - Dispositivos **xTool** (proprietários, incompatíveis com o conjunto de comandos ELM327);
  - Linhas recentes da **Konnwei** devido à perda frequente de pacotes em quadros multi-frame.
- **Hardware de referência:** Para uso profissional, codificação VAG e leitura de EVs, recomendam-se adaptadores com buffers amplos e firmware atualizável: **OBDLink MX+** (MFi), **OBDLink CX** (BLE), família **vLinker** (**MC+** em BLE; **FS** e **MS** em MFi/USB) e modelos certificados da **Veepeak** (**OBDCheck BLE+**).

---

## 4. Análise Profunda das Funcionalidades Core

### 4.1 Diagnóstico de Falhas (DTC), Freeze-Frame, Mode 06 e Emissões

O núcleo de diagnóstico de oficina engloba cinco módulos principais:
1. **Leitura e Reset de DTCs (*Diagnostic Trouble Codes*):** Lê códigos armazenados (`Mode 03`), pendentes (`Mode 07`) e permanentes (`Mode 0A`), permitindo limpar (`Mode 04`) a luz de injeção (MIL).
2. **Leitura de Freeze-Frame (`Mode 02`):** Captura o instantâneo exato dos sensores (RPM, carga, temperatura, velocidade, fuel trims) no milissegundo em que a falha foi gravada na ECU — indispensável para reproduzir defeitos intermitentes.
3. **OBD-II Mode 06 (Testes de Automonitoramento da ECU):** Expõe resultados numéricos brutos de monitores não contínuos e testes internos (como contadores de *misfire* por cilindro antes de atingir o limiar que acende a MIL).
4. **Prontidão para Inspeção de Emissões (`PID 01 01` — I/M Readiness):** Verifica quais monitores internos do ciclo de condução estão completos ou pendentes.
5. **Visão Unificada de Sensores (*All Sensors*):** Exibe simultaneamente, em tela única, todos os sensores expostos pelo veículo e pelo perfil selecionado.

### 4.2 Telemetria, Dashboards, HUD e Projeção In-Vehicle

- **Dashboards Customizáveis:** Múltiplas páginas com mostradores analógicos, digitais, barras e gráficos de linha em tempo real, configuráveis em cores, escalas e alertas.
- **Modo HUD (*Head-Up Display*):** Espelha o layout para projeção no para-brisa durante condução noturna.
- **Apple CarPlay e Android Auto:** Projeção nativa de dashboards na tela da central multimídia do veículo.
- **Computador de Bordo e Testes de Aceleração:** Cálculo de consumo instantâneo/médio, estatísticas de viagem e cronometragem precisa de aceleração (`0–60 mph` e `0–100 km/h`).

### 4.3 Arquitetura de Gravação de Dados (Data Logging)

O mecanismo de telemetria histórica (*Data Recording*) opera sob regras arquiteturais específicas para evitar saturação do barramento CAN:

1. **Gravação Orientada à Exibição + Co-Frame Harvesting:** Grava apenas os parâmetros exibidos ativamente no Dashboard ou *Live Data*, somados aos dados que trafegam **no mesmo quadro de resposta da ECU** (por exemplo, ao requisitar tensão da sonda lambda, o STFT que acompanha a resposta no mesmo frame também é salvo sem custo extra de barramento).
2. **Resolução Automática de Dependências:** Se um parâmetro calculado for exibido (ex.: consumo ou velocidade média), todas as métricas dependentes e subjacentes de fluxo/injeção são gravadas automaticamente.
3. **Tipagem e Persistência:** Apenas valores numéricos são registrados (strings textuais são descartadas). O arquivo — nomeado no padrão `AAAA-MM-DD HH-MM-SS` — é consolidado em disco no encerramento da sessão (`Disconnect` ou parada da gravação).
4. **Formatos de Exportação:**
   - **`.CSV` (Comma-Separated Values):** Formato aberto para auditoria em Excel, Python, MATLAB ou importação web.
   - **`.BRC` (Binary Recording Car Scanner):** Formato binário compacto de alta resolução temporal (especificado byte a byte na **Seção 11.1.2**).

---

## 5. Extensibilidade Avançada: Motor de Custom PIDs e Action PIDs

### 5.1 Anatomia de uma Requisição e Decodificação

Para configurar um sensor personalizado, o motor exige:
- **Header (Cabeçalho CAN):** Endereço físico da ECU de destino (ex.: `7E0` em CAN 11-bit). Quando omitido, usa-se o cabeçalho funcional padrão (`7DF`).
- **Command (Modo + PID/DID):** Sequência hexadecimal enviada à ECU (ex.: `010C` para RPM ou `22F40C` em UDS).
- **Processamento da Resposta:** O motor remove automaticamente o cabeçalho de resposta, o byte de tamanho ISO-TP (PCI) e o eco do serviço (`SID + 0x40` + PID).
- **Endereçamento de Bytes:** As variáveis de byte são **case-sensitive**, mapeadas sequencialmente a partir do payload útil como `A, B, C, ..., Z, AA, AB, ..., BZ` (índices `0..77`).

```text
Requisição:       Header = 7E0 | Command = 010C
Resposta Bruta:   7E8 04 41 0C 0C 9C
Prefixo Removido: 7E8 (RX Header) + 04 (PCI Len) + 41 0C (Echo Mode 01+0x40, PID 0C)
Payload Útil:     A = 0x0C (12 decimal), B = 0x9C (156 decimal)
Fórmula:          (A * 256 + B) / 4
Resultado:        (12 * 256 + 156) / 4 = 807 RPM
```

### 5.2 Referência da Linguagem de Fórmulas do Interpretador

| Categoria | Sintaxe / Função | Comportamento Técnico |
| :--- | :--- | :--- |
| **Aritmética e Precedência** | `+`, `-`, `*`, `/`, `( )` | Operações matemáticas em ponto flutuante sobre bytes e constantes decimais (separador `.`). |
| **Conversão de Sinal** | `SIGNED(A)` / `ShortSigned(A,B)` | Trata 1 byte como inteiro com sinal (`-128..127`) ou 2 bytes Big-Endian como `i16` (`-32768..32767`). |
| **Manipulação Bitwise** | `GetBit(A,N)`, `And(A,B)`, `Shr(A,B)`, `Shl(A,B)` | Extração de bit específico (`0..7`), AND lógico e deslocamento de bits à direita/esquerda. |
| **Lógica Condicional** | `if(cond; val_v; val_f)` | Avaliação condicional usando comparadores (`==`, `!=`, `<`, `<=`, `>`, `>=`) para clamping ou estados. |
| **Memória Compartilhada** | `SetVar(k,v)`, `SetVarOnce(k,v)`, `GetVar(k,def)` | Dicionário chave-valor persistido em memória entre PIDs (calibrações, acumuladores e offsets). |
| **Referência Cruzada** | `PID(ID)` ou `{Nome Exato}` | Permite que um sensor virtual calcule valores combinando a leitura de outros sensores ativos. |
| **Comandos de Diagnóstico** | `Start` / `Stop Diagnostic Commands` | Sequências ELM327 completas executadas antes e depois do PID (ex.: `ATCRA7E8;ATFCSH7E0;ATFCSD300000`). |

### 5.3 Action PIDs (Execução de Rotinas Ativas)

Além da leitura passiva, **Action PIDs** executam comandos sob demanda ao toque do usuário sem decodificação contínua em gráfico, viabilizando rotinas de serviço (ex.: regeneração forçada de DPF, sangria de ABS ou testes de atuadores) quando não bloqueadas por gateways de segurança.

---

## 6. Perfis de Conexão, Codificação (Coding) e Funções de Serviço OEM

| Grupo / Montadora | Plataformas e Escopo Suportado | Exemplos de Codificações e Funções de Serviço |
| :--- | :--- | :--- |
| **Grupo VAG (VW, Audi, Škoda, SEAT, Cupra)** | MQB, PQ26, MLB-EVO, Touareg NF FL (2015–2018), Tiguan I FL (2013–2018) | Video in Motion (VIM), MirrorLink in Motion (MIM), Traffic Jam Assist, perfis de condução, iluminação ambiente, CarPlay/Android Auto sem fio no MIB3, resets de inspeção. |
| **Toyota & Lexus** | Veículos com barramento CAN (~2008 / 2012–2017+) | Personalização de alertas sonoros, travamento automático, iluminação e ajustes de conforto. |
| **Renault & Dacia** | Modelos selecionados conforme módulos e firmware | Ativação/desativação de recursos de conforto, painel de instrumentos e configurações ocultas. |
| **General Motors (Chevrolet, Opel, Vauxhall)** | Barramento CAN e ECUs específicas (ex.: Sirius D42) | Reset de lembrete de revisão/serviço e reset de adaptação do corpo de borboleta (Sirius D42). |
| **Nissan** | Modelos selecionados (ex.: X-Trail T31, Teana J32 com CVT JF011E) | Reset do contador de deterioração de fluido da transmissão CVT (recurso experimental). |
| **Hyundai & Kia** | Veículos com barramento CAN | Leitura estendida de módulos, sensores proprietários e funções de serviço específicas por modelo. |

---

## 7. Mobilidade Elétrica (EV & PHEV): O Diferencial Estratégico

Veículos 100% elétricos (BEVs) não possuem motores de combustão e não são obrigados a responder comandos padrão de emissões OBD-II. Perfis dedicados de BMS (*Battery Management System*) preenchem essa lacuna.

### 7.1 Arquiteturas Eletrificadas Atendidas
- **Grupo VW MEB:** VW ID.3, ID.4, ID.5, Škoda Enyaq, Cupra Born, Audi Q4 e-tron.
- **Hyundai / Kia E-GMP e anteriores:** Ioniq 5, Kia EV6, Hyundai Kona Electric, Kia Niro EV.
- **Stellantis e-CMP e FCA:** Peugeot e-208, Opel/Vauxhall Corsa-e, Fiat 500e.
- **Outras plataformas:** MG4 EV / MG ZS EV (SAIC), BMW i3/i4/iX3, Polestar 2 / Volvo XC40 Recharge, Renault Zoe, Jaguar I-Pace.

### 7.2 Telemetria Forense de Bateria e Inspeção de EVs Usados
- **State of Health (`SoH`):** Percentual de saúde reportado pelo BMS frente à capacidade nominal original.
- **Capacidade Energética Real:** Energia líquida e bruta disponível em kWh e histórico acumulado de carga/descarga.
- **Balanceamento de Células (`Cell Voltage Delta`):** Tensão mínima e máxima das células do pack. **Desequilíbrios superiores a 50 mV (`ΔV > 50 mV`) representam um forte indicador técnico (*red flag*) de degradação localizada ou falha iminente de módulo.**
- **Gestão Térmica e Recarga:** Temperaturas distribuídas pelos sensores dos módulos e limites térmicos dinâmicos de potência de recarga rápida DC; integração frequente com planejadores de rota como **ABRP (*A Better Routeplanner*)**.

---

## 8. Segurança Cibernética Automotiva, Barreiras de Acesso e Riscos Operacionais

### 8.1 Barreiras Criptográficas OEM (`SGW` e `SFD`)
- **SGW (*Security Gateway* — FCA / Stellantis):** Presente em veículos Jeep, Fiat, Ram, Peugeot e Citroën. Atua como firewall no barramento CAN: leituras passivas funcionam na maioria dos casos, porém comandos de escrita (limpar DTCs, reset de revisão, codificações) são rejeitados (tipicamente com NRC `0x33` *securityAccessDenied*) sem cabo de bypass físico ou autenticação oficial.
- **SFD / SFD2 (*Schutz Fahrzeug Diagnose* — Grupo VAG):** Em gerações recentes MQB Evo e MEB, bloqueia alterações de codificação não autenticadas sem token criptográfico oficial.

### 8.2 Riscos Operacionais e Governança de Dados
- **Dreno Parasita da Bateria de 12V:** Adaptadores sem modo *auto-sleep* consomem continuamente **15 mA em standby a 35+ mA em operação**, podendo descarregar baterias auxiliares 12V reduzidas de veículos elétricos ou carros estacionados por longos períodos.
- **Integridade de Codificação:** Escritas com adaptadores instáveis ou tensão de bateria baixa (< 11,8 V) elevam o risco de corrupção de módulo; o uso de adaptadores certificados (`OBDLink`/`vLinker`) é obrigatório em sessões de Coding.
- **Privacidade:** O tráfego de rede deve ser cifrado em trânsito (TLS/HTTPS) com controle transparente sobre dados de GPS e viagem.

---

## 9. Modelo de Negócio, Licenciamento e Análise Competitiva

### 9.1 Estrutura de Monetização (Referência 2026)
- **Camada Gratuita (com anúncios):** Inclui leitura/limpeza de DTCs, dados em tempo real, freeze-frame, prontidão I/M e validação de compatibilidade.
- **Car Scanner Pro:** Remove anúncios e libera gráficos avançados, dashboards estendidos, Coding e serviços OEM (Brasil App Store: R$ 14,90/6m, R$ 18,90/ano, R$ 49,90 vitalício; EUA/Europa: US$ 3,99/€ 3,99 6m, US$ 4,99/€ 5,49 ano, US$ 7,99/€ 8,99 vitalício; incluso no Google Play Pass).

### 9.2 Matriz Comparativa de Mercado

| Critério | Car Scanner ELM OBD2 | Torque Pro | OBD Fusion | BlueDriver | OBDeleven |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **Plataformas** | Android & iOS | Apenas Android | Android & iOS | Android & iOS | Android & iOS |
| **Hardware** | Aberto (ELM327/STN) | Aberto (ELM327/STN) | Aberto (ELM327/STN) | Proprietário | Proprietário |
| **Modelo de Preço** | Freemium; Pro vitalício acessível | Pago único (~€ 4) | Pago + pacotes por marca | App grátis; custo no sensor | Hardware + planos/créditos |
| **EVs (BMS/SoH)** | Excelente (MEB, E-GMP, MG, etc.) | Básico (manual) | Limitado | Limitado | Focado em VAG/BMW/Toyota |
| **Coding OEM** | Forte (VAG, Toyota, Renault, etc.) | Não nativo | Não | Não | Líder em VAG (inclui SFD) |
| **Custom PIDs & Logs** | Muito avançado (fórmulas, CSV/BRC) | Muito forte em logging | Avançado | Relatórios guiados | Diagnóstico/coding |

---

## 10. Casos de Uso Recomendados e Horizonte Tecnológico (SDVs)

- **Motorista Cotidiano:** Triagem imediata de Check Engine com adaptador BLE confiável + freeze-frame antes de ir à oficina.
- **Vistoriador de EVs Usados:** Laudo rápido de `SoH`, delta de células em mV (`< 50 mV`) e histórico térmico do BMS.
- **Entusiasta Técnico & Oficinas:** Road tests com gravação `.CSV`/`.BRC`, sensores virtuais e análise de *misfires* em `Mode 06`.
- **Horizonte Tecnológico:** Transição para **SDVs (*Software-Defined Vehicles*)**, arquiteturas zonais, **CAN-FD**, diagnósticos sobre IP (**DoIP**) e endurecimento regulatório **UNECE R155** (`SGW`/`SFD2`).

---

## 11. Especificação da Estrutura Atual em Produção (`AutoMetrics / OBDLog`)

Esta seção documenta exatamente a arquitetura atual implementada no repositório `OBDLog` (`collector-rs/`, `infra/schema_obdlog.sql` e `frontend/`), servindo como contrato oficial de compatibilidade para o core embarcado **`FerrumOBD`**.

```mermaid
flowchart LR
    subgraph Veiculo["Veículo & Coleta Edge"]
        OBD["Adaptador ELM327/STN"]
        TORQUE["Torque Pro / FerrumOBD"]
        ARCH["Arquivos .BRC / .CSV"]
    end

    subgraph EdgeWeb["Ingestão HTTPS (Caddy TLS)"]
        UP["GET /OBDLog/upload\n(Streaming 1s)"]
        IMP["POST /OBDLog/api/import/batch\n(Lotes de 200 JSON)"]
    end

    subgraph CoreServer["collector-rs (Axum + Tokio, ~1.1 MB RSS)"]
        PARSER["services/parser.rs\nMapeamento kff* + raw_pids"]
        AUTH["POST /api/auth/login\n(email + device_id)"]
        PAY["Web3 LTC/Crypto\nassinaturas"]
    end

    subgraph Storage["PostgreSQL 16 (db.jerffmar.com)"]
        TBL["obd_telemetria\n(BRIN + B-Tree + GIN JSONB)"]
        VIEWS["vw_ultimos_dados\nvw_resumo_viagens"]
        LOG["ingestao_log + clientes + dispositivos"]
    end

    subgraph Display["AutoMetrics Pro Cockpit (frontend/)"]
        LIVE["Cockpit Ao Vivo\n8 Gauges + Chart.js"]
        MAP["Mapa Leaflet OSM Dark\nMulti-Viagem + Replay 200ms"]
        HIST["Sessões (< 15 min) + Tabela + CSV"]
    end

    OBD --> TORQUE --> UP --> PARSER --> TBL
    ARCH -->|"Parse Client-Side\n(upload.html / dashboard.html)"| IMP --> TBL
    TBL --> VIEWS --> LIVE & MAP & HIST
    PARSER --> LOG
    AUTH --> Storage
    PAY --> Storage
```

### 11.1 Camada de Envio e Ingestão de Dados (Dual-Path)

O sistema suporta dois fluxos complementares de entrada para a API Rust (`collector-rs` escutando em `127.0.0.1:8080`, exposta sob `/` e `/OBDLog/*` via proxy reverso Caddy):

#### 11.1.1 Streaming em Tempo Real (`GET /upload` e `GET /OBDLog/upload`)
Implementado em `collector-rs/src/handlers/upload.rs` e `collector-rs/src/services/parser.rs` para compatibilidade nativa com o **Torque Pro** e clientes embarcados:
- **Parâmetros de Identificação Obrigatórios:**
  - `eml`: E-mail do cliente (usado para auto-registro idempotente `INSERT ... ON CONFLICT (email) DO UPDATE` na tabela `clientes`).
  - `id`: Identificador único do dispositivo/veículo (`device_id`, auto-registrado em `dispositivos`).
  - `session`: ID da sessão de condução (agrupado na view `vw_resumo_viagens`).
  - `time`: Timestamp Unix em **milissegundos** (fallback para `Utc::now()` se ausente).
- **Mapeamento Estrito de Chaves PID (Case-Insensitive):**

| Chaves de Query Aceitas | Coluna `obd_telemetria` | Grandeza / Unidade |
| :--- | :--- | :--- |
| `kff100c`, `k21` | `rpm` (`REAL`) | Rotação do motor (RPM) |
| `kff1001`, `kd` | `speed` (`REAL`) | Velocidade OBD (km/h) |
| `kff1005`, `k5` | `coolant_temp` (`REAL`) | Temperatura do arrefecimento (°C) |
| `kff1006`, `kf` | `intake_temp` (`REAL`) | Temperatura do ar de admissão IAT (°C) |
| `kff1238`, `kff1225`, `k42` | `voltage` (`REAL`) | Tensão da bateria / módulo (V) |
| `kff1239`, `k2f` | `fuel_level` (`REAL`) | Nível de combustível (%) |
| `kff1257`, `kff1203` | `fuel_rate` (`REAL`) | Consumo instantâneo (L/h) |
| `kff1249`, `kff1204`, `k4` | `engine_load` (`REAL`) | Carga calculada do motor (%) |
| `kff1250`, `kff1007`, `k11` | `throttle_pos` (`REAL`) | Posição da borboleta TPS (%) |
| `kff1008`, `k46` | `ambient_temp` (`REAL`) | Temperatura ambiente (°C) |
| `lat`, `latitude`, `kff1010` | `latitude` (`DOUBLE PRECISION`) | Latitude GPS |
| `lon`, `longitude`, `kff1011` | `longitude` (`DOUBLE PRECISION`) | Longitude GPS |
| *Qualquer outra chave* | `raw_pids` (`JSONB`) | Armazenamento flexível indexado via GIN (ex.: DIDs UDS, SoH EV) |

- **Resposta:** Texto puro `"OK!"` (exigência do protocolo Torque Pro para considerar o ponto entregue e limpar a fila local do app).

#### 11.1.2 Ingestão Offline em Lote (`POST /api/import/batch`) & Formato Binário `.BRC` v2
Implementado em `collector-rs/src/handlers/import.rs` e nos parsers client-side (`frontend/upload.html` e `frontend/dashboard.html`):
- **Payload JSON (`BatchImportRequest`):** Envia lotes (*chunks*) de até **200 registros** contendo `device_id` e `records[]` (`timestamp` ISO-8601, `latitude`, `longitude`, `speed`, `rpm`, `coolant_temp`, `voltage`, `fuel_level`, `engine_load`, `throttle_pos`, `source`), gerando `session_id = "<device_id>-<YYYYMMDD>-imp"` com `ON CONFLICT DO NOTHING`.
- **Conversão Automática de Unidades:** Arquivos CSV do Torque Pro com `GPS Speed (Meters/second)` têm a velocidade convertida automaticamente por `× 3.6` para `km/h`.
- **Especificação Binária Forense do Formato `.BRC` (Car Scanner v2 — validada na amostra real `2018-10-15 08-01-45.brc`):**
  - Strings codificadas com prefixo de comprimento **7-bit LEB128** (`read7BitStr`) + UTF-8.
  - **Cabeçalho:**
    1. `magic`: `"CARSCANNERRECORD"` (16 bytes)
    2. `version`: `u32` Little-Endian (`2`)
    3. `vin`: string (ex.: `"93YBSR7RHCJ923018"`)
    4. `car_name`: string (ex.: `"My car"`)
    5. `profile`: string (ex.: `"Dacia Logan II, Sandero II 1.0 B4D"`)
    6. `adapter`: string (ex.: `"BT OBDII []"`)
    7. `start_ticks`: `i64` LE (.NET `DateTime.Ticks` em incrementos de 100 ns desde `0001-01-01`; offset para Unix Epoch = `621_355_968_000_000_000`).
  - **Stream de Registros (Marcadores `u32` LE):**

| Marcador Hex (`u32 LE`) | Tipo | Estrutura dos Campos Subsequentes |
| :--- | :--- | :--- |
| `0x00D56190` | `SENSOR_DEF` | `sensor_id: u32 LE` + `full_name: 7bitStr` + `short_name: 7bitStr` + `unit_id: u32 LE` |
| `0x01274350` | `DATA_POINT` | `rel_time_sec: f64 LE` + `sensor_id: u32 LE` + `value: f64 LE` |
| `0x1F76FB5C` | `GPS_DATA` | `rel_time_sec: f64 LE` + `latitude: f64 LE` + `longitude: f64 LE` |

> [!NOTE]
> Quando um marcador desconhecido aparece (extensões de versão futura), o parser avança byte a byte (`pos -= 3` após leitura de 4 bytes) para ressincronizar no próximo marcador válido, garantindo resiliência na leitura de logs antigos e novos.

### 11.2 Camada de Processamento e Persistência (`collector-rs` + PostgreSQL 16)

- **Servidor Coletor (`collector-rs`):** Escrito em **Rust (Axum 0.7 + Tokio + sqlx + rustls)** consumindo **~1.1 MB de RAM** em produção (`db.jerffmar.com` / `node0.jerffmar.com`).
- **Modelo de Dados (`infra/schema_obdlog.sql`):**
  - `clientes`: E-mail único, status (`pendente`, `pago`, `expirado`, `cancelado`), plano anual.
  - `dispositivos`: Vínculo `(cliente_id, device_id)` com apelido, placa, marca, modelo, ano.
  - `assinaturas`: Pagamentos Web3 (`LTC`, `ETH`, `BTC`) com `txid`, confirmações mínimas (`3`) e margem de cotação (`2.0%`).
  - `obd_telemetria`: Série temporal principal com índices **`BRIN (timestamp)`**, **`B-Tree (device_id, timestamp DESC)`**, **`B-Tree (session_id, timestamp ASC)`** e **`GIN (raw_pids jsonb_path_ops)`**.
  - `ingestao_log`: Auditoria de `ip_origem INET`, `pids_recebidos`, status de aceitação.
- **Views Analíticas e Consolidação de Viagens:**
  - `vw_ultimos_dados`: Retorna via `DISTINCT ON (t.device_id) ... ORDER BY t.device_id, t.timestamp DESC` o último estado conhecido para o painel ao vivo.
  - `vw_resumo_viagens`: Consolida por `(session_id, device_id, cliente_id)` duração em minutos, `total_amostras`, `vel_media_kmh`, `vel_max_kmh`, `rpm_medio`, `rpm_maximo` e `temp_max_celsius`.
  - **Regra de Agregação de Viagens (`< 15 minutos`):** Amostras separadas por intervalo inferior a 15 minutos mantêm o mesmo `session_id` lógico, consolidando paradas breves (semáforos, abastecimento) numa única viagem contínua.

### 11.3 Camada de Exibição (`AutoMetrics Pro` — `frontend/`)

O frontend (`dashboard.html`, `upload.html`, `login.html`, `checkout.html`, `instrucoes.html`) consome a API REST JSON (`/api/veiculos/*`) em 5 módulos visuais:

1. **Tab `Ao Vivo` (Cockpit em Tempo Real):**
   - 8 *Gauges* digitais com barra de progresso proporcional: **RPM** (escala `6000`), **Velocidade** (`180 km/h`), **Temp. Arrefecimento** (`40–120 °C`), **Bateria** (`10–16 V`), **Combustível** (`%`), **Carga do Motor** (`%`), **TPS** (`%`) e **Consumo** (`L/h`).
   - 2 gráficos **Chart.js** de janela deslizante (`MAX_CHART_POINTS = 30`, sem animação para baixo uso de CPU): *RPM & Velocidade* e *Temperatura & Tensão Elétrica*.
   - Indicador de status `Ao Vivo` (verde quando `now - ultimo_contato < 10s`; offline com delta em segundos caso contrário).
2. **Tab `Mapa GPS` (`Leaflet.js` + OpenStreetMap Dark Mode):**
   - Estilização noturna via filtro CSS em `.leaflet-tile-pane` (sem chaves pagas de API).
   - Painel lateral de **Trajetos Gravados** com checkboxes de **seleção múltipla** (`TRIP_COLORS` distintos por viagem), somando dinamicamente distância Haversine (`calcDist`), velocidade máxima, média e total de amostras plotadas.
   - **Player de Replay Temporal:** Botões `Reproduzir` / `Pausar` (`200 ms/ponto`), `Reiniciar` e slider sincronizado movendo o marcador do veículo ao longo da polilinha.
3. **Tab `Histórico` (Sessões Consolidadas):** Tabela de viagens com ação `Ver Rota` conectada diretamente à aba do mapa.
4. **Tab `Diagnóstico` (Registros Brutos & CSV):** Últimas 200 amostras (janela de 120 min) com exportação instantânea client-side em `.CSV`.
5. **Tab `Importar / Dropbox OBD2` (e `upload.html`):** Drag-and-drop para `.BRC` (Car Scanner), `.CSV` (Car Scanner) e `.CSV` (Torque Pro) com parse client-side instantâneo, pré-visualização de rota no mapa + tabela das primeiras 20–25 linhas e envio em lotes de 200 registros para `/api/import/batch`.

---

## 12. Especificação de Construção do `FerrumOBD` (Core Embarcado em Rust)

O **`FerrumOBD`** (`ferrum-obd/`) é o motor embarcado open-source em Rust que substitui o coletor proprietário no veículo (rodando em centrais multimídia Android 10 de 1 GB de RAM, Raspberry Pi Zero ou daemon Termux/Linux), unindo a arquitetura modular do **AndrOBD** com a profundidade de protocolo e matemática do **Car Scanner**, exportando nativamente para `.BRC` v2, VictoriaMetrics, MQTT e **`AutoMetrics / OBDLog`** (`GET /OBDLog/upload` e `POST /api/import/batch`).

### 12.1 Workspace e Arquitetura em Camadas (`ferrum-obd/`)

| Crate / App | Responsabilidade Core | Regra de Memória / Zero-Copy |
| :--- | :--- | :--- |
| `obd-transport` | Traits `RawByteTransport` (RPITIT nativo, sem `async-trait`) e `CanFrameTransport`. Implementa `TcpElmTransport` (`TCP_NODELAY`), `SerialElmTransport` (USB/UART) e `ScriptedRingTransport`. | `PromptFramer` com buffer residual fixo de 512 bytes; zero `Vec`/`Box`. |
| `obd-protocol` | Parser Hex via `HEX_LUT: [u8; 256]`, `IsoTpReassembler` (arena estática `[u8; 4095]` + `strip_service_echo` + CEA), `Elm327Driver` (Shadow AT state, `010C1` line hint, `warm_reinit` pós-brownout, `Start/Stop` diag sequences, `TesterPresent 3E80`, `NRC 0x78`), `adapter_guard` (detecção de *Bad Adapters* & bloqueio SGW/SFD `NRC 0x33`), `HeaderAwareScheduler` (Tiers 0–3, display-driven + dependências). | **0 alocações de heap** no hot path de RX/TX/Parsing. |
| `obd-math` | `#![forbid(unsafe_code)]`. Lock-free `SensorTable<N>` (SeqLock atômico), `SharedVarBank` (`SetVar`/`SetVarOnce`/`GetVar`), VM RPN (`[f32; 24]`), compilador de fórmulas Car Scanner (`A..BZ`, `SIGNED`, `ShortSigned`, `GetBit`, `And`, `Shr`, `Shl`, `if(...)`, `PID(id)`), sensores virtuais (Speed-Density MAF, % Etanol via LTFT, L/h com DFCO, `AccelTimer` 0–100 km/h e forense EV BMS `ΔV > 50 mV`). | Pilha fixa na stack; proteção explícita contra divisão por zero / `NaN`. |
| `obd-pids` | Catálogo estático SAE Mode `01`/`02`/`03`/`06`/`07`/`0A`, `SupportedPidsBitmap` (`01 00..60`), decoder I/M Readiness (`01 01`), perfis OEM serializados em **`rkyv`** (`access::<ArchivedEcuProfile>` sem desserialização) com **Co-Frame Harvesting** e `ActionPidSpec`. | Leitura `rkyv` com **0 bytes de heap**. |
| `obd-telemetry` | `TelemetrySample` (16 bytes `#[repr(C)]`), `FixedSampleRing` com política de backpressure, spool binário `.tlog` com CRC32 por bloco, leitor/escritor binário **`.BRC` v2** compatível com Car Scanner, formatador VictoriaMetrics Line Protocol e ponte nativa **`OBDLog`** (`SessionConsolidator` `< 15 min` + `GET /OBDLog/upload` + `POST /api/import/batch`). | Buffers reutilizáveis sem alocações por amostra. |
| `obd-plugin-api` | C-ABI estável `#[repr(C)] PluginVTable` (inspiração AndrOBD) para extensões `.so` nativas sem IPC pesado. | Sem GC nem overhead Binder/AIDL. |
| `mcp-elm327-sim` | Simulador determinístico ELM327 / STN1110 / Clone v1.5 + Multi-ECU (`7E8`/`7E9`/BMS) + Servidor **MCP JSON-RPC 2.0** (`stdio`) com injeção de falhas (`NO_DATA`, `STOPPED`, `BUFFER_FULL`, `UDS_NRC_78`, `BROWNOUT_RESET_ECHO_ON`). | Execução local em TCP `127.0.0.1:0`. |
| `ferrum-daemon` | Daemon headless + `CountingAllocator` + leitor de RSS real do SO (`self-test`, `inspect-brc`, `poll`). | Gate automático: **0 hot-path allocs** e **RSS < 25 MB**. |

### 12.2 Orçamento de Memória Residente (Target: < 25 MB RSS; Nominal: ~11.6 MB)

- **Binário release (`opt-level="s"`, `lto="fat"`, `codegen-units=1`, `panic="abort"`, `strip="symbols"`):** `< 3.5 MB`.
- **Tokio runtime (`current_thread` ou 2 workers com stack 256 KB):** `~0.8 MB`.
- **Arenas estáticas (`obd-protocol` + `obd-math` LVC + `obd-telemetry` ring):** `~0.3 MB`.
- **Perfis `rkyv` + Spool local + TLS (`rustls`):** `~4.8 MB`.
- **Ponte Android JNI Zero-Copy:** Regiões compartilhadas via `DirectByteBuffer` (`SharedTelemetryPage`) lidas pelo `Choreographer.FrameCallback` sem alocações na JVM/ART.

### 12.3 RAG Técnico, Skills & Servidores MCP de Desenvolvimento

- **RAG Híbrido (Dense + BM25 + Filtros Hex):** Indexa normas (SAE J1979, ISO 15765-2/4, ISO 14230, ISO 14229), datasheets ELM327/STN, signalsets **OBDb**, logs `candump`/`.brc` e docs de crates Rust, com chunking atômico por `pid_spec`, `protocol_service`, `adapter_cmd` e `bus_trace`.
- **5 Skills Especializadas (`.agents/skills/`):**
  1. `elm327-statemachine-architect`
  2. `pid-compiler-codegen`
  3. `rust-lowram-auditor`
  4. `ecu-protocol-reverser`
  5. `virtual-sensor-physicist`
- **3 Servidores MCP:**
  1. `mcp-elm327-sim` (Simulador ELM327/ECU + injeção de falhas);
  2. `mcp-obd-registry` (Registro de PIDs + compilador/oráculo RPN);
  3. `mcp-rust-memprof` (Auditoria `CountingAllocator`/`dhat` + RSS/bloat gate).

### 12.4 Compatibilidade Universal Multimarcas e Engenharia Dedicada Dacia/Renault (`K7M` & `D4D`)

Para operar em frotas heterogêneas (1996–2026+) mantendo o orçamento de RAM residente abaixo de 25 MB, o `obd-pids::fleet` embute em `.rodata` um catálogo de **15 famílias veiculares** com seleção automática de protocolo (`ATSP0..9`), detecção de WMI/VIN e escolha dinâmica de estratégia MAF (`select_maf_strategy`):

- **Cobertura Específica Dacia/Renault `K7M` (1.6 8V, `1.598 L`) & `D4D` (1.0 16V, `0.999 L`):**
  - ECUs **Siemens/Continental `Sirius 32`, `EMS3132`, `EMS3134`, `Sagem S3000`** (Logan I, Sandero I, Clio II, Kangoo, Symbol, Twingo, Nissan March 1.0 16V) via **K-Line ISO 14230-4 KWP2000 Fast Init (`ATSP5`)** / 5-baud (`ATSP4`) e transição **Valeo `V40/V42` CAN (`ATSP6`)**.
  - Inicialização dedicada em `obd-protocol::elm327::configure_kline_session`: cabeçalho 3 bytes `ATSH 817AF1`, endereço de inicialização `ATIIA 7A`, *wakeup keep-alive* `ATWM 817AF13E`, abertura `81` (*StartCommunication*) e sessão `10 C0`, com deframing zero-alloc e verificação estrita de checksum módulo-256 em `obd-protocol::kline`.
  - Leitura OEM em bloco único **`Mode 0x21` (`21 A0`)** co-colhendo RPM, MAP (kPa), ECT (°C), tempo de injeção (`ms`) e avanço de ignição (`°`), além de MAF Virtual *Speed-Density* calibrado (`1.598 L` / `VE 0.84` no `K7M` e `0.999 L` / `VE 0.87` no `D4D`) pela ausência de sensor MAF físico (`01 10`).
- **Demais Famílias Nativas no Catálogo:** Renault/Dacia `B4D`/`H4M`/`K4M`/`H5H` CAN (`EMS3120/3125/3155`), VAG K-Line (`ME7.5`/`IAW 4GV`) & MQB UDS (`MED17`/`MG1`), Stellantis Fiat/Jeep (CAN 29-bit `18DA10F1` & 11-bit `IAW 7GF/10GF`) & PSA (`ME7.4.9`/`MED17.4`), GM/Chevrolet (`Multec H`/`E83`/`Sirius D42`), Ford (`J1850 PWM` & CAN), Toyota (`ISO 9141-2` & CAN), Honda PGM-FI (CAN 29-bit `18DA10F1`), Hyundai/Kia (`Kefico`), Nissan (`Consult-III+`), EV/PHEV BMS Universal e fallback `GenericObd2Auto`.

### 12.5 Aplicativo Android Nativo (`android-app/` + `ferrum-android-jni`)

A interface móvel e para centrais multimídia Android (API 26+ / Android 8.0–15, incluindo unidades 32-bit `armeabi-v7a` com 1 GB de RAM) conecta Jetpack Compose diretamente ao motor Rust via `cdylib` (`libferrum_android_jni.so`), compilado com alinhamento de página de **16 KB** para 64-bit e empacotado nas 3 ABIs (`arm64-v8a` ~710 KB, `armeabi-v7a` ~486 KB, `x86_64` ~771 KB):

- **Ponte Zero-Copy (`SharedTelemetryPage` 4096 B):** `ferrum-android-jni` expõe um `DirectByteBuffer` (`#[repr(C, align(8))]`, `LITTLE_ENDIAN`, protegido por *SeqLock*) lido a 10 Hz por `TelemetryPageReader` reutilizando um único `TelemetrySnapshot` (`FloatArray(32)`) sem alocações por frame na JVM/ART.
- **Transporte Unificado via Loopback (`BluetoothLoopbackBridge`):** Encaminha **Bluetooth Classic (RFCOMM SPP `00001101-...` com fallback inseguro)** e **BLE GATT (`FFF0`/`FFE0`)** sobre `127.0.0.1:<porta>` com buffers fixos de 256 B, mantendo 100% da máquina de estados ELM327/K-Line/ISO-TP/UDS concentrada em Rust, além de **Wi-Fi TCP** direto e **Simulador Integrado** offline.
- **Serviço em Segundo Plano & Integração OBDLog (`ObdForegroundService`):** Serviço `connectedDevice` que alimenta GPS (`nativeUpdateGps`), grava logs locais `.BRC v2` e sincroniza a 1 Hz com `https://node0.jerffmar.com/OBDLog/upload` (`collector-rs`).
- **Cockpit, HUD & Diagnóstico (`FerrumApp.kt`):** Layout adaptativo (`NavigationBar` em retrato / `NavigationRail` em centrais landscape), tacômetro `Canvas` zero-alloc, **Modo HUD Espelhado** (`scaleX = -1f` em fundo `#000000`), seletor das 15 famílias (destaque `K7M`/`D4D`), triagem de **Bad Adapters**, testador interativo de fórmulas Car Scanner (`obd-math` RPN) e painel **EV BMS** (alerta *Red Flag* para delta > 50 mV).
- **Artefato Automático na Raiz:** As tasks Gradle `copyDebugApkToRoot` e `copyReleaseApkToRoot` (via `finalizedBy`) copiam automaticamente `FerrumOBD-debug.apk` / `FerrumOBD-release.apk` para a raiz do repositório (`c:\Users\jerff\Documents\OBDLog\`) após cada compilação.
