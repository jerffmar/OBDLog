package com.autometrics.ferrumobd.ui

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class DtcEntry(
    val code: String,
    val title: String,
    val description: String = "",
    val system: String = "Motor",
    val severity: String = "medium",
    val fromServer: Boolean = false,
)

object DtcCatalog {
    private val localMap: Map<String, DtcEntry> = listOf(
        // Powertrain — Fuel & Air Metering (P0010–P0299)
        DtcEntry("P0010", "Atuador do comando de válvulas (Banco 1) — circuito", "Falha elétrica no circuito do solenoide de variação de fase do comando.", "Motor", "medium"),
        DtcEntry("P0011", "Comando de válvulas (Banco 1) — avanço excessivo", "Fase do comando de admissão adiantada além do esperado; verifique óleo e solenoide.", "Motor", "medium"),
        DtcEntry("P0012", "Comando de válvulas (Banco 1) — atraso excessivo", "Fase do comando de admissão atrasada além do esperado; verifique pressão de óleo.", "Motor", "medium"),
        DtcEntry("P0016", "Correlação virabrequim / comando (Banco 1)", "Sincronismo fora de fase entre CKP e CMP; verifique correia/corrente dentada.", "Motor", "high"),
        DtcEntry("P0030", "Sonda lambda aquecida (B1S1) — circuito do aquecedor", "Circuito elétrico da resistência de aquecimento da sonda pré-catalisador aberto ou em curto.", "Escape", "medium"),
        DtcEntry("P0036", "Sonda lambda aquecida (B1S2) — circuito do aquecedor", "Falha no aquecedor da sonda lambda pós-catalisador.", "Escape", "low"),
        DtcEntry("P0100", "Sensor MAF — falha no circuito", "Sinal ausente ou incorreto do sensor de fluxo de massa de ar.", "Admissão", "medium"),
        DtcEntry("P0101", "Sensor MAF — faixa/desempenho", "Leitura de fluxo de ar fora da faixa esperada; pode ser sujeira ou entrada de ar falsa.", "Admissão", "medium"),
        DtcEntry("P0102", "Sensor MAF — sinal baixo", "Tensão do sensor de massa de ar abaixo do limite mínimo.", "Admissão", "medium"),
        DtcEntry("P0103", "Sensor MAF — sinal alto", "Tensão do sensor de massa de ar acima do limite máximo.", "Admissão", "medium"),
        DtcEntry("P0105", "Sensor MAP — falha no circuito", "Circuito elétrico do sensor de pressão absoluta do coletor com defeito.", "Admissão", "medium"),
        DtcEntry("P0106", "Sensor MAP — faixa/desempenho", "Leitura de pressão do coletor inconsistente com rotação e borboleta.", "Admissão", "medium"),
        DtcEntry("P0107", "Sensor MAP — sinal baixo", "Tensão do sensor MAP abaixo do mínimo (curto à massa ou sensor defeituoso).", "Admissão", "medium"),
        DtcEntry("P0108", "Sensor MAP — sinal alto", "Tensão do sensor MAP acima do máximo (fio aberto ou mangueira desconectada).", "Admissão", "medium"),
        DtcEntry("P0110", "Sensor IAT — falha no circuito", "Circuito do sensor de temperatura do ar de admissão com defeito.", "Admissão", "low"),
        DtcEntry("P0112", "Sensor IAT — sinal baixo", "Temperatura do ar de admissão lida como muito alta (curto à massa).", "Admissão", "low"),
        DtcEntry("P0113", "Sensor IAT — sinal alto", "Temperatura do ar de admissão lida como muito baixa (circuito aberto).", "Admissão", "low"),
        DtcEntry("P0115", "Sensor de temperatura da água (ECT) — circuito", "Falha elétrica no sensor de temperatura do líquido de arrefecimento.", "Arrefecimento", "medium"),
        DtcEntry("P0116", "Sensor ECT — faixa/desempenho", "Leitura de temperatura da água incoerente com o tempo de funcionamento.", "Arrefecimento", "medium"),
        DtcEntry("P0117", "Sensor ECT — sinal baixo", "Tensão baixa indicando temperatura extremamente alta ou curto à massa.", "Arrefecimento", "high"),
        DtcEntry("P0118", "Sensor ECT — sinal alto", "Tensão alta indicando circuito aberto no sensor de temperatura do motor.", "Arrefecimento", "medium"),
        DtcEntry("P0120", "Sensor de posição da borboleta (TPS) — circuito", "Falha no circuito A do sensor de posição do corpo de borboleta.", "Admissão", "medium"),
        DtcEntry("P0121", "Sensor TPS — faixa/desempenho", "Sinal do sensor TPS inconsistente com a carga do motor.", "Admissão", "medium"),
        DtcEntry("P0122", "Sensor TPS — sinal baixo", "Tensão do sensor TPS abaixo do limite mínimo.", "Admissão", "medium"),
        DtcEntry("P0123", "Sensor TPS — sinal alto", "Tensão do sensor TPS acima do limite máximo.", "Admissão", "medium"),
        DtcEntry("P0125", "Temperatura insuficiente para malha fechada", "Motor não atingiu temperatura mínima de trabalho; verifique válvula termostática.", "Arrefecimento", "low"),
        DtcEntry("P0128", "Termostato travado aberto", "Temperatura do líquido de arrefecimento abaixo do normal durante condução.", "Arrefecimento", "low"),
        DtcEntry("P0130", "Sonda lambda (B1S1) — falha no circuito", "Sinal incorreto ou circuito aberto na sonda lambda pré-catalisador.", "Escape", "medium"),
        DtcEntry("P0131", "Sonda lambda (B1S1) — tensão baixa", "Sinal da sonda pré-catalisador preso em nível baixo (mistura pobre ou curto).", "Escape", "medium"),
        DtcEntry("P0132", "Sonda lambda (B1S1) — tensão alta", "Sinal da sonda pré-catalisador preso em nível alto (mistura rica ou curto).", "Escape", "medium"),
        DtcEntry("P0133", "Sonda lambda (B1S1) — resposta lenta", "Sonda pré-catalisador envelhecida ou contaminada; transição pobre/rica lenta.", "Escape", "medium"),
        DtcEntry("P0134", "Sonda lambda (B1S1) — sem atividade", "Nenhuma variação de tensão detectada na sonda pré-catalisador.", "Escape", "medium"),
        DtcEntry("P0135", "Sonda lambda (B1S1) — aquecedor", "Mau funcionamento do circuito de aquecimento da sonda pré-catalisador.", "Escape", "medium"),
        DtcEntry("P0136", "Sonda lambda (B1S2) — falha no circuito", "Falha elétrica na sonda lambda pós-catalisador.", "Escape", "low"),
        DtcEntry("P0138", "Sonda lambda (B1S2) — tensão alta", "Sinal alto na sonda pós-catalisador.", "Escape", "low"),
        DtcEntry("P0140", "Sonda lambda (B1S2) — sem atividade", "Sonda pós-catalisador não apresenta variação de sinal.", "Escape", "low"),
        DtcEntry("P0141", "Sonda lambda (B1S2) — aquecedor", "Circuito de aquecimento da sonda pós-catalisador com falha.", "Escape", "low"),
        DtcEntry("P0170", "Correção de combustível (Banco 1) — falha", "Ajuste de mistura ar/combustível fora da faixa esperada.", "Combustível", "medium"),
        DtcEntry("P0171", "Mistura pobre (Banco 1)", "Excesso de ar ou falta de combustível. Verifique entrada falsa de ar, bicos, bomba ou sonda.", "Combustível", "medium"),
        DtcEntry("P0172", "Mistura rica (Banco 1)", "Excesso de combustível ou pouco ar. Verifique bicos gotejando, regulador de pressão ou MAP.", "Combustível", "medium"),
        DtcEntry("P0174", "Mistura pobre (Banco 2)", "Banco 2 operando com excesso de ar ou falta de combustível.", "Combustível", "medium"),
        DtcEntry("P0175", "Mistura rica (Banco 2)", "Banco 2 operando com excesso de combustível.", "Combustível", "medium"),
        DtcEntry("P0191", "Sensor de pressão da flauta — faixa/desempenho", "Leitura incorreta de pressão de combustível no rail.", "Combustível", "high"),
        DtcEntry("P0195", "Sensor de temperatura do óleo — circuito", "Falha no circuito do sensor de temperatura do óleo do motor.", "Motor", "low"),
        DtcEntry("P0201", "Bico injetor cilindro 1 — circuito", "Falha elétrica no circuito ou bobina do injetor do cilindro 1.", "Combustível", "high"),
        DtcEntry("P0202", "Bico injetor cilindro 2 — circuito", "Falha elétrica no circuito ou bobina do injetor do cilindro 2.", "Combustível", "high"),
        DtcEntry("P0203", "Bico injetor cilindro 3 — circuito", "Falha elétrica no circuito ou bobina do injetor do cilindro 3.", "Combustível", "high"),
        DtcEntry("P0204", "Bico injetor cilindro 4 — circuito", "Falha elétrica no circuito ou bobina do injetor do cilindro 4.", "Combustível", "high"),
        DtcEntry("P0217", "Superaquecimento do motor", "Temperatura do líquido de arrefecimento excedeu o limite seguro. Pare o veículo!", "Arrefecimento", "high"),
        DtcEntry("P0230", "Relé da bomba de combustível — circuito primário", "Falha elétrica no comando do relé da bomba de combustível.", "Combustível", "high"),
        DtcEntry("P0261", "Injetor cilindro 1 — sinal baixo", "Curto à massa ou baixa corrente no injetor 1.", "Combustível", "high"),
        DtcEntry("P0264", "Injetor cilindro 2 — sinal baixo", "Curto à massa ou baixa corrente no injetor 2.", "Combustível", "high"),
        DtcEntry("P0267", "Injetor cilindro 3 — sinal baixo", "Curto à massa ou baixa corrente no injetor 3.", "Combustível", "high"),
        DtcEntry("P0270", "Injetor cilindro 4 — sinal baixo", "Curto à massa ou baixa corrente no injetor 4.", "Combustível", "high"),
        // Ignition & Misfire (P0300–P0399)
        DtcEntry("P0300", "Falha de ignição aleatória / múltiplos cilindros", "Misfire detectado em mais de um cilindro. Verifique velas, cabos, bobina, bicos e combustível.", "Ignição", "high"),
        DtcEntry("P0301", "Falha de ignição no cilindro 1", "Combustão falhando no cilindro 1. Inspecione vela, bobina e bico injetor.", "Ignição", "high"),
        DtcEntry("P0302", "Falha de ignição no cilindro 2", "Combustão falhando no cilindro 2. Inspecione vela, bobina e bico injetor.", "Ignição", "high"),
        DtcEntry("P0303", "Falha de ignição no cilindro 3", "Combustão falhando no cilindro 3. Inspecione vela, bobina e bico injetor.", "Ignição", "high"),
        DtcEntry("P0304", "Falha de ignição no cilindro 4", "Combustão falhando no cilindro 4. Inspecione vela, bobina e bico injetor.", "Ignição", "high"),
        DtcEntry("P0313", "Falha de ignição com tanque baixo", "Misfire associado a nível muito baixo de combustível.", "Ignição", "medium"),
        DtcEntry("P0325", "Sensor de detonação (Banco 1) — circuito", "Falha elétrica no sensor de batida de pino (knock sensor).", "Ignição", "medium"),
        DtcEntry("P0327", "Sensor de detonação — sinal baixo", "Sinal do sensor de detonação abaixo do limite esperado.", "Ignição", "medium"),
        DtcEntry("P0335", "Sensor de rotação (CKP) — circuito", "Sem sinal ou falha no sensor de posição do virabrequim.", "Ignição", "high"),
        DtcEntry("P0336", "Sensor de rotação (CKP) — faixa/desempenho", "Sinal irregular do sensor de rotação; verifique roda fônica e chicote.", "Ignição", "high"),
        DtcEntry("P0340", "Sensor de fase (CMP) — circuito", "Falha no sensor de posição do comando de válvulas.", "Ignição", "medium"),
        DtcEntry("P0341", "Sensor de fase (CMP) — faixa/desempenho", "Sinal inconsistente do sensor de comando de válvulas.", "Ignição", "medium"),
        DtcEntry("P0351", "Bobina de ignição A — circuito primário/secundário", "Falha elétrica na bobina de ignição A (cilindros 1/4 em sistemas wasted spark).", "Ignição", "high"),
        DtcEntry("P0352", "Bobina de ignição B — circuito primário/secundário", "Falha elétrica na bobina de ignição B (cilindros 2/3 em sistemas wasted spark).", "Ignição", "high"),
        DtcEntry("P0353", "Bobina de ignição C — circuito primário/secundário", "Falha elétrica na bobina de ignição C.", "Ignição", "high"),
        DtcEntry("P0354", "Bobina de ignição D — circuito primário/secundário", "Falha elétrica na bobina de ignição D.", "Ignição", "high"),
        // Auxiliary Emissions & Catalyst (P0400–P0499)
        DtcEntry("P0400", "Sistema EGR — falha de fluxo", "Fluxo insuficiente ou excessivo na válvula de recirculação de gases.", "Emissões", "low"),
        DtcEntry("P0401", "Sistema EGR — fluxo insuficiente", "Passagem de gases EGR obstruída ou válvula travada fechada.", "Emissões", "low"),
        DtcEntry("P0420", "Eficiência do catalisador abaixo do limite (Banco 1)", "Catalisador degradado, escapamento furado ou sonda lambda defeituosa.", "Escape", "medium"),
        DtcEntry("P0430", "Eficiência do catalisador abaixo do limite (Banco 2)", "Catalisador do banco 2 com baixa conversão.", "Escape", "medium"),
        DtcEntry("P0440", "Sistema EVAP — falha geral", "Vazamento ou falha no sistema de controle de vapores de combustível.", "Emissões", "low"),
        DtcEntry("P0441", "Sistema EVAP — fluxo de purga incorreto", "Válvula de purga do cânister travada ou obstruída.", "Emissões", "low"),
        DtcEntry("P0442", "Sistema EVAP — pequeno vazamento", "Pequeno vazamento detectado (ex.: tampa do tanque mal fechada).", "Emissões", "low"),
        DtcEntry("P0443", "Válvula de purga do cânister — circuito", "Falha elétrica no solenoide de purga do cânister.", "Emissões", "low"),
        DtcEntry("P0446", "Controle de ventilação EVAP — circuito", "Falha na válvula de ventilação do cânister.", "Emissões", "low"),
        DtcEntry("P0455", "Sistema EVAP — grande vazamento", "Vazamento acentuado no sistema de vapores (tampa aberta ou mangueira solta).", "Emissões", "low"),
        DtcEntry("P0480", "Relé da ventoinha 1 — circuito de controle", "Falha elétrica no acionamento do eletroventilador do radiador.", "Arrefecimento", "high"),
        DtcEntry("P0481", "Relé da ventoinha 2 — circuito de controle", "Falha elétrica na segunda velocidade do eletroventilador.", "Arrefecimento", "high"),
        // Speed, Idle & System Voltage (P0500–P0699)
        DtcEntry("P0500", "Sensor de velocidade do veículo (VSS) — circuito", "Sem sinal de velocidade na ECU ou falha no sensor de velocidade.", "Transmissão", "medium"),
        DtcEntry("P0505", "Controle de marcha lenta — falha", "Sistema de controle de marcha lenta não mantém a rotação alvo.", "Admissão", "low"),
        DtcEntry("P0506", "Marcha lenta abaixo do esperado", "Rotação de marcha lenta mais baixa que a especificada; limpe o corpo de borboleta.", "Admissão", "low"),
        DtcEntry("P0507", "Marcha lenta acima do esperado", "Rotação de marcha lenta alta; verifique entrada falsa de ar ou borboleta suja.", "Admissão", "low"),
        DtcEntry("P0560", "Tensão do sistema — falha", "Tensão da bateria/alternador instável.", "Elétrica", "medium"),
        DtcEntry("P0562", "Tensão do sistema baixa", "Bateria fraca ou alternador não carregando corretamente.", "Elétrica", "high"),
        DtcEntry("P0563", "Tensão do sistema alta", "Regulador de voltagem do alternador com falha (sobretensão).", "Elétrica", "high"),
        DtcEntry("P0606", "Falha interna da ECU (PCM)", "Erro interno do processador da central de injeção.", "ECU", "high"),
        DtcEntry("P0638", "Atuador de controle da borboleta — faixa/desempenho", "Corpo de borboleta eletrônico não acompanha o comando da ECU.", "Admissão", "high"),
        // Transmission (P0700–P0740)
        DtcEntry("P0700", "Sistema de controle da transmissão — falha", "A central do câmbio registrou um código de erro específico.", "Transmissão", "medium"),
        DtcEntry("P0715", "Sensor de velocidade de entrada da transmissão", "Falha no sinal do sensor de rotação da entrada do câmbio.", "Transmissão", "medium"),
        DtcEntry("P0720", "Sensor de velocidade de saída da transmissão", "Falha no sinal do sensor de rotação da saída do câmbio.", "Transmissão", "medium"),
        DtcEntry("P0740", "Embreagem do conversor de torque — circuito", "Falha elétrica no solenoide de bloqueio (lock-up) do conversor.", "Transmissão", "medium"),
        // Chassis / ABS (C)
        DtcEntry("C0035", "Sensor de velocidade da roda dianteira esquerda", "Sinal ausente ou irregular no sensor ABS dianteiro esquerdo.", "ABS", "medium"),
        DtcEntry("C0040", "Sensor de velocidade da roda dianteira direita", "Sinal ausente ou irregular no sensor ABS dianteiro direito.", "ABS", "medium"),
        DtcEntry("C0045", "Sensor de velocidade da roda traseira esquerda", "Sinal ausente ou irregular no sensor ABS traseiro esquerdo.", "ABS", "medium"),
        DtcEntry("C0050", "Sensor de velocidade da roda traseira direita", "Sinal ausente ou irregular no sensor ABS traseiro direito.", "ABS", "medium"),
        // Body (B)
        DtcEntry("B0001", "Airbag do motorista — circuito estágio 1", "Resistência fora da faixa ou circuito aberto no airbag do motorista.", "Segurança", "high"),
        // Network / CAN (U)
        DtcEntry("U0001", "Barramento CAN de alta velocidade — falha", "Erro de comunicação ou curto no barramento CAN principal.", "Rede CAN", "high"),
        DtcEntry("U0100", "Perda de comunicação com ECU do motor (ECM)", "Módulo perdeu comunicação CAN com a central de injeção.", "Rede CAN", "high"),
        DtcEntry("U0101", "Perda de comunicação com módulo da transmissão (TCM)", "Sem comunicação CAN com o módulo do câmbio.", "Rede CAN", "medium"),
        DtcEntry("U0121", "Perda de comunicação com módulo ABS", "Sem comunicação CAN com a central do ABS.", "Rede CAN", "medium"),
        DtcEntry("U0140", "Perda de comunicação com módulo da carroceria (BCM/UCH)", "Sem comunicação CAN com a UCH / BCM.", "Rede CAN", "medium"),
        DtcEntry("U0155", "Perda de comunicação com painel de instrumentos", "Sem comunicação CAN com o cluster/painel.", "Rede CAN", "medium"),
    ).associateBy { it.code }

