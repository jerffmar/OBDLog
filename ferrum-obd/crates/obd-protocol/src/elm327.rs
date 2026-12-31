use crate::adapter_guard::{assess_adapter, check_action_pid_safety, AdapterRiskLevel, BadAdapterReport};
use crate::hex::{encode_hex_byte, format_obd_cmd, parse_elm_hex_line};
use crate::isotp::{strip_service_echo, IsoTpReassembler};
use crate::kline::{parse_kline_frame, BusFraming, KlineMultiLineAssembler};
use crate::{ElmErrorKind, ProtocolError};
use obd_transport::{AdapterEndpointInfo, RawByteTransport};

/// Supported ELM327 `ATSP0..9` protocols covering 1996–2026+ global fleets.
#[repr(u8)]
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ElmProtocol {
    Auto = 0,
    J1850Pwm = 1,
    J1850Vpw = 2,
    Iso9141_2 = 3,
    Kwp5Baud = 4,
    KwpFast = 5,
    Can11Bit500k = 6,
    Can29Bit500k = 7,
    Can11Bit250k = 8,
    Can29Bit250k = 9,
}

impl ElmProtocol {
    pub const fn from_code(code: u8) -> Option<Self> {
        match code {
            0 => Some(Self::Auto),
            1 => Some(Self::J1850Pwm),
            2 => Some(Self::J1850Vpw),
            3 => Some(Self::Iso9141_2),
            4 => Some(Self::Kwp5Baud),
            5 => Some(Self::KwpFast),
            6 => Some(Self::Can11Bit500k),
            7 => Some(Self::Can29Bit500k),
            8 => Some(Self::Can11Bit250k),
            9 => Some(Self::Can29Bit250k),
            _ => None,
        }
    }

