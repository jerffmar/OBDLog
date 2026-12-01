//! Zero-allocation transport abstractions for ELM327/STN byte streams and native CAN frames.

pub mod mock;
#[cfg(feature = "serial")]
pub mod serial;
pub mod tcp;

use core::future::Future;
use tokio::io::{AsyncRead, AsyncReadExt};

/// Transport-layer error codes without heap allocation (`Box`/`String`).
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum TransportError {
    Timeout,
    Disconnected,
    BufferOverflow,
    IoErrno(i32),
    InvalidConfig,
}

impl core::fmt::Display for TransportError {
    fn fmt(&self, f: &mut core::fmt::Formatter<'_>) -> core::fmt::Result {
        match self {
            Self::Timeout => f.write_str("transport timeout"),
            Self::Disconnected => f.write_str("transport disconnected"),
            Self::BufferOverflow => f.write_str("transport rx buffer overflow"),
            Self::IoErrno(e) => write!(f, "transport io errno {e}"),
            Self::InvalidConfig => f.write_str("invalid transport config"),
        }
    }
}

impl std::error::Error for TransportError {}

impl From<std::io::Error> for TransportError {
    fn from(err: std::io::Error) -> Self {
        match err.kind() {
            std::io::ErrorKind::TimedOut => Self::Timeout,
            std::io::ErrorKind::UnexpectedEof
            | std::io::ErrorKind::ConnectionReset
            | std::io::ErrorKind::ConnectionAborted
            | std::io::ErrorKind::BrokenPipe => Self::Disconnected,
            _ => Self::IoErrno(err.raw_os_error().unwrap_or(-1)),
        }
    }
}

/// Physical / wireless link classification for Bad Adapter heuristics (Whitepaper §3.2–3.3).
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum LinkKind {
    BluetoothClassic,
    BluetoothBle,
    BluetoothMfi,
    WifiTcp,
    UsbSerial,
    SocketCan,
    Simulated,
}

/// Endpoint metadata used by `obd-protocol::adapter_guard` to detect risky hardware.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct AdapterEndpointInfo<'a> {
    pub name: &'a str,
    pub mac_address: Option<[u8; 6]>,
    pub link_kind: LinkKind,
}

impl<'a> AdapterEndpointInfo<'a> {
    pub const fn simulated() -> Self {
        Self {
            name: "Simulated ELM327",
            mac_address: None,
            link_kind: LinkKind::Simulated,
        }
    }
}

/// Native CAN frame representation for SocketCAN / CAN-FD direct links.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct CanFrame {
    pub id: u32,
    pub extended: bool,
    pub dlc: u8,
    pub data: [u8; 8],
}

/// Asynchronous zero-alloc byte transport for ELM327/STN1110 adapters.
/// Uses RPITIT so futures never box on the heap.
pub trait RawByteTransport: Send {
    fn write_all(&mut self, buf: &[u8]) -> impl Future<Output = Result<(), TransportError>> + Send;

    fn read_until_prompt<'a>(
        &mut self,
        rx_buf: &'a mut [u8],
        timeout_ms: u16,
    ) -> impl Future<Output = Result<&'a [u8], TransportError>> + Send;

    fn drain_rx(&mut self) -> impl Future<Output = Result<(), TransportError>> + Send;
}

/// Asynchronous native CAN frame transport (e.g., SocketCAN).
pub trait CanFrameTransport: Send {
    fn send_frame(
        &mut self,
        frame: &CanFrame,
    ) -> impl Future<Output = Result<(), TransportError>> + Send;

    fn recv_frame(
        &mut self,
        timeout_ms: u16,
    ) -> impl Future<Output = Result<CanFrame, TransportError>> + Send;
}

/// Fixed-capacity residual framer shared across TCP and Serial ELM327 transports.
/// Preserves bytes received after `'>'` for the subsequent transaction without heap allocations.
pub struct PromptFramer {
    residual: [u8; 512],
    residual_len: usize,
}

