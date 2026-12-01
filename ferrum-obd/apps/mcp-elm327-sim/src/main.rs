use mcp_elm327_sim::engine::{
    spawn_tcp_simulator, FaultInjection, SharedSimEngine, SimConfig, SimEngine,
};
use serde_json::{json, Value};
use std::collections::HashMap;
use std::io::{BufRead, Write};

struct McpState {
    runtime: tokio::runtime::Runtime,
    sessions: HashMap<String, (String, SharedSimEngine)>,
    next_id: u64,
}

impl McpState {
    fn new() -> Self {
        let runtime = tokio::runtime::Builder::new_multi_thread()
            .worker_threads(2)
            .enable_all()
            .build()
            .expect("tokio runtime");
        Self {
            runtime,
            sessions: HashMap::new(),
            next_id: 1,
        }
    }
}

fn tool_definitions() -> Value {
    json!([
        {
            "name": "sim_start_session",
            "description": "Inicia um simulador ELM327/STN + barramento CAN multi-ECU em porta TCP local.",
            "inputSchema": {
                "type": "object",
                "required": ["adapter_profile", "ecus"],
                "properties": {
                    "adapter_profile": {
                        "type": "string",
                        "enum": ["elm327_v14b", "elm327_v23", "stn1110", "clone_v15_broken_fc"]
                    },
                    "uart_baud_limit_bps": { "type": "integer", "default": 38400 },
                    "base_can_latency_ms": { "type": "integer", "default": 4 },
                    "ecus": {
                        "type": "array",
                        "items": {
                            "type": "object",
                            "required": ["name", "tx_id_hex", "rx_id_hex", "protocol"],
                            "properties": {
                                "name": { "type": "string" },
                                "tx_id_hex": { "type": "string" },
                                "rx_id_hex": { "type": "string" },
                                "protocol": { "type": "string", "enum": ["ISO15765_11BIT_500K", "KWP2000_CAN", "UDS_11BIT_500K"] },
                                "session_timeout_ms": { "type": "integer", "default": 5000 }
                            }
                        }
                    }
                }
            }
        },
        {
            "name": "sim_inject_fault",
            "description": "Injeta falhas determinísticas na próxima N-ésima transação do simulador.",
            "inputSchema": {
                "type": "object",
                "required": ["session_id", "fault_type"],
                "properties": {
                    "session_id": { "type": "string" },
                    "fault_type": {
                        "type": "string",
                        "enum": [
                            "NO_DATA",
                            "STOPPED",
                            "BUFFER_FULL",
                            "CAN_ERROR",
                            "DROP_CONSECUTIVE_FRAME_SN2",
                            "UDS_NRC_78_RESPONSE_PENDING",
                            "BROWNOUT_RESET_ECHO_ON"
                        ]
                    },
                    "trigger_on_command_prefix": { "type": "string" },
                    "occurrences": { "type": "integer", "default": 1 }
                }
            }
        },
        {
            "name": "sim_exchange_raw",
            "description": "Envia string crua AT/Hex ao simulador e retorna os bytes exatos até o prompt '>' e a latência simulada.",
            "inputSchema": {
                "type": "object",
                "required": ["session_id", "command"],
                "properties": {
                    "session_id": { "type": "string" },
                    "command": { "type": "string" }
                }
            }
        }
    ])
}

