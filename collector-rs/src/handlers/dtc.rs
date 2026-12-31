use axum::{
    extract::{Path, Query, State},
    http::StatusCode,
    response::IntoResponse,
    Json,
};
use serde::{Deserialize, Serialize};
use sqlx::PgPool;
use tracing::{error, info};

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct DtcEntry {
    pub code: String,
    pub title: String,
    pub description: String,
    pub system: String,
    pub severity: String,
}

fn row_to_entry((code, title, description, system, severity): (String, String, String, String, String)) -> DtcEntry {
    DtcEntry { code, title, description, system, severity }
}

#[derive(Debug, Deserialize)]
pub struct DtcListQuery {
    pub codes: Option<String>,
}

/// Seed data: ~100 of the most common OBD-II DTC codes in Portuguese.
const SEED_DTCS: &[(&str, &str, &str, &str, &str)] = &[
    // Powertrain — Fuel & Air Metering (P0010–P0299)
    ("P0010", "Atuador do comando de válvulas (Banco 1) — circuito", "Falha elétrica no circuito do solenoide de variação de fase do comando.", "Motor", "medium"),
    ("P0011", "Comando de válvulas (Banco 1) — avanço excessivo", "Fase do comando de admissão adiantada além do esperado; verifique óleo e solenoide.", "Motor", "medium"),
    ("P0012", "Comando de válvulas (Banco 1) — atraso excessivo", "Fase do comando de admissão atrasada além do esperado; verifique pressão de óleo.", "Motor", "medium"),
    ("P0016", "Correlação virabrequim / comando (Banco 1)", "Sincronismo fora de fase entre CKP e CMP; verifique correia/corrente dentada.", "Motor", "high"),
    ("P0030", "Sonda lambda aquecida (B1S1) — circuito do aquecedor", "Circuito elétrico da resistência de aquecimento da sonda pré-catalisador aberto ou em curto.", "Escape", "medium"),
    ("P0036", "Sonda lambda aquecida (B1S2) — circuito do aquecedor", "Falha no aquecedor da sonda lambda pós-catalisador.", "Escape", "low"),
    ("P0100", "Sensor MAF — falha no circuito", "Sinal ausente ou incorreto do sensor de fluxo de massa de ar.", "Admissão", "medium"),
    ("P0101", "Sensor MAF — faixa/desempenho", "Leitura de fluxo de ar fora da faixa esperada; pode ser sujeira ou entrada de ar falsa.", "Admissão", "medium"),
    ("P0102", "Sensor MAF — sinal baixo", "Tensão do sensor de massa de ar abaixo do limite mínimo.", "Admissão", "medium"),
    ("P0103", "Sensor MAF — sinal alto", "Tensão do sensor de massa de ar acima do limite máximo.", "Admissão", "medium"),
    ("P0105", "Sensor MAP — falha no circuito", "Circuito elétrico do sensor de pressão absoluta do coletor com defeito.", "Admissão", "medium"),
    ("P0106", "Sensor MAP — faixa/desempenho", "Leitura de pressão do coletor inconsistente com rotação e borboleta.", "Admissão", "medium"),
    ("P0107", "Sensor MAP — sinal baixo", "Tensão do sensor MAP abaixo do mínimo (curto à massa ou sensor defeituoso).", "Admissão", "medium"),
    ("P0108", "Sensor MAP — sinal alto", "Tensão do sensor MAP acima do máximo (fio aberto ou mangueira desconectada).", "Admissão", "medium"),
    ("P0110", "Sensor IAT — falha no circuito", "Circuito do sensor de temperatura do ar de admissão com defeito.", "Admissão", "low"),
    ("P0112", "Sensor IAT — sinal baixo", "Temperatura do ar de admissão lida como muito alta (curto à massa).", "Admissão", "low"),
    ("P0113", "Sensor IAT — sinal alto", "Temperatura do ar de admissão lida como muito baixa (circuito aberto).", "Admissão", "low"),
    ("P0115", "Sensor de temperatura da água (ECT) — circuito", "Falha elétrica no sensor de temperatura do líquido de arrefecimento.", "Arrefecimento", "medium"),
    ("P0116", "Sensor ECT — faixa/desempenho", "Leitura de temperatura da água incoerente com o tempo de funcionamento.", "Arrefecimento", "medium"),
    ("P0117", "Sensor ECT — sinal baixo", "Tensão baixa indicando temperatura extremamente alta ou curto à massa.", "Arrefecimento", "high"),
    ("P0118", "Sensor ECT — sinal alto", "Tensão alta indicando circuito aberto no sensor de temperatura do motor.", "Arrefecimento", "medium"),
    ("P0120", "Sensor de posição da borboleta (TPS) — circuito", "Falha no circuito A do sensor de posição do corpo de borboleta.", "Admissão", "medium"),
    ("P0121", "Sensor TPS — faixa/desempenho", "Sinal do sensor TPS inconsistente com a carga do motor.", "Admissão", "medium"),
    ("P0122", "Sensor TPS — sinal baixo", "Tensão do sensor TPS abaixo do limite mínimo.", "Admissão", "medium"),
    ("P0123", "Sensor TPS — sinal alto", "Tensão do sensor TPS acima do limite máximo.", "Admissão", "medium"),
    ("P0125", "Temperatura insuficiente para malha fechada", "Motor não atingiu temperatura mínima de trabalho; verifique válvula termostática.", "Arrefecimento", "low"),
    ("P0128", "Termostato travado aberto", "Temperatura do líquido de arrefecimento abaixo do normal durante condução.", "Arrefecimento", "low"),
    ("P0130", "Sonda lambda (B1S1) — falha no circuito", "Sinal incorreto ou circuito aberto na sonda lambda pré-catalisador.", "Escape", "medium"),
    ("P0131", "Sonda lambda (B1S1) — tensão baixa", "Sinal da sonda pré-catalisador preso em nível baixo (mistura pobre ou curto).", "Escape", "medium"),
    ("P0132", "Sonda lambda (B1S1) — tensão alta", "Sinal da sonda pré-catalisador preso em nível alto (mistura rica ou curto).", "Escape", "medium"),
    ("P0133", "Sonda lambda (B1S1) — resposta lenta", "Sonda pré-catalisador envelhecida ou contaminada; transição pobre/rica lenta.", "Escape", "medium"),
    ("P0134", "Sonda lambda (B1S1) — sem atividade", "Nenhuma variação de tensão detectada na sonda pré-catalisador.", "Escape", "medium"),
    ("P0135", "Sonda lambda (B1S1) — aquecedor", "Mau funcionamento do circuito de aquecimento da sonda pré-catalisador.", "Escape", "medium"),
    ("P0136", "Sonda lambda (B1S2) — falha no circuito", "Falha elétrica na sonda lambda pós-catalisador.", "Escape", "low"),
    ("P0138", "Sonda lambda (B1S2) — tensão alta", "Sinal alto na sonda pós-catalisador.", "Escape", "low"),
    ("P0140", "Sonda lambda (B1S2) — sem atividade", "Sonda pós-catalisador não apresenta variação de sinal.", "Escape", "low"),
    ("P0141", "Sonda lambda (B1S2) — aquecedor", "Circuito de aquecimento da sonda pós-catalisador com falha.", "Escape", "low"),
    ("P0170", "Correção de combustível (Banco 1) — falha", "Ajuste de mistura ar/combustível fora da faixa esperada.", "Combustível", "medium"),
    ("P0171", "Mistura pobre (Banco 1)", "Excesso de ar ou falta de combustível. Verifique entrada falsa de ar, bicos, bomba ou sonda.", "Combustível", "medium"),
    ("P0172", "Mistura rica (Banco 1)", "Excesso de combustível ou pouco ar. Verifique bicos gotejando, regulador de pressão ou MAP.", "Combustível", "medium"),
    ("P0174", "Mistura pobre (Banco 2)", "Banco 2 operando com excesso de ar ou falta de combustível.", "Combustível", "medium"),
    ("P0175", "Mistura rica (Banco 2)", "Banco 2 operando com excesso de combustível.", "Combustível", "medium"),
    ("P0191", "Sensor de pressão da flauta — faixa/desempenho", "Leitura incorreta de pressão de combustível no rail.", "Combustível", "high"),
    ("P0195", "Sensor de temperatura do óleo — circuito", "Falha no circuito do sensor de temperatura do óleo do motor.", "Motor", "low"),
    ("P0201", "Bico injetor cilindro 1 — circuito", "Falha elétrica no circuito ou bobina do injetor do cilindro 1.", "Combustível", "high"),
    ("P0202", "Bico injetor cilindro 2 — circuito", "Falha elétrica no circuito ou bobina do injetor do cilindro 2.", "Combustível", "high"),
    ("P0203", "Bico injetor cilindro 3 — circuito", "Falha elétrica no circuito ou bobina do injetor do cilindro 3.", "Combustível", "high"),
    ("P0204", "Bico injetor cilindro 4 — circuito", "Falha elétrica no circuito ou bobina do injetor do cilindro 4.", "Combustível", "high"),
    ("P0217", "Superaquecimento do motor", "Temperatura do líquido de arrefecimento excedeu o limite seguro. Pare o veículo!", "Arrefecimento", "high"),
    ("P0230", "Relé da bomba de combustível — circuito primário", "Falha elétrica no comando do relé da bomba de combustível.", "Combustível", "high"),
    ("P0261", "Injetor cilindro 1 — sinal baixo", "Curto à massa ou baixa corrente no injetor 1.", "Combustível", "high"),
    ("P0264", "Injetor cilindro 2 — sinal baixo", "Curto à massa ou baixa corrente no injetor 2.", "Combustível", "high"),
    ("P0267", "Injetor cilindro 3 — sinal baixo", "Curto à massa ou baixa corrente no injetor 3.", "Combustível", "high"),
    ("P0270", "Injetor cilindro 4 — sinal baixo", "Curto à massa ou baixa corrente no injetor 4.", "Combustível", "high"),
    // Ignition & Misfire (P0300–P0399)
    ("P0300", "Falha de ignição aleatória / múltiplos cilindros", "Misfire detectado em mais de um cilindro. Verifique velas, cabos, bobina, bicos e combustível.", "Ignição", "high"),
    ("P0301", "Falha de ignição no cilindro 1", "Combustão falhando no cilindro 1. Inspecione vela, bobina e bico injetor.", "Ignição", "high"),
    ("P0302", "Falha de ignição no cilindro 2", "Combustão falhando no cilindro 2. Inspecione vela, bobina e bico injetor.", "Ignição", "high"),
    ("P0303", "Falha de ignição no cilindro 3", "Combustão falhando no cilindro 3. Inspecione vela, bobina e bico injetor.", "Ignição", "high"),
    ("P0304", "Falha de ignição no cilindro 4", "Combustão falhando no cilindro 4. Inspecione vela, bobina e bico injetor.", "Ignição", "high"),
    ("P0313", "Falha de ignição com tanque baixo", "Misfire associado a nível muito baixo de combustível.", "Ignição", "medium"),
    ("P0325", "Sensor de detonação (Banco 1) — circuito", "Falha elétrica no sensor de batida de pino (knock sensor).", "Ignição", "medium"),
    ("P0327", "Sensor de detonação — sinal baixo", "Sinal do sensor de detonação abaixo do limite esperado.", "Ignição", "medium"),
    ("P0335", "Sensor de rotação (CKP) — circuito", "Sem sinal ou falha no sensor de posição do virabrequim.", "Ignição", "high"),
    ("P0336", "Sensor de rotação (CKP) — faixa/desempenho", "Sinal irregular do sensor de rotação; verifique roda fônica e chicote.", "Ignição", "high"),
    ("P0340", "Sensor de fase (CMP) — circuito", "Falha no sensor de posição do comando de válvulas.", "Ignição", "medium"),
    ("P0341", "Sensor de fase (CMP) — faixa/desempenho", "Sinal inconsistente do sensor de comando de válvulas.", "Ignição", "medium"),
    ("P0351", "Bobina de ignição A — circuito primário/secundário", "Falha elétrica na bobina de ignição A (cilindros 1/4 em sistemas wasted spark).", "Ignição", "high"),
    ("P0352", "Bobina de ignição B — circuito primário/secundário", "Falha elétrica na bobina de ignição B (cilindros 2/3 em sistemas wasted spark).", "Ignição", "high"),
    ("P0353", "Bobina de ignição C — circuito primário/secundário", "Falha elétrica na bobina de ignição C.", "Ignição", "high"),
    ("P0354", "Bobina de ignição D — circuito primário/secundário", "Falha elétrica na bobina de ignição D.", "Ignição", "high"),
    // Auxiliary Emissions & Catalyst (P0400–P0499)
    ("P0400", "Sistema EGR — falha de fluxo", "Fluxo insuficiente ou excessivo na válvula de recirculação de gases.", "Emissões", "low"),
    ("P0401", "Sistema EGR — fluxo insuficiente", "Passagem de gases EGR obstruída ou válvula travada fechada.", "Emissões", "low"),
    ("P0420", "Eficiência do catalisador abaixo do limite (Banco 1)", "Catalisador degradado, escapamento furado ou sonda lambda defeituosa.", "Escape", "medium"),
    ("P0430", "Eficiência do catalisador abaixo do limite (Banco 2)", "Catalisador do banco 2 com baixa conversão.", "Escape", "medium"),
    ("P0440", "Sistema EVAP — falha geral", "Vazamento ou falha no sistema de controle de vapores de combustível.", "Emissões", "low"),
    ("P0441", "Sistema EVAP — fluxo de purga incorreto", "Válvula de purga do cânister travada ou obstruída.", "Emissões", "low"),
    ("P0442", "Sistema EVAP — pequeno vazamento", "Pequeno vazamento detectado (ex.: tampa do tanque mal fechada).", "Emissões", "low"),
    ("P0443", "Válvula de purga do cânister — circuito", "Falha elétrica no solenoide de purga do cânister.", "Emissões", "low"),
    ("P0446", "Controle de ventilação EVAP — circuito", "Falha na válvula de ventilação do cânister.", "Emissões", "low"),
    ("P0455", "Sistema EVAP — grande vazamento", "Vazamento acentuado no sistema de vapores (tampa aberta ou mangueira solta).", "Emissões", "low"),
    ("P0480", "Relé da ventoinha 1 — circuito de controle", "Falha elétrica no acionamento do eletroventilador do radiador.", "Arrefecimento", "high"),
    ("P0481", "Relé da ventoinha 2 — circuito de controle", "Falha elétrica na segunda velocidade do eletroventilador.", "Arrefecimento", "high"),
    // Speed, Idle & System Voltage (P0500–P0699)
    ("P0500", "Sensor de velocidade do veículo (VSS) — circuito", "Sem sinal de velocidade na ECU ou falha no sensor de velocidade.", "Transmissão", "medium"),
    ("P0505", "Controle de marcha lenta — falha", "Sistema de controle de marcha lenta não mantém a rotação alvo.", "Admissão", "low"),
    ("P0506", "Marcha lenta abaixo do esperado", "Rotação de marcha lenta mais baixa que a especificada; limpe o corpo de borboleta.", "Admissão", "low"),
    ("P0507", "Marcha lenta acima do esperado", "Rotação de marcha lenta alta; verifique entrada falsa de ar ou borboleta suja.", "Admissão", "low"),
    ("P0560", "Tensão do sistema — falha", "Tensão da bateria/alternador instável.", "Elétrica", "medium"),
    ("P0562", "Tensão do sistema baixa", "Bateria fraca ou alternador não carregando corretamente.", "Elétrica", "high"),
    ("P0563", "Tensão do sistema alta", "Regulador de voltagem do alternador com falha (sobretensão).", "Elétrica", "high"),
    ("P0606", "Falha interna da ECU (PCM)", "Erro interno do processador da central de injeção.", "ECU", "high"),
    ("P0638", "Atuador de controle da borboleta — faixa/desempenho", "Corpo de borboleta eletrônico não acompanha o comando da ECU.", "Admissão", "high"),
    // Transmission (P0700–P0740)
    ("P0700", "Sistema de controle da transmissão — falha", "A central do câmbio registrou um código de erro específico.", "Transmissão", "medium"),
    ("P0715", "Sensor de velocidade de entrada da transmissão", "Falha no sinal do sensor de rotação da entrada do câmbio.", "Transmissão", "medium"),
    ("P0720", "Sensor de velocidade de saída da transmissão", "Falha no sinal do sensor de rotação da saída do câmbio.", "Transmissão", "medium"),
    ("P0740", "Embreagem do conversor de torque — circuito", "Falha elétrica no solenoide de bloqueio (lock-up) do conversor.", "Transmissão", "medium"),
    // Chassis / ABS (C)
    ("C0035", "Sensor de velocidade da roda dianteira esquerda", "Sinal ausente ou irregular no sensor ABS dianteiro esquerdo.", "ABS", "medium"),
    ("C0040", "Sensor de velocidade da roda dianteira direita", "Sinal ausente ou irregular no sensor ABS dianteiro direito.", "ABS", "medium"),
    ("C0045", "Sensor de velocidade da roda traseira esquerda", "Sinal ausente ou irregular no sensor ABS traseiro esquerdo.", "ABS", "medium"),
    ("C0050", "Sensor de velocidade da roda traseira direita", "Sinal ausente ou irregular no sensor ABS traseiro direito.", "ABS", "medium"),
    // Body (B)
    ("B0001", "Airbag do motorista — circuito estágio 1", "Resistência fora da faixa ou circuito aberto no airbag do motorista.", "Segurança", "high"),
    // Network / CAN (U)
    ("U0001", "Barramento CAN de alta velocidade — falha", "Erro de comunicação ou curto no barramento CAN principal.", "Rede CAN", "high"),
    ("U0100", "Perda de comunicação com ECU do motor (ECM)", "Módulo perdeu comunicação CAN com a central de injeção.", "Rede CAN", "high"),
    ("U0101", "Perda de comunicação com módulo da transmissão (TCM)", "Sem comunicação CAN com o módulo do câmbio.", "Rede CAN", "medium"),
    ("U0121", "Perda de comunicação com módulo ABS", "Sem comunicação CAN com a central do ABS.", "Rede CAN", "medium"),
    ("U0140", "Perda de comunicação com módulo da carroceria (BCM/UCH)", "Sem comunicação CAN com a UCH / BCM.", "Rede CAN", "medium"),
    ("U0155", "Perda de comunicação com painel de instrumentos", "Sem comunicação CAN com o cluster/painel.", "Rede CAN", "medium"),
];

