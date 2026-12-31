//! Zero-allocation ELM327/STN1110 state machine, ISO-TP (ISO 15765-2), KWP2000/UDS session manager,
//! adapter hardware safety guard, and header-aware multi-tier scheduler.

pub mod adapter_guard;
pub mod elm327;
pub mod hex;
pub mod isotp;
pub mod kline;
pub mod scheduler;

use obd_transport::TransportError;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ElmErrorKind {
    NoData,
    Stopped,
    BufferFull,
    CanError,
    UnableToConnect,
    UnknownCommand,
    EchoDetected,
    NegativeResponse { sid: u8, nrc: u8 },
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ProtocolError {
    Transport(TransportError),
    Elm(ElmErrorKind),
    InvalidHex,
    InvalidFrame,
    ChecksumMismatch,
    NoProtocolMatched,
    IsoTpSequenceMismatch { expected: u8, got: u8 },
    IsoTpLengthOverflow,
    ServiceMismatch { expected_sid: u8, got_sid: u8 },
    SecurityGatewayBlocked { sid: u8, nrc: u8 },
    UnsafeAdapterForAction,
    LowBatteryForAction,
    BufferTooSmall,
}

impl From<TransportError> for ProtocolError {
    fn from(value: TransportError) -> Self {
        Self::Transport(value)
    }
}

impl core::fmt::Display for ProtocolError {
    fn fmt(&self, f: &mut core::fmt::Formatter<'_>) -> core::fmt::Result {
        match self {
            Self::Transport(e) => write!(f, "transport: {e}"),
            Self::Elm(k) => write!(f, "elm error: {k:?}"),
            Self::InvalidHex => f.write_str("invalid hex character"),
            Self::InvalidFrame => f.write_str("invalid CAN/ISO-TP frame"),
            Self::ChecksumMismatch => f.write_str("K-Line KWP2000/ISO-9141 checksum mismatch"),
            Self::NoProtocolMatched => f.write_str("no compatible OBD/ECU protocol responded"),
            Self::IsoTpSequenceMismatch { expected, got } => {
                write!(f, "ISO-TP SN mismatch: expected {expected}, got {got}")
            }
            Self::IsoTpLengthOverflow => f.write_str("ISO-TP payload exceeds 4095 bytes"),
            Self::ServiceMismatch { expected_sid, got_sid } => {
                write!(f, "service mismatch: expected {expected_sid:#04X}, got {got_sid:#04X}")
            }
            Self::SecurityGatewayBlocked { sid, nrc } => {
                write!(f, "OEM SGW/SFD security gateway blocked SID {sid:#04X} (NRC {nrc:#04X})")
            }
            Self::UnsafeAdapterForAction => {
                f.write_str("Action/Coding blocked on high-risk bad ELM327 adapter")
            }
            Self::LowBatteryForAction => {
                f.write_str("Action/Coding blocked due to battery voltage < 11.8V")
            }
            Self::BufferTooSmall => f.write_str("output buffer too small"),
        }
    }
}

impl std::error::Error for ProtocolError {}