    pub const fn bus_framing(self) -> BusFraming {
        match self {
            Self::Auto | Self::Can11Bit500k | Self::Can11Bit250k => BusFraming::CanIsoTp11Bit,
            Self::Can29Bit500k | Self::Can29Bit250k => BusFraming::CanIsoTp29Bit,
            Self::Kwp5Baud | Self::KwpFast => BusFraming::KlineKwp2000,
            Self::Iso9141_2 | Self::J1850Pwm | Self::J1850Vpw => BusFraming::LegacyIso9141OrJ1850,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct AdapterCapabilities {
    pub is_stn: bool,
    pub supports_cra: bool,
    pub supports_fcsh: bool,
    pub supports_adaptive_timing: bool,
    pub supports_line_count_hint: bool,
    pub extended_headers: bool,
    pub risk_report: BadAdapterReport,
}

/// Shadow cache of ELM327 registers to eliminate redundant `ATSH`/`ATCRA` round-trips.
#[derive(Debug, Clone, Copy)]
pub struct ShadowAtState {
    pub tx_header: Option<u32>,
    pub rx_filter: Option<u32>,
    pub protocol_code: Option<u8>,
    pub extended_session_active: bool,
    pub last_tx: [u8; 32],
    pub last_tx_len: u8,
    pub last_activity_ms: u64,
}

impl Default for ShadowAtState {
    fn default() -> Self {
        Self::new()
    }
}

impl ShadowAtState {
    pub const fn new() -> Self {
        Self {
            tx_header: None,
            rx_filter: None,
            protocol_code: None,
            extended_session_active: false,
            last_tx: [0u8; 32],
            last_tx_len: 0,
            last_activity_ms: 0,
        }
    }

    pub fn invalidate(&mut self) {
        self.tx_header = None;
        self.rx_filter = None;
        self.last_tx_len = 0;
    }
}

fn contains_ci(hay: &[u8], needle: &[u8]) -> bool {
    if needle.is_empty() || hay.len() < needle.len() {
        return false;
    }
    hay.windows(needle.len())
        .any(|w| w.eq_ignore_ascii_case(needle))
}

fn trim_ascii(bytes: &[u8]) -> &[u8] {
    let start = bytes
        .iter()
        .position(|b| !matches!(b, b' ' | b'\t' | b'\r' | b'\n'))
        .unwrap_or(bytes.len());
    let end = bytes
        .iter()
        .rposition(|b| !matches!(b, b' ' | b'\t' | b'\r' | b'\n'))
        .map(|i| i + 1)
        .unwrap_or(start);
    &bytes[start..end]
}

fn classify_status_line(line: &[u8]) -> Option<ElmErrorKind> {
    let t = trim_ascii(line);
    if t.is_empty() {
        return None;
    }
    if contains_ci(t, b"NO DATA") {
        Some(ElmErrorKind::NoData)
    } else if contains_ci(t, b"STOPPED") {
        Some(ElmErrorKind::Stopped)
    } else if contains_ci(t, b"BUFFER FULL") {
        Some(ElmErrorKind::BufferFull)
    } else if contains_ci(t, b"CAN ERROR") {
        Some(ElmErrorKind::CanError)
    } else if contains_ci(t, b"UNABLE TO CONNECT") {
        Some(ElmErrorKind::UnableToConnect)
    } else if t == b"?" {
        Some(ElmErrorKind::UnknownCommand)
    } else {
        None
    }
}

fn format_can_id(id: u32, extended: bool, out: &mut [u8; 8]) -> usize {
    if extended {
        let bytes = id.to_be_bytes();
        for (i, &b) in bytes.iter().enumerate() {
            let pair = encode_hex_byte(b);
            out[i * 2] = pair[0];
            out[i * 2 + 1] = pair[1];
        }
        8
    } else {
        let hi = ((id >> 8) & 0x0F) as u8;
        let lo = (id & 0xFF) as u8;
        let lo_pair = encode_hex_byte(lo);
        out[0] = encode_hex_byte(hi)[1];
        out[1] = lo_pair[0];
        out[2] = lo_pair[1];
        3
    }
}

/// High-throughput zero-alloc ELM327 / STN1110 state machine.
pub struct Elm327Driver<T: RawByteTransport> {
    transport: T,
    rx_buf: [u8; 1024],
    frame_buf: [u8; 16],
    tx_buf: [u8; 32],
    isotp: IsoTpReassembler,
    kline_scratch: [u8; 264],
    kline_sdu_tmp: [u8; 256],
    kline_asm: KlineMultiLineAssembler,
    pub bus_framing: BusFraming,
    pub shadow: ShadowAtState,
    pub capabilities: AdapterCapabilities,
    pub response_timeout_ms: u16,
    pub cea_prefix: Option<u8>,
    pub elm_version_x10: u8,
    dirty: bool,
    line_count_failures: u8,
}

impl<T: RawByteTransport> Elm327Driver<T> {
    pub fn new(transport: T) -> Self {
        Self {
            transport,
            rx_buf: [0u8; 1024],
            frame_buf: [0u8; 16],
            tx_buf: [0u8; 32],
            isotp: IsoTpReassembler::new(),
            kline_scratch: [0u8; 264],
            kline_sdu_tmp: [0u8; 256],
            kline_asm: KlineMultiLineAssembler::new(),
            bus_framing: BusFraming::CanIsoTp11Bit,
            shadow: ShadowAtState::new(),
            capabilities: AdapterCapabilities {
                is_stn: false,
                supports_cra: false,
                supports_fcsh: false,
                supports_adaptive_timing: false,
                supports_line_count_hint: true,
                extended_headers: false,
                risk_report: BadAdapterReport {
                    risk: AdapterRiskLevel::StandardCompatible,
                    reasons_mask: 0,
                },
            },
            response_timeout_ms: 1500,
            cea_prefix: None,
            elm_version_x10: 0,
            dirty: false,
            line_count_failures: 0,
        }
    }

    pub fn transport_mut(&mut self) -> &mut T {
        &mut self.transport
    }

    async fn resync_if_dirty(&mut self) {
        if self.dirty {
            // Wait for any trailing prompt from an abandoned command without sending bare `\r`
            // (a bare `\r` repeats the last command on ELM327, which could re-execute Mode 04).
            let _ = self
                .transport
                .read_until_prompt(&mut self.rx_buf, 1200)
                .await;
            let _ = self.transport.drain_rx().await;
            self.dirty = false;
        }
    }

    async fn send_at_raw(&mut self, cmd: &[u8], timeout_ms: u16) -> Result<usize, ProtocolError> {
        self.resync_if_dirty().await;
        self.transport.write_all(cmd).await?;
        match self
            .transport
            .read_until_prompt(&mut self.rx_buf, timeout_ms)
            .await
        {
            Ok(resp) => Ok(resp.len()),
            Err(e) => {
                self.dirty = true;
                Err(e.into())
            }
        }
    }

    fn parse_elm_version_x10(banner: &[u8]) -> u8 {
        for i in 0..banner.len() {
            if (banner[i] == b'v' || banner[i] == b'V') && i + 1 < banner.len() && banner[i + 1].is_ascii_digit() {
                let major = banner[i + 1] - b'0';
                let minor = if i + 3 < banner.len() && banner[i + 2] == b'.' && banner[i + 3].is_ascii_digit() {
                    banner[i + 3] - b'0'
                } else {
                    0
                };
                return major.saturating_mul(10).saturating_add(minor);
            }
        }
        0
    }

    /// Sends `AT TPA<h>` (try protocol `h`, auto-search if it fails — from `OBD2/TryProtocol.java`).
    pub async fn try_protocol_auto(&mut self, proto: ElmProtocol) -> Result<(), ProtocolError> {
        let code = proto as u8;
        if code == 0 || code > 9 {
            let _ = self.send_at_raw(b"ATSP0\r", 1500).await?;
            self.shadow.invalidate();
            return Ok(());
        }
        let cmd = [b'A', b'T', b'T', b'P', b'A', b'0' + code, b'\r'];
        let _ = self.send_at_raw(&cmd, 1500).await.unwrap_or(0);
        self.shadow.invalidate();
        Ok(())
    }

    /// Reads the active protocol reported by the adapter (`ATDPN` — from `OBD2/GetProtocolNumber.java`).
    pub async fn describe_protocol_number(&mut self) -> Option<ElmProtocol> {
        let len = self.send_at_raw(b"ATDPN\r", 1500).await.ok()?;
        let mut digit = None;
        for &b in &self.rx_buf[..len] {
            if b.is_ascii_digit() {
                digit = Some(b - b'0');
                break;
            }
        }
        digit.and_then(ElmProtocol::from_code)
    }

    fn rx_contains_ok(&self, len: usize) -> bool {
        contains_ci(&self.rx_buf[..len], b"OK")
    }

    /// Initializes the ELM327/STN adapter and probes capabilities & Bad Adapter heuristics.
    pub async fn init(
        &mut self,
        endpoint: &AdapterEndpointInfo<'_>,
    ) -> Result<AdapterCapabilities, ProtocolError> {
        // Warm reset + strip whitespace/echo/linefeeds, enable headers
        let ati_len = self.send_at_raw(b"ATZ\r", 2500).await?;
        let mut ati_copy = [0u8; 64];
        let copy_n = ati_len.min(ati_copy.len());
        ati_copy[..copy_n].copy_from_slice(&self.rx_buf[..copy_n]);
        self.elm_version_x10 = Self::parse_elm_version_x10(&ati_copy[..copy_n]);

        let _ = self.send_at_raw(b"ATE0\r", 1500).await?;
        let _ = self.send_at_raw(b"ATL0\r", 1500).await?;
        let _ = self.send_at_raw(b"ATS0\r", 1500).await?;
        let _ = self.send_at_raw(b"ATH1\r", 1500).await?;
        let atat_len = self.send_at_raw(b"ATAT1\r", 1500).await.unwrap_or(0);
        let supports_adaptive_timing = self.rx_contains_ok(atat_len);

        // Probe STN1110/2120
        let sti_len = self.send_at_raw(b"STI\r", 1500).await.unwrap_or(0);
        let is_stn = sti_len > 0 && !contains_ci(&self.rx_buf[..sti_len], b"?");

        // Probe ATCRA hardware CAN filter & ATFCSH
        let cra_len = self.send_at_raw(b"ATCRA7E8\r", 1500).await.unwrap_or(0);
        let supports_cra = self.rx_contains_ok(cra_len);
        if supports_cra {
            self.shadow.rx_filter = Some(0x7E8);
            let _ = self.send_at_raw(b"ATCR\r", 1500).await;
            self.shadow.rx_filter = None;
        }

        let fc_len = self.send_at_raw(b"ATFCSH7E0\r", 1500).await.unwrap_or(0);
        let supports_fcsh = self.rx_contains_ok(fc_len);

        // Try CAN 11b/500k auto-search without writing EEPROM (`ATTPA6`), fallback to `ATSP0`
        let tp_len = self.send_at_raw(b"ATTPA6\r", 1500).await.unwrap_or(0);
        if !self.rx_contains_ok(tp_len) {
            let _ = self.send_at_raw(b"ATSP0\r", 1500).await?;
        }
        self.shadow.invalidate();

        let risk_report = assess_adapter(
            endpoint,
            &ati_copy[..copy_n],
            is_stn,
            supports_cra,
            supports_fcsh,
        );

        self.capabilities = AdapterCapabilities {
            is_stn,
            supports_cra,
            supports_fcsh,
            supports_adaptive_timing,
            supports_line_count_hint: true,
            extended_headers: false,
            risk_report,
        };
        Ok(self.capabilities)
    }

    /// Reads adapter supply voltage via `ATRV` (works even when PID `01 42` is unsupported).
    pub async fn read_battery_voltage_atrv(&mut self) -> Option<f32> {
        let len = self.send_at_raw(b"ATRV\r", 1500).await.ok()?;
        let mut buf = [0u8; 16];
        let mut n = 0usize;
        let mut started = false;
        let mut seen_dot = false;
        for &b in &self.rx_buf[..len] {
            if b.is_ascii_digit() {
                started = true;
                if n < buf.len() {
                    buf[n] = b;
                    n += 1;
                }
            } else if b == b'.' && started && !seen_dot {
                seen_dot = true;
                if n < buf.len() {
                    buf[n] = b;
                    n += 1;
                }
            } else if started {
                break;
            }
        }
        if n == 0 {
            return None;
        }
        let s = core::str::from_utf8(&buf[..n]).ok()?;
        let v = s.parse::<f32>().ok()?;
        if (6.0..=18.0).contains(&v) {
            Some(v)
        } else {
            None
        }
    }

    /// Re-initializes formatting registers after a vehicle starter cranking brownout resets `ATE1`.
    pub async fn warm_reinit(&mut self) -> Result<(), ProtocolError> {
        self.transport.drain_rx().await?;
        let _ = self.send_at_raw(b"ATE0\r", 1500).await?;
        let _ = self.send_at_raw(b"ATL0\r", 1500).await?;
        let _ = self.send_at_raw(b"ATS0\r", 1500).await?;
        let _ = self.send_at_raw(b"ATH1\r", 1500).await?;
        if self.capabilities.supports_adaptive_timing {
            let _ = self.send_at_raw(b"ATAT1\r", 1500).await?;
        }
        self.shadow.invalidate();
        Ok(())
    }

    /// Sets TX header (`ATSH`) and optional RX filter (`ATCRA`) only if different from `ShadowAtState`.
    pub async fn set_target(
        &mut self,
        tx_header: u32,
        rx_filter: Option<u32>,
    ) -> Result<(), ProtocolError> {
        self.set_target_zero_alloc(tx_header, rx_filter).await
    }

    /// Zero-alloc variant of `set_target` used on hot paths (no temporary `Vec`).
    pub async fn set_target_zero_alloc(
        &mut self,
        tx_header: u32,
        rx_filter: Option<u32>,
    ) -> Result<(), ProtocolError> {
        let mut id_ascii = [0u8; 8];
        if self.shadow.tx_header != Some(tx_header) {
            let n = format_can_id(tx_header, self.capabilities.extended_headers, &mut id_ascii);
            let mut cmd = [0u8; 16];
            cmd[..4].copy_from_slice(b"ATSH");
            cmd[4..4 + n].copy_from_slice(&id_ascii[..n]);
            cmd[4 + n] = b'\r';
            let _ = self.send_at_raw(&cmd[..5 + n], 1500).await?;
            self.shadow.tx_header = Some(tx_header);
        }

        if self.capabilities.supports_cra && self.shadow.rx_filter != rx_filter {
            match rx_filter {
                Some(rx_id) => {
                    let n = format_can_id(rx_id, self.capabilities.extended_headers, &mut id_ascii);
                    let mut cmd = [0u8; 16];
                    cmd[..5].copy_from_slice(b"ATCRA");
                    cmd[5..5 + n].copy_from_slice(&id_ascii[..n]);
                    cmd[5 + n] = b'\r';
                    let _ = self.send_at_raw(&cmd[..6 + n], 1500).await?;
                }
                None => {
                    let _ = self.send_at_raw(b"ATCR\r", 1500).await?;
                }
            }
            self.shadow.rx_filter = rx_filter;
        }
        Ok(())
    }

    /// Switches ELM327 physical/datalink protocol (`ATSPx`) and updates framing & header width.
    pub async fn select_protocol(&mut self, proto: ElmProtocol) -> Result<(), ProtocolError> {
        let cmd = [b'A', b'T', b'S', b'P', b'0' + (proto as u8), b'\r'];
        let _ = self.send_at_raw(&cmd, 1500).await?;
        self.bus_framing = proto.bus_framing();
        self.capabilities.extended_headers =
            matches!(proto, ElmProtocol::Can29Bit500k | ElmProtocol::Can29Bit250k);
        self.shadow.invalidate();
        self.shadow.protocol_code = Some(proto as u8);
        Ok(())
    }

    /// Configures 3-byte K-Line header (`ATSH xx yy zz`), 5-baud init address (`ATIIA zz`),
    /// wakeup period (`ATSW96`), periodic wakeup keep-alive (`ATWM ...`), 10400 baud (`ATIB10`),
    /// init timeout (`ATSTFF`), and Fast Init (`ATFI`) following PyRen's `set_iso_addr`.
    pub async fn configure_kline_session(
        &mut self,
        hdr: [u8; 3],
        init_addr: u8,
        wakeup_keepalive: &[u8],
    ) -> Result<(), ProtocolError> {
        let mut cmd = [0u8; 32];
        cmd[..4].copy_from_slice(b"ATSH");
        for (i, &b) in hdr.iter().enumerate() {
            let p = encode_hex_byte(b);
            cmd[4 + i * 2] = p[0];
            cmd[4 + i * 2 + 1] = p[1];
        }
        cmd[10] = b'\r';
        let _ = self.send_at_raw(&cmd[..11], 500).await?;

        let _ = self.send_at_raw(b"ATSW96\r", 400).await.unwrap_or(0);

        if !wakeup_keepalive.is_empty() {
            let needed = 4 + wakeup_keepalive.len() * 2 + 1;
            if needed > cmd.len() {
                return Err(ProtocolError::BufferTooSmall);
            }
            cmd[..4].copy_from_slice(b"ATWM");
            for (i, &b) in wakeup_keepalive.iter().enumerate() {
                let p = encode_hex_byte(b);
                cmd[4 + i * 2] = p[0];
                cmd[4 + i * 2 + 1] = p[1];
            }
            cmd[needed - 1] = b'\r';
            let _ = self.send_at_raw(&cmd[..needed], 400).await.unwrap_or(0);
        }

        let _ = self.send_at_raw(b"ATIB10\r", 400).await.unwrap_or(0);
        let _ = self.send_at_raw(b"ATSTFF\r", 400).await.unwrap_or(0);
        let _ = self.send_at_raw(b"ATAT0\r", 400).await.unwrap_or(0);

        let p_iia = encode_hex_byte(init_addr);
        cmd[..5].copy_from_slice(b"ATIIA");
        cmd[5] = p_iia[0];
        cmd[6] = p_iia[1];
        cmd[7] = b'\r';
        let _ = self.send_at_raw(&cmd[..8], 400).await.unwrap_or(0);

        let _ = self.send_at_raw(b"ATSP5\r", 500).await.unwrap_or(0);
        let _ = self.send_at_raw(b"ATFI\r", 1500).await.unwrap_or(0);
        let _ = self.send_at_raw(b"ATAT1\r", 400).await.unwrap_or(0);
        self.shadow.invalidate();
        Ok(())
    }

    /// Configures CAN 11-bit 500k ECU addressing (`7E0` -> `7E8`) following PyRen's `set_can_addr`.
    pub async fn configure_can_ecu_pyren(
        &mut self,
        tx_id: u32,
        rx_id: u32,
    ) -> Result<(), ProtocolError> {
        let mut id_buf = [0u8; 8];
        let id_len = format_can_id(tx_id, false, &mut id_buf);
        let mut cmd = [0u8; 20];
        cmd[..4].copy_from_slice(b"ATSH");
        cmd[4..4 + id_len].copy_from_slice(&id_buf[..id_len]);
        cmd[4 + id_len] = b'\r';
        let _ = self.send_at_raw(&cmd[..5 + id_len], 1500).await?;

        if self.capabilities.supports_fcsh {
            cmd[..6].copy_from_slice(b"ATFCSH");
            cmd[6..6 + id_len].copy_from_slice(&id_buf[..id_len]);
            cmd[6 + id_len] = b'\r';
            let _ = self.send_at_raw(&cmd[..7 + id_len], 1500).await.unwrap_or(0);
            let _ = self.send_at_raw(b"ATFCSD300000\r", 1500).await.unwrap_or(0);
            let _ = self.send_at_raw(b"ATFCSM1\r", 1500).await.unwrap_or(0);
        }

        let _ = self.send_at_raw(b"ATSTFF\r", 1500).await.unwrap_or(0);
        let _ = self.send_at_raw(b"ATAT0\r", 1500).await.unwrap_or(0);
        let _ = self.send_at_raw(b"ATSP6\r", 1500).await.unwrap_or(0);
        let _ = self.send_at_raw(b"ATAT1\r", 1500).await.unwrap_or(0);

        if self.capabilities.supports_cra {
            let rx_len = format_can_id(rx_id, false, &mut id_buf);
            cmd[..5].copy_from_slice(b"ATCRA");
            cmd[5..5 + rx_len].copy_from_slice(&id_buf[..rx_len]);
            cmd[5 + rx_len] = b'\r';
            let _ = self.send_at_raw(&cmd[..6 + rx_len], 1500).await.unwrap_or(0);
        }
        self.shadow.invalidate();
        Ok(())
    }

    /// Probes an ordered list of protocols (`ATSPx` + `0100`) returning the first active bus protocol.
    pub async fn auto_negotiate_protocol(
        &mut self,
        candidates: &[ElmProtocol],
        now_ms: u64,
    ) -> Result<ElmProtocol, ProtocolError> {
        for &proto in candidates {
            if self.select_protocol(proto).await.is_err() {
                continue;
            }
            if self.request_pdu(&[0x01, 0x00], Some(1), now_ms).await.is_ok() {
                return Ok(proto);
            }
        }
        Err(ProtocolError::NoProtocolMatched)
    }

    /// Executes semicolon-separated Start/Stop Diagnostic Commands (`ATCRA7E8;ATFCSH7E0;ATFCSD300000`) zero-alloc.
    pub async fn run_diag_sequence(&mut self, cmds: &[u8]) -> Result<(), ProtocolError> {
        for raw_part in cmds.split(|&b| b == b';') {
            let part = trim_ascii(raw_part);
            if part.is_empty() {
                continue;
            }
            if part.len() + 1 > self.tx_buf.len() {
                return Err(ProtocolError::BufferTooSmall);
            }
            let mut local = [0u8; 32];
            local[..part.len()].copy_from_slice(part);
            local[part.len()] = b'\r';
            let _ = self.send_at_raw(&local[..part.len() + 1], 400).await?;
            self.shadow.invalidate();
        }
        Ok(())
    }

    /// Sends an OBD/KWP/UDS PDU and returns the reassembled SDU (without heap allocation).
    /// Handles CAN 11/29-bit ISO-TP, K-Line KWP2000/ISO 9141-2, J1850, brownout echo detection,
    /// `STOPPED`, `BUFFER FULL`, and UDS/KWP `NRC 0x78` (`ResponsePending`).
    pub async fn request_pdu<'a>(
        &'a mut self,
        pdu: &[u8],
        expected_frames: Option<u8>,
        now_ms: u64,
    ) -> Result<(u32, &'a [u8]), ProtocolError> {
        let mut cmd_buf = [0u8; 32];
        let is_can = matches!(
            self.bus_framing,
            BusFraming::CanIsoTp11Bit | BusFraming::CanIsoTp29Bit
        );
        let mut hint = if is_can && self.capabilities.supports_line_count_hint {
            expected_frames
        } else {
            None
        };
        let mut cmd_len = format_obd_cmd(pdu, hint, &mut cmd_buf)?;

        let mut retries_left = 1u8;
        let mut hint_retried = false;
        let final_rx_id = loop {
            self.resync_if_dirty().await;
            let cmd_no_cr = &cmd_buf[..cmd_len - 1];
            // Always send the explicit command; never send bare `\r` to avoid repeating Mode 04 on clones.
            self.transport.write_all(&cmd_buf[..cmd_len]).await?;
            let rx_len = {
                match self
                    .transport
                    .read_until_prompt(&mut self.rx_buf, self.response_timeout_ms)
                    .await
                {
                    Ok(raw) => raw.len(),
                    Err(e) => {
                        self.dirty = true;
                        return Err(e.into());
                    }
                }
            };
            self.shadow.last_activity_ms = now_ms;

            let mut echo_hit = false;
            let mut status_hit: Option<ElmErrorKind> = None;
            let mut nrc78_pending = false;
            let mut assembled: Option<(u32, usize)> = None;

            self.isotp.reset();
            self.kline_asm.reset();

            let mut line_start = 0usize;
            while line_start <= rx_len {
                let slice = &self.rx_buf[line_start..rx_len];
                let rel_end = slice
                    .iter()
                    .position(|&b| b == b'\r' || b == b'\n')
                    .unwrap_or(slice.len());
                let line = trim_ascii(&slice[..rel_end]);
                line_start += rel_end + 1;

                if line.is_empty() {
                    continue;
                }
                if line.eq_ignore_ascii_case(cmd_no_cr) {
                    echo_hit = true;
                    continue;
                }
                if let Some(err_kind) = classify_status_line(line) {
                    status_hit = Some(err_kind);
                    continue;
                }

                if is_can {
                    if let Ok((can_id, byte_len)) = parse_elm_hex_line(
                        line,
                        self.capabilities.extended_headers,
                        &mut self.frame_buf,
                    ) {
                        if let Some((rx_id, sdu)) = self.isotp.push_frame(
                            can_id,
                            &self.frame_buf[..byte_len],
                            self.cea_prefix,
                        )? {
                            if sdu.len() >= 3 && sdu[0] == 0x7F && sdu[2] == 0x78 {
                                nrc78_pending = true;
                                continue;
                            }
                            if sdu.len() >= 3 && sdu[0] == 0x7F {
                                let sid = sdu[1];
                                let nrc = sdu[2];
                                if matches!(nrc, 0x33 | 0x35 | 0x36) {
                                    return Err(ProtocolError::SecurityGatewayBlocked { sid, nrc });
                                }
                                return Err(ProtocolError::Elm(ElmErrorKind::NegativeResponse {
                                    sid,
                                    nrc,
                                }));
                            }
                            assembled = Some((rx_id, sdu.len()));
                            break;
                        }
                    }
                } else {
                    match parse_kline_frame(
                        line,
                        self.bus_framing,
                        &mut self.kline_scratch,
                        &mut self.kline_sdu_tmp,
                    ) {
                        Ok((src_ecu, sdu_len)) => {
                            let sdu = &self.kline_sdu_tmp[..sdu_len];
                            if sdu.len() >= 3 && sdu[0] == 0x7F && sdu[2] == 0x78 {
                                nrc78_pending = true;
                                continue;
                            }
                            if sdu.len() >= 3 && sdu[0] == 0x7F {
                                let sid = sdu[1];
                                let nrc = sdu[2];
                                if matches!(nrc, 0x33 | 0x35 | 0x36) {
                                    return Err(ProtocolError::SecurityGatewayBlocked { sid, nrc });
                                }
                                return Err(ProtocolError::Elm(ElmErrorKind::NegativeResponse {
                                    sid,
                                    nrc,
                                }));
                            }
                            self.kline_asm.push_sdu(src_ecu, sdu)?;
                            assembled = Some((u32::from(src_ecu), sdu_len));
                        }
                        Err(ProtocolError::ChecksumMismatch) => {
                            return Err(ProtocolError::ChecksumMismatch);
                        }
                        Err(_) => {
                            // Ignore informational lines such as `BUS INIT: OK` or `SEARCHING...`
                            continue;
                        }
                    }
                }
            }

            if echo_hit && assembled.is_none() && retries_left > 0 {
                retries_left -= 1;
                self.warm_reinit().await?;
                continue;
            }

            if nrc78_pending && assembled.is_none() {
                let delayed_len = {
                    let raw = self
                        .transport
                        .read_until_prompt(&mut self.rx_buf, 1500)
                        .await?;
                    raw.len()
                };
                self.isotp.reset();
                self.kline_asm.reset();
                let mut pos = 0usize;
                while pos <= delayed_len {
                    let sl = &self.rx_buf[pos..delayed_len];
                    let rel_end = sl
                        .iter()
                        .position(|&b| b == b'\r' || b == b'\n')
                        .unwrap_or(sl.len());
                    let line = trim_ascii(&sl[..rel_end]);
                    pos += rel_end + 1;
                    if line.is_empty() {
                        continue;
                    }
                    if is_can {
                        if let Ok((can_id, byte_len)) = parse_elm_hex_line(
                            line,
                            self.capabilities.extended_headers,
                            &mut self.frame_buf,
                        ) {
                            if let Some((rx_id, sdu)) = self.isotp.push_frame(
                                can_id,
                                &self.frame_buf[..byte_len],
                                self.cea_prefix,
                            )? {
                                if sdu.len() >= 3 && sdu[0] == 0x7F {
                                    let sid = sdu[1];
                                    let nrc = sdu[2];
                                    if matches!(nrc, 0x33 | 0x35 | 0x36) {
                                        return Err(ProtocolError::SecurityGatewayBlocked { sid, nrc });
                                    }
                                    return Err(ProtocolError::Elm(ElmErrorKind::NegativeResponse {
                                        sid,
                                        nrc,
                                    }));
                                }
                                assembled = Some((rx_id, sdu.len()));
                                break;
                            }
                        }
                    } else if let Ok((src_ecu, sdu_len)) = parse_kline_frame(
                        line,
                        self.bus_framing,
                        &mut self.kline_scratch,
                        &mut self.kline_sdu_tmp,
                    ) {
                        let sdu = &self.kline_sdu_tmp[..sdu_len];
                        if sdu.len() >= 3 && sdu[0] == 0x7F {
                            let sid = sdu[1];
                            let nrc = sdu[2];
                            if matches!(nrc, 0x33 | 0x35 | 0x36) {
                                return Err(ProtocolError::SecurityGatewayBlocked { sid, nrc });
                            }
                            return Err(ProtocolError::Elm(ElmErrorKind::NegativeResponse {
                                sid,
                                nrc,
                            }));
                        }
                        self.kline_asm.push_sdu(src_ecu, sdu)?;
                        assembled = Some((u32::from(src_ecu), sdu_len));
                    }
                }
            }

            if let Some((rx_id, _len)) = assembled {
                if hint_retried {
                    self.line_count_failures = self.line_count_failures.saturating_add(1);
                    if self.line_count_failures >= 3 {
                        self.capabilities.supports_line_count_hint = false;
                    }
                }
                break rx_id;
            }

            if let Some(err_kind) = status_hit {
                if matches!(err_kind, ElmErrorKind::Stopped | ElmErrorKind::BufferFull)
                    && retries_left > 0
                {
                    retries_left -= 1;
                    self.transport.drain_rx().await?;
                    continue;
                }
                if hint.is_some()
                    && !hint_retried
                    && matches!(err_kind, ElmErrorKind::NoData | ElmErrorKind::UnknownCommand)
                {
                    hint = None;
                    hint_retried = true;
                    cmd_len = format_obd_cmd(pdu, None, &mut cmd_buf)?;
                    continue;
                }
                return Err(ProtocolError::Elm(err_kind));
            }

            if echo_hit && retries_left > 0 {
                retries_left -= 1;
                self.warm_reinit().await?;
                continue;
            }

            if hint.is_some() && !hint_retried {
                hint = None;
                hint_retried = true;
                cmd_len = format_obd_cmd(pdu, None, &mut cmd_buf)?;
                continue;
            }

            return Err(ProtocolError::InvalidFrame);
        };

        if is_can {
            Ok((final_rx_id, self.isotp.last_sdu()))
        } else {
            Ok((final_rx_id, self.kline_asm.last_sdu()))
        }
    }

    /// Convenience helper: sends request and strips `SID+0x40` + echoed PID/DID, returning payload `A, B, ...`.
    pub async fn request_payload<'a>(
        &'a mut self,
        pdu: &[u8],
        expected_frames: Option<u8>,
        now_ms: u64,
    ) -> Result<(u32, &'a [u8]), ProtocolError> {
        let (rx_id, sdu) = self.request_pdu(pdu, expected_frames, now_ms).await?;
        let payload = strip_service_echo(sdu, pdu)?;
        Ok((rx_id, payload))
    }

    /// Executes an active Action PID / Coding routine only if hardware & 12V battery checks pass.
    pub async fn execute_action_pid<'a>(
        &'a mut self,
        pdu: &[u8],
        battery_volts: Option<f32>,
        now_ms: u64,
    ) -> Result<(u32, &'a [u8]), ProtocolError> {
        check_action_pid_safety(self.capabilities.risk_report.risk, battery_volts)?;
        self.request_pdu(pdu, Some(1), now_ms).await
    }