fn handle_request(state: &mut McpState, req: &Value) -> Option<Value> {
    let id = req.get("id").cloned();
    let method = req.get("method").and_then(|v| v.as_str()).unwrap_or("");

    // Notifications without `id` do not receive JSON-RPC responses
    if id.is_none() && method.starts_with("notifications/") {
        return None;
    }

    let result = match method {
        "initialize" => Ok(json!({
            "protocolVersion": "2024-11-05",
            "capabilities": {
                "tools": {},
                "resources": {},
                "prompts": {}
            },
            "serverInfo": {
                "name": "mcp-elm327-sim",
                "version": "0.1.0"
            }
        })),
        "tools/list" => Ok(json!({ "tools": tool_definitions() })),
        "resources/list" => Ok(json!({
            "resources": [
                {
                    "uri": "elm://scenarios/catalog",
                    "name": "ELM327 / ECU Scenarios Catalog",
                    "mimeType": "application/json"
                }
            ]
        })),
        "resources/read" => {
            let uri = req
                .pointer("/params/uri")
                .and_then(|v| v.as_str())
                .unwrap_or("");
            if uri == "elm://scenarios/catalog" {
                Ok(json!({
                    "contents": [{
                        "uri": uri,
                        "mimeType": "application/json",
                        "text": serde_json::to_string_pretty(&json!({
                            "scenarios": ["bosch_med17_uds", "marelli_kwp_can", "cheap_clone_v15_noisy", "cranking_voltage_drop"]
                        })).unwrap()
                    }]
                }))
            } else if let Some(sid) = uri.strip_prefix("elm://sessions/").and_then(|s| s.strip_suffix("/trace")) {
                if let Some((_, eng)) = state.sessions.get(sid) {
                    let trace = eng.lock().unwrap().trace_log.clone();
                    Ok(json!({
                        "contents": [{
                            "uri": uri,
                            "mimeType": "text/plain",
                            "text": trace.join("\n")
                        }]
                    }))
                } else {
                    Err((-32602, format!("unknown session {sid}")))
                }
            } else {
                Err((-32602, format!("unknown resource {uri}")))
            }
        }
        "prompts/list" => Ok(json!({
            "prompts": [{
                "name": "diagnose_fsm_deadlock",
                "description": "Analisa o trace ELM327 quando o driver Rust trava aguardando '>' ou entra em loop de reconexão."
            }]
        })),
        "tools/call" => {
            let tool_name = req
                .pointer("/params/name")
                .and_then(|v| v.as_str())
                .unwrap_or("");
            let args = req
                .pointer("/params/arguments")
                .cloned()
                .unwrap_or_else(|| json!({}));

            match tool_name {
                "sim_start_session" => {
                    match serde_json::from_value::<SimConfig>(args) {
                        Ok(cfg) => match state.runtime.block_on(spawn_tcp_simulator(cfg)) {
                            Ok((addr, eng)) => {
                                let sid = format!("sim-{}", state.next_id);
                                state.next_id += 1;
                                let addr_str = addr.to_string();
                                state.sessions.insert(sid.clone(), (addr_str.clone(), eng));
                                Ok(json!({
                                    "content": [{
                                        "type": "text",
                                        "text": serde_json::to_string(&json!({
                                            "session_id": sid,
                                            "tcp_addr": addr_str
                                        })).unwrap()
                                    }]
                                }))
                            }
                            Err(e) => Err((-32603, format!("failed to bind tcp simulator: {e}"))),
                        },
                        Err(e) => Err((-32602, format!("invalid sim_start_session args: {e}"))),
                    }
                }
                "sim_inject_fault" => {
                    let sid = args.get("session_id").and_then(|v| v.as_str()).unwrap_or("");
                    if let Some((_, eng)) = state.sessions.get(sid) {
                        let occ = args.get("occurrences").and_then(|v| v.as_u64()).unwrap_or(1) as u32;
                        let ft_val = args.get("fault_type").cloned().unwrap_or(Value::Null);
                        let prefix = args
                            .get("trigger_on_command_prefix")
                            .and_then(|v| v.as_str())
                            .map(str::to_string);
                        match serde_json::from_value(ft_val) {
                            Ok(fault_type) => {
                                eng.lock().unwrap().inject_fault(FaultInjection {
                                    fault_type,
                                    trigger_on_command_prefix: prefix,
                                    occurrences: occ,
                                });
                                Ok(json!({
                                    "content": [{ "type": "text", "text": "{\"injected\":true}" }]
                                }))
                            }
                            Err(e) => Err((-32602, format!("invalid fault_type: {e}"))),
                        }
                    } else {
                        Err((-32602, format!("unknown session_id: {sid}")))
                    }
                }
                "sim_exchange_raw" => {
                    let sid = args.get("session_id").and_then(|v| v.as_str()).unwrap_or("");
                    let cmd = args.get("command").and_then(|v| v.as_str()).unwrap_or("");
                    if let Some((_, eng)) = state.sessions.get(sid) {
                        let (first, delayed, lat) = {
                            let mut g = eng.lock().unwrap();
                            let (f, d) = g.process_command(cmd);
                            (f, d, g.config.base_can_latency_ms)
                        };
                        Ok(json!({
                            "content": [{
                                "type": "text",
                                "text": serde_json::to_string(&json!({
                                    "response": first,
                                    "delayed_response": delayed,
                                    "simulated_latency_ms": lat
                                })).unwrap()
                            }]
                        }))
                    } else {
                        // Allow stateless default probe if session_id == "default"
                        if sid == "default" {
                            let mut tmp = SimEngine::new(SimConfig::default());
                            let (first, delayed) = tmp.process_command(cmd);
                            Ok(json!({
                                "content": [{
                                    "type": "text",
                                    "text": serde_json::to_string(&json!({
                                        "response": first,
                                        "delayed_response": delayed
                                    })).unwrap()
                                }]
                            }))
                        } else {
                            Err((-32602, format!("unknown session_id: {sid}")))
                        }
                    }
                }
                other => Err((-32601, format!("unknown tool: {other}"))),
            }
        }
        other => Err((-32601, format!("method not found: {other}"))),
    };

    let resp = match result {
        Ok(val) => json!({ "jsonrpc": "2.0", "id": id, "result": val }),
        Err((code, msg)) => json!({
            "jsonrpc": "2.0",
            "id": id,
            "error": { "code": code, "message": msg }
        }),
    };
    Some(resp)
}