    private val remoteCache = ConcurrentHashMap<String, DtcEntry>()

    fun normalize(code: String): String = code.trim().uppercase(Locale.US)

    fun lookupLocal(code: String): DtcEntry? {
        val key = normalize(code)
        return localMap[key] ?: remoteCache[key]
    }

    private fun extractJsonString(json: String, field: String): String? {
        val regex = Regex(""""$field"\s*:\s*"((?:\\.|[^"\\])*)"""")
        val raw = regex.find(json)?.groupValues?.get(1) ?: return null
        return raw
            .replace("\\\"", "\"")
            .replace("\\n", "\n")
            .replace("\\\\", "\\")
    }

    fun parseServerJson(json: String): DtcEntry? {
        val code = extractJsonString(json, "code")?.let(::normalize)?.takeIf { it.isNotEmpty() } ?: return null
        val title = extractJsonString(json, "title")?.takeIf { it.isNotEmpty() } ?: return null
        val description = extractJsonString(json, "description").orEmpty()
        val system = extractJsonString(json, "system")?.takeIf { it.isNotEmpty() } ?: "Motor"
        val severity = extractJsonString(json, "severity")?.takeIf { it.isNotEmpty() } ?: "medium"
        return DtcEntry(
            code = code,
            title = title,
            description = description,
            system = system,
            severity = severity,
            fromServer = true,
        )
    }

    suspend fun fetchFromServer(serverUrl: String, code: String): DtcEntry? =
        withContext(Dispatchers.IO) {
            val normalized = normalize(code)
            if (normalized.isEmpty() || serverUrl.isBlank()) return@withContext null
            remoteCache[normalized]?.let { return@withContext it }

            var conn: HttpURLConnection? = null
            runCatching {
                val base = serverUrl.trimEnd('/')
                val url = URL("$base/api/dtc/$normalized")
                conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 5_000
                    readTimeout = 5_000
                    setRequestProperty("Accept", "application/json")
                }
                if (conn!!.responseCode != HttpURLConnection.HTTP_OK) return@runCatching null
                val body = BufferedReader(InputStreamReader(conn!!.inputStream, Charsets.UTF_8)).use { it.readText() }
                parseServerJson(body)?.also { entry ->
                    remoteCache[normalized] = entry
                }
            }.getOrNull().also {
                conn?.disconnect()
            }
        }
}