    /// Sends UDS/KWP `TesterPresent` (`3E 80`) when an extended diagnostic session is active and bus is idle.
    pub async fn maybe_send_tester_present(
        &mut self,
        now_ms: u64,
        keepalive_interval_ms: u64,
    ) -> Result<bool, ProtocolError> {
        if !self.shadow.extended_session_active {
            return Ok(false);
        }
        if now_ms.saturating_sub(self.shadow.last_activity_ms) < keepalive_interval_ms {
            return Ok(false);
        }
        self.transport.write_all(b"3E80\r").await?;
        let _ = self
            .transport
            .read_until_prompt(&mut self.rx_buf, 200)
            .await?;
        self.shadow.last_activity_ms = now_ms;
        Ok(true)
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use obd_transport::mock::ScriptedRingTransport;

    #[tokio::test]
    async fn handles_shadow_at_and_brownout_recovery() {
        let responses: [&'static [u8]; 14] = [
            b"ELM327 v1.4b\r\r>", // ATZ
            b"OK\r\r>",           // ATE0
            b"OK\r\r>",           // ATL0
            b"OK\r\r>",           // ATS0
            b"OK\r\r>",           // ATH1
            b"OK\r\r>",           // ATAT1
            b"?\r\r>",            // STI
            b"OK\r\r>",           // ATCRA7E8
            b"OK\r\r>",           // ATCR
            b"OK\r\r>",           // ATFCSH7E0
            b"OK\r\r>",           // ATTPA6
            // First 010C1 triggers brownout echo + NO DATA
            b"010C1\rNO DATA\r\r>",
            // warm_reinit -> ATE0, ATL0, ATS0, ATH1, ATAT1
            b"OK\r\r>",
            b"OK\r\r>",
        ];
        // Use a larger scripted transport to cover warm_reinit + retry cleanly
        let all: [&'static [u8]; 18] = [
            responses[0],
            responses[1],
            responses[2],
            responses[3],
            responses[4],
            responses[5],
            responses[6],
            responses[7],
            responses[8],
            responses[9],
            responses[10],
            b"010C1\r\r>",
            b"OK\r\r>", // ATE0
            b"OK\r\r>", // ATL0
            b"OK\r\r>", // ATS0
            b"OK\r\r>", // ATH1
            b"OK\r\r>", // ATAT1
            b"7E804410C0C9C\r\r>",
        ];
        let mock = ScriptedRingTransport::new(all, 18, false);
        let mut drv = Elm327Driver::new(mock);
        let caps = drv.init(&AdapterEndpointInfo::simulated()).await.unwrap();
        assert!(!caps.is_stn);
        assert!(caps.supports_cra);

        let (rx_id, payload) = drv.request_payload(&[0x01, 0x0C], Some(1), 100).await.unwrap();
        assert_eq!(rx_id, 0x7E8);
        assert_eq!(payload, &[0x0C, 0x9C]);
    }

    #[tokio::test]
    async fn disables_line_count_hint_after_repeated_failures() {
        let all: [&'static [u8]; 17] = [
            b"ELM327 v2.1\r\r>", // ATZ
            b"OK\r\r>",          // ATE0
            b"OK\r\r>",          // ATL0
            b"OK\r\r>",          // ATS0
            b"OK\r\r>",          // ATH1
            b"OK\r\r>",          // ATAT1
            b"?\r\r>",           // STI
            b"OK\r\r>",          // ATCRA7E8
            b"OK\r\r>",          // ATCR
            b"OK\r\r>",          // ATFCSH7E0
            b"OK\r\r>",          // ATTPA6
            // Fail 1
            b"?\r\r>",
            b"7E804410C0C9C\r\r>",
            // Fail 2
            b"?\r\r>",
            b"7E804410C0C9C\r\r>",
            // Fail 3 -> auto-disables supports_line_count_hint
            b"?\r\r>",
            b"7E804410C0C9C\r\r>",
        ];
        let mock = ScriptedRingTransport::new(all, 17, false);
        let mut drv = Elm327Driver::new(mock);
        drv.init(&AdapterEndpointInfo::simulated()).await.unwrap();
        assert!(drv.capabilities.supports_line_count_hint);

        for _ in 0..3 {
            let (rx_id, payload) = drv.request_payload(&[0x01, 0x0C], Some(1), 100).await.unwrap();
            assert_eq!(rx_id, 0x7E8);
            assert_eq!(payload, &[0x0C, 0x9C]);
        }
        assert!(!drv.capabilities.supports_line_count_hint);
    }
}