fn main() {
    let mut state = McpState::new();
    let stdin = std::io::stdin();
    let stdout = std::io::stdout();
    let mut out = std::io::BufWriter::new(stdout.lock());

    for line in stdin.lock().lines() {
        let Ok(line) = line else { break };
        let trimmed = line.trim();
        if trimmed.is_empty() {
            continue;
        }
        let Ok(req) = serde_json::from_str::<Value>(trimmed) else {
            continue;
        };
        if let Some(resp) = handle_request(&mut state, &req) {
            let _ = serde_json::to_writer(&mut out, &resp);
            let _ = out.write_all(b"\n");
            let _ = out.flush();
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn mcp_jsonrpc_lifecycle_and_exchange() {
        let mut st = McpState::new();
        let init_req = json!({ "jsonrpc": "2.0", "id": 1, "method": "initialize", "params": {} });
        let init_resp = handle_request(&mut st, &init_req).unwrap();
        assert_eq!(init_resp["result"]["serverInfo"]["name"], "mcp-elm327-sim");

        let start_req = json!({
            "jsonrpc": "2.0",
            "id": 2,
            "method": "tools/call",
            "params": {
                "name": "sim_start_session",
                "arguments": {
                    "adapter_profile": "elm327_v14b",
                    "ecus": [{
                        "name": "ECM",
                        "tx_id_hex": "7E0",
                        "rx_id_hex": "7E8",
                        "protocol": "UDS_11BIT_500K"
                    }]
                }
            }
        });
        let start_resp = handle_request(&mut st, &start_req).unwrap();
        let txt = start_resp["result"]["content"][0]["text"].as_str().unwrap();
        let parsed: Value = serde_json::from_str(txt).unwrap();
        let sid = parsed["session_id"].as_str().unwrap();

        let ex_req = json!({
            "jsonrpc": "2.0",
            "id": 3,
            "method": "tools/call",
            "params": {
                "name": "sim_exchange_raw",
                "arguments": { "session_id": sid, "command": "010C1" }
            }
        });
        let ex_resp = handle_request(&mut st, &ex_req).unwrap();
        let ex_txt = ex_resp["result"]["content"][0]["text"].as_str().unwrap();
        assert!(ex_txt.contains("41 0C"));
    }
}