impl Default for PromptFramer {
    fn default() -> Self {
        Self::new()
    }
}

impl PromptFramer {
    pub const fn new() -> Self {
        Self {
            residual: [0u8; 512],
            residual_len: 0,
        }
    }

    pub fn clear(&mut self) {
        self.residual_len = 0;
    }

    /// Reads from `reader` until `b'>'` is observed, copying all preceding bytes into `rx_buf`.
    pub async fn read_until_prompt<'a, R: AsyncRead + Unpin>(
        &mut self,
        reader: &mut R,
        rx_buf: &'a mut [u8],
        timeout_ms: u16,
    ) -> Result<&'a [u8], TransportError> {
        let mut out_len = 0usize;

        // First drain any buffered residual bytes from previous TCP/UART read.
        if self.residual_len > 0 {
            if let Some(pos) = self.residual[..self.residual_len]
                .iter()
                .position(|&b| b == b'>')
            {
                if pos > rx_buf.len() {
                    return Err(TransportError::BufferOverflow);
                }
                rx_buf[..pos].copy_from_slice(&self.residual[..pos]);
                let remain = self.residual_len - (pos + 1);
                if remain > 0 {
                    self.residual.copy_within(pos + 1..self.residual_len, 0);
                }
                self.residual_len = remain;
                return Ok(&rx_buf[..pos]);
            }

            if self.residual_len > rx_buf.len() {
                return Err(TransportError::BufferOverflow);
            }
            rx_buf[..self.residual_len].copy_from_slice(&self.residual[..self.residual_len]);
            out_len = self.residual_len;
            self.residual_len = 0;
        }

        let deadline = tokio::time::Instant::now()
            + tokio::time::Duration::from_millis(u64::from(timeout_ms.max(1)));
        let mut chunk = [0u8; 256];

        loop {
            let now = tokio::time::Instant::now();
            if now >= deadline {
                return Err(TransportError::Timeout);
            }
            let remaining = deadline.saturating_duration_since(now);
            let n = match tokio::time::timeout(remaining, reader.read(&mut chunk)).await {
                Ok(Ok(0)) => return Err(TransportError::Disconnected),
                Ok(Ok(n)) => n,
                Ok(Err(e)) => return Err(TransportError::from(e)),
                Err(_) => return Err(TransportError::Timeout),
            };

            if let Some(pos) = chunk[..n].iter().position(|&b| b == b'>') {
                if out_len + pos > rx_buf.len() {
                    return Err(TransportError::BufferOverflow);
                }
                rx_buf[out_len..out_len + pos].copy_from_slice(&chunk[..pos]);
                out_len += pos;

                let tail = n - (pos + 1);
                if tail > 0 {
                    if tail > self.residual.len() {
                        return Err(TransportError::BufferOverflow);
                    }
                    self.residual[..tail].copy_from_slice(&chunk[pos + 1..n]);
                    self.residual_len = tail;
                }
                return Ok(&rx_buf[..out_len]);
            }

            if out_len + n > rx_buf.len() {
                return Err(TransportError::BufferOverflow);
            }
            rx_buf[out_len..out_len + n].copy_from_slice(&chunk[..n]);
            out_len += n;
        }
    }

    /// Best-effort drain of any pending bytes within a short window (e.g. after `STOPPED`).
    pub async fn drain_rx<R: AsyncRead + Unpin>(&mut self, reader: &mut R) -> Result<(), TransportError> {
        self.residual_len = 0;
        let mut scratch = [0u8; 256];
        loop {
            match tokio::time::timeout(
                tokio::time::Duration::from_millis(15),
                reader.read(&mut scratch),
            )
            .await
            {
                Ok(Ok(0)) => return Err(TransportError::Disconnected),
                Ok(Ok(_)) => continue,
                Ok(Err(e)) => return Err(TransportError::from(e)),
                Err(_) => return Ok(()),
            }
        }
    }
}
