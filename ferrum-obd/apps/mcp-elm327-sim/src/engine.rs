use serde::{Deserialize, Serialize};
use std::collections::VecDeque;
use std::net::{Ipv4Addr, SocketAddr};
use std::sync::{Arc, Mutex};
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::TcpListener;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum AdapterProfile {
    #[serde(rename = "elm327_v14b")]
    Elm327V14b,
    #[serde(rename = "elm327_v23")]
    Elm327V23,
    #[serde(rename = "stn1110")]
    Stn1110,
    #[serde(rename = "clone_v15_broken_fc")]
    CloneV15BrokenFc,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum FaultType {
    NoData,
    Stopped,
    BufferFull,
    CanError,
    DropConsecutiveFrameSn2,
    UdsNrc78ResponsePending,
    BrownoutResetEchoOn,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct FaultInjection {
    pub fault_type: FaultType,
    pub trigger_on_command_prefix: Option<String>,
    pub occurrences: u32,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct EcuConfig {
    pub name: String,
    pub tx_id_hex: String,
    pub rx_id_hex: String,
    pub protocol: String,
    #[serde(default = "default_timeout_ms")]
    pub session_timeout_ms: u64,
}

fn default_timeout_ms() -> u64 {
    5000
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SimConfig {
    pub adapter_profile: AdapterProfile,
    #[serde(default = "default_baud")]
    pub uart_baud_limit_bps: u32,
    #[serde(default = "default_latency")]
    pub base_can_latency_ms: u64,
    pub ecus: Vec<EcuConfig>,
}

fn default_baud() -> u32 {
    38400
}
fn default_latency() -> u64 {
    2
}

impl Default for SimConfig {
    fn default() -> Self {
        Self {
            adapter_profile: AdapterProfile::Elm327V14b,
            uart_baud_limit_bps: 115200,
            base_can_latency_ms: 1,
            ecus: vec![
                EcuConfig {
                    name: "ECM".into(),
                    tx_id_hex: "7E0".into(),
                    rx_id_hex: "7E8".into(),
                    protocol: "UDS_11BIT_500K".into(),
                    session_timeout_ms: 5000,
                },
                EcuConfig {
                    name: "TCM".into(),
                    tx_id_hex: "7E1".into(),
                    rx_id_hex: "7E9".into(),
                    protocol: "ISO15765_11BIT_500K".into(),
                    session_timeout_ms: 5000,
                },
            ],
        }
    }
}

#[derive(Debug)]
pub struct SimEngine {
    pub config: SimConfig,
    pub echo_on: bool,
    pub spaces_on: bool,
    pub headers_on: bool,
    pub linefeeds_on: bool,
    pub tx_header: String,
    pub rx_filter: Option<String>,
    pub selected_protocol: u8,
    pub kline_init_addr: u8,
    pub wakeup_msg: String,
    pub extended_session: bool,
    pub last_cmd: String,
    pub faults: VecDeque<FaultInjection>,
    pub trace_log: Vec<String>,
    pub sim_rpm: u16,
    pub sim_speed: u8,
    pub sim_map: u8,
    pub sim_iat_c: i16,
    pub sim_ect_c: i16,
    pub sim_ltft_pct: f32,
}

impl SimEngine {
    pub fn new(config: SimConfig) -> Self {
        Self {
            config,
            echo_on: true,
            spaces_on: true,
            headers_on: false,
            linefeeds_on: true,
            tx_header: "7DF".into(),
            rx_filter: None,
            selected_protocol: 6,
            kline_init_addr: 0x7A,
            wakeup_msg: String::new(),
            extended_session: false,
            last_cmd: String::new(),
            faults: VecDeque::new(),
            trace_log: Vec::new(),
            sim_rpm: 2150,
            sim_speed: 72,
            sim_map: 54,
            sim_iat_c: 32,
            sim_ect_c: 88,
            sim_ltft_pct: 12.5,
        }
    }

    pub fn inject_fault(&mut self, inj: FaultInjection) {
        self.faults.push_back(inj);
    }

    fn take_matching_fault(&mut self, cmd_upper: &str) -> Option<FaultType> {
        let mut match_idx = None;
        for (i, f) in self.faults.iter().enumerate() {
            if f.occurrences == 0 {
                continue;
            }
            let matches = match &f.trigger_on_command_prefix {
                Some(pfx) => cmd_upper.starts_with(&pfx.to_ascii_uppercase()),
                None => true,
            };
            if matches {
                match_idx = Some(i);
                break;
            }
        }
        if let Some(i) = match_idx {
            let ft = self.faults[i].fault_type;
            self.faults[i].occurrences -= 1;
            if self.faults[i].occurrences == 0 {
                self.faults.remove(i);
            }
            Some(ft)
        } else {
            None
        }
    }

    fn is_kline_kwp(&self) -> bool {
        self.selected_protocol == 4 || self.selected_protocol == 5 || self.tx_header == "817AF1"
    }

    fn format_sdu_line(&self, can_rx_hdr: &str, sdu: &[u8]) -> String {
        if self.is_kline_kwp() {
            if !self.headers_on {
                return self.format_frame_line("", sdu);
            }
            let fmt = 0x80u8 | (sdu.len().min(63) as u8);
            let mut full = Vec::with_capacity(4 + sdu.len());
            full.push(fmt);
            full.push(0xF1);
            full.push(self.kline_init_addr);
            full.extend_from_slice(sdu);
            let cs = full.iter().fold(0u8, |a, &b| a.wrapping_add(b));
            full.push(cs);
            let sep = if self.spaces_on { " " } else { "" };
            return full
                .iter()
                .map(|b| format!("{b:02X}"))
                .collect::<Vec<_>>()
                .join(sep);
        }

        // CAN ISO-TP Single Frame
        let mut frame = Vec::with_capacity(1 + sdu.len());
        frame.push(sdu.len() as u8);
        frame.extend_from_slice(sdu);
        self.format_frame_line(can_rx_hdr, &frame)
    }

    fn format_frame_line(&self, hdr: &str, bytes: &[u8]) -> String {
        let sep = if self.spaces_on { " " } else { "" };
        let mut out = String::new();
        if self.headers_on {
            out.push_str(hdr);
            if self.spaces_on {
                out.push(' ');
            }
        }
        for (idx, b) in bytes.iter().enumerate() {
            if idx > 0 && !sep.is_empty() {
                out.push_str(sep);
            }
            out.push_str(&format!("{b:02X}"));
        }
        out
    }

    fn wrap_response(&mut self, cmd_raw: &str, lines: &[String]) -> String {
        let mut out = String::new();
        if self.echo_on && !cmd_raw.is_empty() {
            out.push_str(cmd_raw);
            out.push('\r');
            if self.linefeeds_on {
                out.push('\n');
            }
        }
        for line in lines {
            out.push_str(line);
            out.push('\r');
            if self.linefeeds_on {
                out.push('\n');
            }
        }
        if self.linefeeds_on {
            out.push('\r');
        }
        out.push('>');
        self.trace_log.push(format!("TX:{cmd_raw} -> RX:{}", lines.join(" | ")));
        if self.trace_log.len() > 256 {
            self.trace_log.remove(0);
        }
        out
    }

    /// Processes one `\r`-terminated ELM327/OBD command and returns `(response_bytes, optional_delayed_bytes)`.
    pub fn process_command(&mut self, raw_input: &str) -> (String, Option<String>) {
        let trimmed = raw_input.trim();
        let effective = if trimmed.is_empty() {
            self.last_cmd.clone()
        } else {
            self.last_cmd = trimmed.to_string();
            trimmed.to_string()
        };

        let upper = effective.to_ascii_uppercase().replace(' ', "");

        // AT / ST commands
        if upper.starts_with("AT") || upper.starts_with("ST") {
            let reply = self.handle_at_or_st(&upper);
            return (self.wrap_response(trimmed, &[reply]), None);
        }

        // Check fault injection queue on OBD/UDS commands
        if let Some(fault) = self.take_matching_fault(&upper) {
            match fault {
                FaultType::NoData => return (self.wrap_response(trimmed, &["NO DATA".into()]), None),
                FaultType::Stopped => return (self.wrap_response(trimmed, &["STOPPED".into()]), None),
                FaultType::BufferFull => {
                    return (self.wrap_response(trimmed, &["BUFFER FULL".into()]), None);
                }
                FaultType::CanError => {
                    return (self.wrap_response(trimmed, &["CAN ERROR".into()]), None);
                }
                FaultType::BrownoutResetEchoOn => {
                    // Emulate starter cranking brownout resetting ELM registers back to ATE1
                    self.echo_on = true;
                    self.headers_on = false;
                    self.spaces_on = true;
                    self.extended_session = false;
                    return (self.wrap_response(trimmed, &["STOPPED".into()]), None);
                }
                FaultType::UdsNrc78ResponsePending => {
                    let pending = self.format_frame_line("7E8", &[0x03, 0x7F, 0x22, 0x78]);
                    let first = self.wrap_response(trimmed, &[pending]);
                    let normal_lines = self.handle_obd_pdu(&upper, false);
                    let delayed = self.wrap_response("", &normal_lines);
                    return (first, Some(delayed));
                }
                FaultType::DropConsecutiveFrameSn2 => {
                    let lines = self.handle_obd_pdu(&upper, true);
                    return (self.wrap_response(trimmed, &lines), None);
                }
            }
        }

        let lines = self.handle_obd_pdu(&upper, false);
        (self.wrap_response(trimmed, &lines), None)
    }

    fn handle_at_or_st(&mut self, upper: &str) -> String {
        if upper == "ATZ" || upper == "ATI" {
            if upper == "ATZ" {
                self.echo_on = true;
                self.spaces_on = true;
                self.headers_on = false;
                self.linefeeds_on = true;
                self.tx_header = "7DF".into();
                self.rx_filter = None;
                self.extended_session = false;
            }
            return match self.config.adapter_profile {
                AdapterProfile::Elm327V14b => "ELM327 v1.4b".into(),
                AdapterProfile::Elm327V23 => "ELM327 v2.3".into(),
                AdapterProfile::Stn1110 => "ELM327 v1.4b".into(),
                AdapterProfile::CloneV15BrokenFc => "ELM327 v2.1".into(),
            };
        }
        if upper == "STI" {
            return match self.config.adapter_profile {
                AdapterProfile::Stn1110 => "STN1110 v4.2.1".into(),
                _ => "?".into(),
            };
        }
        if upper == "ATE0" {
            self.echo_on = false;
            return "OK".into();
        }
        if upper == "ATE1" {
            self.echo_on = true;
            return "OK".into();
        }
        if upper == "ATL0" {
            self.linefeeds_on = false;
            return "OK".into();
        }
        if upper == "ATL1" {
            self.linefeeds_on = true;
            return "OK".into();
        }
        if upper == "ATS0" {
            self.spaces_on = false;
            return "OK".into();
        }
        if upper == "ATS1" {
            self.spaces_on = true;
            return "OK".into();
        }
        if upper == "ATH0" {
            self.headers_on = false;
            return "OK".into();
        }
        if upper == "ATH1" {
            self.headers_on = true;
            return "OK".into();
        }
        if upper.starts_with("ATSH") {
            self.tx_header = upper[4..].to_string();
            return "OK".into();
        }
        if upper.starts_with("ATCRA") {
            if self.config.adapter_profile == AdapterProfile::CloneV15BrokenFc {
                return "?".into();
            }
            self.rx_filter = Some(upper[5..].to_string());
            return "OK".into();
        }
        if upper == "ATCR" {
            self.rx_filter = None;
            return "OK".into();
        }
        if upper.starts_with("ATFCSH") {
            if self.config.adapter_profile == AdapterProfile::CloneV15BrokenFc {
                return "?".into();
            }
            return "OK".into();
        }
        if upper.starts_with("ATIIA") {
            if let Ok(addr) = u8::from_str_radix(&upper[5..], 16) {
                self.kline_init_addr = addr;
            }
            return "OK".into();
        }
        if upper.starts_with("ATWM") {
            self.wakeup_msg = upper[4..].to_string();
            return "OK".into();
        }
        if let Some(code_str) = upper.strip_prefix("ATSP") {
            if let Ok(code) = code_str.parse::<u8>() {
                self.selected_protocol = code;
                self.extended_session = false;
            }
            return "OK".into();
        }
        if upper.starts_with("ATAT") || upper.starts_with("ATFCSD") {
            return "OK".into();
        }
        "?".into()
    }

    fn handle_obd_pdu(&mut self, upper: &str, drop_sn2: bool) -> Vec<String> {
        // Strip optional trailing expected-line hint nibble when odd length (e.g. `010C1`)
        let hex_pdu = if !self.is_kline_kwp() && upper.len() % 2 == 1 {
            &upper[..upper.len() - 1]
        } else {
            upper
        };

        let rx_hdr = if self.selected_protocol == 7 || self.selected_protocol == 9 {
            "18DAF110"
        } else if self.tx_header == "7E1" {
            "7E9"
        } else {
            "7E8"
        };

        match hex_pdu {
            // SAE Supported PIDs 0100 / 0120 / 0140
            "0100" => vec![self.format_sdu_line(rx_hdr, &[0x41, 0x00, 0xBE, 0x3E, 0xA8, 0x11])],
            "0120" => vec![self.format_sdu_line(rx_hdr, &[0x41, 0x20, 0x80, 0x02, 0x00, 0x01])],
            "0140" => vec![self.format_sdu_line(rx_hdr, &[0x41, 0x40, 0x44, 0x00, 0x00, 0x00])],
            // Engine Load (0104) -> ~45% (115)
            "0104" => vec![self.format_sdu_line(rx_hdr, &[0x41, 0x04, 115])],
            // Coolant Temp (0105) -> 88C + 40 = 128
            "0105" => vec![self.format_sdu_line(rx_hdr, &[0x41, 0x05, (self.sim_ect_c + 40) as u8])],
            // STFT1 (0106) -> +1.56% (130)
            "0106" => vec![self.format_sdu_line(rx_hdr, &[0x41, 0x06, 130])],
            // LTFT1 (0107) -> +12.5% (144)
            "0107" => vec![self.format_sdu_line(rx_hdr, &[0x41, 0x07, 144])],
            // Intake MAP (010B) -> 54 kPa
            "010B" => vec![self.format_sdu_line(rx_hdr, &[0x41, 0x0B, self.sim_map])],
            // Engine RPM (010C) -> rpm * 4
            "010C" => {
                let raw = self.sim_rpm * 4;
                vec![self.format_sdu_line(
                    rx_hdr,
                    &[0x41, 0x0C, (raw >> 8) as u8, (raw & 0xFF) as u8],
                )]
            }
            // Vehicle Speed (010D)
            "010D" => vec![self.format_sdu_line(rx_hdr, &[0x41, 0x0D, self.sim_speed])],
            // Intake Air Temp (010F)
            "010F" => vec![self.format_sdu_line(rx_hdr, &[0x41, 0x0F, (self.sim_iat_c + 40) as u8])],
            // Throttle Pos (0111) -> 22% (56)
            "0111" => vec![self.format_sdu_line(rx_hdr, &[0x41, 0x11, 56])],
            // Control Module Voltage (0142) -> 13.850V
            "0142" => vec![self.format_sdu_line(rx_hdr, &[0x41, 0x42, 0x36, 0x1A])],
            // KWP2000 StartCommunication (`81`) -> `C1 EA 8F`
            "81" => vec![self.format_sdu_line(rx_hdr, &[0xC1, 0xEA, 0x8F])],
            // Renault EMS3132/EMS3134 KWP2000 Diagnostic Session (`10 C0`) -> `50 C0`
            "10C0" => {
                self.extended_session = true;
                vec![self.format_sdu_line(rx_hdr, &[0x50, 0xC0])]
            }
            // Renault K7M/D4D Mode 21 A0 OEM block (RPM=850, MAP=36kPa, ECT=89C, Inj=3.40ms, Adv=14.0 deg)
            "21A0" => vec![self.format_sdu_line(
                rx_hdr,
                &[0x61, 0xA0, 0x0D, 0x48, 0x24, 0x81, 0x01, 0x54, 0x9C],
            )],
            // Mode 03 DTCs -> P0171 & P0300
            "03" => vec![self.format_sdu_line(rx_hdr, &[0x43, 0x02, 0x01, 0x71, 0x03, 0x00])],
            // Mode 09 02 VIN (ISO-TP Multi-Frame: 93YBSR7RHCJ923018)
            "0902" => {
                let mut frames = vec![
                    self.format_frame_line(rx_hdr, &[0x10, 0x14, 0x49, 0x02, 0x01, b'9', b'3', b'Y']),
                    self.format_frame_line(rx_hdr, &[0x21, b'B', b'S', b'R', b'7', b'R', b'H', b'C']),
                ];
                if !drop_sn2 {
                    frames.push(self.format_frame_line(
                        rx_hdr,
                        &[0x22, b'J', b'9', b'2', b'3', b'0', b'1', b'8'],
                    ));
                }
                frames
            }
            // UDS Extended Diagnostic Session (10 03)
            "1003" => {
                self.extended_session = true;
                vec![self.format_sdu_line(rx_hdr, &[0x50, 0x03, 0x00, 0x32, 0x01, 0xF4])]
            }
            // TesterPresent (3E 80 / 3E 00)
            "3E80" | "3E00" => {
                if hex_pdu == "3E80" {
                    Vec::new()
                } else {
                    vec![self.format_sdu_line(rx_hdr, &[0x7E, 0x00])]
                }
            }
            // UDS ReadDataByIdentifier RPM (22 F40C)
            "22F40C" => {
                let raw = self.sim_rpm * 4;
                vec![self.format_sdu_line(
                    rx_hdr,
                    &[0x62, 0xF4, 0x0C, (raw >> 8) as u8, (raw & 0xFF) as u8],
                )]
            }
            // UDS OEM DID (22 101C) requiring Extended Session (10 03): Boost + IAT co-frame
            "22101C" => {
                if !self.extended_session {
                    vec![self.format_sdu_line(rx_hdr, &[0x7F, 0x22, 0x22])]
                } else {
                    vec![self.format_sdu_line(
                        rx_hdr,
                        &[0x62, 0x10, 0x1C, 0x04, 0xB0, 0x4B],
                    )]
                }
            }
            // Simulated SGW / SFD protected write routine (31 01 02 01) -> NRC 0x33
            "31010201" => vec![self.format_sdu_line(rx_hdr, &[0x7F, 0x31, 0x33])],
            _ => vec!["NO DATA".into()],
        }
    }
}

pub type SharedSimEngine = Arc<Mutex<SimEngine>>;

/// Spawns an asynchronous TCP ELM327 simulator bound to `127.0.0.1:0`.
pub async fn spawn_tcp_simulator(
    config: SimConfig,
) -> std::io::Result<(SocketAddr, SharedSimEngine)> {
    spawn_tcp_simulator_on(SocketAddr::from((Ipv4Addr::LOCALHOST, 0)), config).await
}

/// Spawns an ELM327 test simulator on a caller-selected TCP address.
pub async fn spawn_tcp_simulator_on(
    address: SocketAddr,
    config: SimConfig,
) -> std::io::Result<(SocketAddr, SharedSimEngine)> {
    if !address.ip().is_loopback() {
        return Err(std::io::Error::new(
            std::io::ErrorKind::InvalidInput,
            "ELM327 simulator may only bind to a loopback address",
        ));
    }
    let listener = TcpListener::bind(address).await?;
    let addr = listener.local_addr()?;
    let engine = Arc::new(Mutex::new(SimEngine::new(config)));
    let engine_accept = Arc::clone(&engine);

    tokio::spawn(async move {
        while let Ok((mut socket, _peer)) = listener.accept().await {
            let _ = socket.set_nodelay(true);
            let eng = Arc::clone(&engine_accept);
            tokio::spawn(async move {
                let mut rx = [0u8; 512];
                let mut acc = Vec::with_capacity(128);
                loop {
                    match socket.read(&mut rx).await {
                        Ok(0) | Err(_) => break,
                        Ok(n) => {
                            for &b in &rx[..n] {
                                if b == b'\r' || b == b'\n' {
                                    let cmd = String::from_utf8_lossy(&acc).into_owned();
                                    acc.clear();
                                    if cmd.is_empty() && b == b'\n' {
                                        continue;
                                    }
                                    let (first, delayed, lat_ms) = {
                                        let mut guard = eng.lock().unwrap();
                                        let (f, d) = guard.process_command(&cmd);
                                        (f, d, guard.config.base_can_latency_ms)
                                    };
                                    if lat_ms > 0 {
                                        tokio::time::sleep(tokio::time::Duration::from_millis(lat_ms)).await;
                                    }
                                    if socket.write_all(first.as_bytes()).await.is_err() {
                                        return;
                                    }
                                    if let Some(del) = delayed {
                                        tokio::time::sleep(tokio::time::Duration::from_millis(25)).await;
                                        if socket.write_all(del.as_bytes()).await.is_err() {
                                            return;
                                        }
                                    }
                                } else {
                                    acc.push(b);
                                }
                            }
                        }
                    }
                }
            });
        }
    });

    Ok((addr, engine))
}

#[cfg(test)]
mod tests {
    use super::{spawn_tcp_simulator_on, SimConfig};
    use std::net::{Ipv4Addr, SocketAddr};

    #[tokio::test]
    async fn refuses_non_loopback_bind_addresses() {
        let address = SocketAddr::from((Ipv4Addr::UNSPECIFIED, 0));
        let error = spawn_tcp_simulator_on(address, SimConfig::default())
            .await
            .err()
            .expect("non-loopback binds must be rejected");

        assert_eq!(error.kind(), std::io::ErrorKind::InvalidInput);
    }
}