pub async fn init_dtc_catalog(pool: &PgPool) -> anyhow::Result<()> {
    sqlx::query(
        r#"
        CREATE TABLE IF NOT EXISTS dtc_catalog (
            code VARCHAR(10) PRIMARY KEY,
            title TEXT NOT NULL,
            description TEXT NOT NULL DEFAULT '',
            system_group VARCHAR(64) NOT NULL DEFAULT 'Motor',
            severity VARCHAR(16) NOT NULL DEFAULT 'medium',
            updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
        )
        "#,
    )
    .execute(pool)
    .await?;

    for (code, title, description, system_group, severity) in SEED_DTCS {
        sqlx::query(
            r#"
            INSERT INTO dtc_catalog (code, title, description, system_group, severity)
            VALUES ($1, $2, $3, $4, $5)
            ON CONFLICT (code) DO NOTHING
            "#,
        )
        .bind(code)
        .bind(title)
        .bind(description)
        .bind(system_group)
        .bind(severity)
        .execute(pool)
        .await?;
    }

    info!("Catálogo DTC inicializado ({} códigos seed verificados)", SEED_DTCS.len());
    Ok(())
}

pub async fn get_dtc_by_code(
    State(pool): State<PgPool>,
    Path(raw_code): Path<String>,
) -> impl IntoResponse {
    let code = raw_code.trim().to_uppercase();
    if code.is_empty() || code.len() > 10 {
        return (
            StatusCode::BAD_REQUEST,
            Json(serde_json::json!({ "error": "invalid_code", "code": code })),
        )
            .into_response();
    }

    match sqlx::query_as::<_, (String, String, String, String, String)>(
        "SELECT code, title, description, system_group, severity FROM dtc_catalog WHERE code = $1",
    )
    .bind(&code)
    .fetch_optional(&pool)
    .await
    {
        Ok(Some(row)) => (StatusCode::OK, Json(row_to_entry(row))).into_response(),
        Ok(None) => (
            StatusCode::NOT_FOUND,
            Json(serde_json::json!({ "error": "not_found", "code": code })),
        )
            .into_response(),
        Err(e) => {
            error!("Erro ao consultar DTC {}: {}", code, e);
            (
                StatusCode::INTERNAL_SERVER_ERROR,
                Json(serde_json::json!({ "error": "db_error" })),
            )
                .into_response()
        }
    }
}

pub async fn list_dtcs(
    State(pool): State<PgPool>,
    Query(params): Query<DtcListQuery>,
) -> impl IntoResponse {
    let result = if let Some(codes_param) = params.codes {
        let codes: Vec<String> = codes_param
            .split(',')
            .map(|c| c.trim().to_uppercase())
            .filter(|c| !c.is_empty() && c.len() <= 10)
            .collect();
        if codes.is_empty() {
            return (StatusCode::OK, Json(Vec::<DtcEntry>::new())).into_response();
        }
        sqlx::query_as::<_, (String, String, String, String, String)>(
            "SELECT code, title, description, system_group, severity FROM dtc_catalog WHERE code = ANY($1) ORDER BY code",
        )
        .bind(&codes)
        .fetch_all(&pool)
        .await
    } else {
        sqlx::query_as::<_, (String, String, String, String, String)>(
            "SELECT code, title, description, system_group, severity FROM dtc_catalog ORDER BY code LIMIT 500",
        )
        .fetch_all(&pool)
        .await
    };

    match result {
        Ok(rows) => {
            let entries: Vec<DtcEntry> = rows.into_iter().map(row_to_entry).collect();
            (StatusCode::OK, Json(entries)).into_response()
        }
        Err(e) => {
            error!("Erro ao listar catálogo DTC: {}", e);
            (
                StatusCode::INTERNAL_SERVER_ERROR,
                Json(serde_json::json!({ "error": "db_error" })),
            )
                .into_response()
        }
    }
}
