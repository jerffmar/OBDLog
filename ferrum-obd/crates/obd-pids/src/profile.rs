use obd_math::lvc::SensorTable;
use obd_math::rpn::{eval_rpn, Op};
use obd_math::MathError;
use rkyv::{Archive, Deserialize, Serialize};

#[derive(Debug)]
pub enum ProfileError {
    EncodeFailed,
    ValidationFailed,
}

impl core::fmt::Display for ProfileError {
    fn fmt(&self, f: &mut core::fmt::Formatter<'_>) -> core::fmt::Result {
        match self {
            Self::EncodeFailed => f.write_str("rkyv profile serialization failed"),
            Self::ValidationFailed => f.write_str("rkyv profile bytecheck validation failed"),
        }
    }
}

impl std::error::Error for ProfileError {}

/// Declarative OBDb + Car Scanner signal packed inside a single ECU response frame (Co-Frame Harvesting).
#[derive(Archive, Serialize, Deserialize, serde::Serialize, serde::Deserialize, Debug, Clone, PartialEq)]
pub struct ProfileSignal {
    pub sensor_id: u16,
    pub name: String,
    pub bit_offset: u16,
    pub bit_len: u8,
    pub signed: bool,
    pub scale: f32,
    pub offset: f32,
    pub min: f32,
    pub max: f32,
    pub unit_code: u8,
}

#[derive(Archive, Serialize, Deserialize, serde::Serialize, serde::Deserialize, Debug, Clone, PartialEq)]
pub struct ProfileCommand {
    pub tx_header: u32,
    pub rx_filter: Option<u32>,
    pub pdu: Vec<u8>,
    pub expected_frames: Option<u8>,
    pub tier: u8,
    pub interval_ms: u32,
    pub start_diag_cmds: String,
    pub stop_diag_cmds: String,
    pub signals: Vec<ProfileSignal>,
}

#[derive(Archive, Serialize, Deserialize, serde::Serialize, serde::Deserialize, Debug, Clone, PartialEq)]
pub struct ActionPidSpec {
    pub name: String,
    pub tx_header: u32,
    pub rx_filter: Option<u32>,
    pub pdu: Vec<u8>,
    pub requires_extended_session: bool,
}

#[derive(Archive, Serialize, Deserialize, serde::Serialize, serde::Deserialize, Debug, Clone, PartialEq)]
pub struct EcuProfile {
    pub oem: String,
    pub model: String,
    pub protocol: String,
    pub init_commands: Vec<String>,
    pub keepalive_ms: u32,
    pub commands: Vec<ProfileCommand>,
    pub actions: Vec<ActionPidSpec>,
}

/// Serializes an `EcuProfile` offline into a zero-copy `.fobd` binary payload.
pub fn compile_profile_to_bytes(profile: &EcuProfile) -> Result<Vec<u8>, ProfileError> {
    rkyv::to_bytes::<rkyv::rancor::Error>(profile)
        .map(|v| v.into_vec())
        .map_err(|_| ProfileError::EncodeFailed)
}

/// Accesses an archived `.fobd` buffer with `bytecheck` validation and **0 heap allocations**.
pub fn access_archived_profile(bytes: &[u8]) -> Result<&ArchivedEcuProfile, ProfileError> {
    rkyv::access::<ArchivedEcuProfile, rkyv::rancor::Error>(bytes)
        .map_err(|_| ProfileError::ValidationFailed)
}

/// Evaluates an archived signal directly from `rkyv` zero-copy memory without deserializing.
pub fn eval_archived_signal<const N: usize>(
    sig: &ArchivedProfileSignal,
    payload: &[u8],
    lvc: Option<&SensorTable<N>>,
) -> Result<f32, MathError> {
    let ops = [
        Op::LoadBits {
            bit_offset: sig.bit_offset.to_native(),
            bit_len: sig.bit_len,
            signed: sig.signed,
        },
        Op::PushConst(sig.scale.to_native()),
        Op::Mul,
        Op::PushConst(sig.offset.to_native()),
        Op::Add,
        Op::Clamp {
            min: sig.min.to_native(),
            max: sig.max.to_native(),
        },
    ];
    eval_rpn::<N, 1>(&ops, payload, lvc, None, 0.0)
}

/// Builds a reference multi-signal OEM profile for Renault/Dacia Sandero 1.0 B4D + UDS EV BMS example.
pub fn sample_oem_profile() -> EcuProfile {
    EcuProfile {
        oem: "Renault/Dacia".into(),
        model: "Sandero II / Logan II 1.0 B4D".into(),
        protocol: "ISO15765_11BIT_500K".into(),
        init_commands: vec!["ATSH7E0".into(), "ATCRA7E8".into(), "1003".into()],
        keepalive_ms: 2000,
        commands: vec![
            ProfileCommand {
                tx_header: 0x7E0,
                rx_filter: Some(0x7E8),
                pdu: vec![0x22, 0xF4, 0x0C],
                expected_frames: Some(1),
                tier: 0,
                interval_ms: 50,
                start_diag_cmds: String::new(),
                stop_diag_cmds: String::new(),
                signals: vec![ProfileSignal {
                    sensor_id: 0x000C,
                    name: "UDS Engine RPM".into(),
                    bit_offset: 0,
                    bit_len: 16,
                    signed: false,
                    scale: 0.25,
                    offset: 0.0,
                    min: 0.0,
                    max: 9000.0,
                    unit_code: 0,
                }],
            },
            ProfileCommand {
                tx_header: 0x7E0,
                rx_filter: Some(0x7E8),
                pdu: vec![0x22, 0x10, 0x1C],
                expected_frames: Some(1),
                tier: 1,
                interval_ms: 200,
                start_diag_cmds: String::new(),
                stop_diag_cmds: String::new(),
                signals: vec![
                    ProfileSignal {
                        sensor_id: 0x0110,
                        name: "Boost Pressure".into(),
                        bit_offset: 0,
                        bit_len: 16,
                        signed: false,
                        scale: 0.1,
                        offset: 0.0,
                        min: 0.0,
                        max: 350.0,
                        unit_code: 3,
                    },
                    // Second signal co-harvested from the exact same response frame!
                    ProfileSignal {
                        sensor_id: 0x0111,
                        name: "Charge Air Temp".into(),
                        bit_offset: 16,
                        bit_len: 8,
                        signed: false,
                        scale: 1.0,
                        offset: -40.0,
                        min: -40.0,
                        max: 180.0,
                        unit_code: 2,
                    },
                ],
            },
        ],
        actions: vec![ActionPidSpec {
            name: "Reset Throttle Adaptation".into(),
            tx_header: 0x7E0,
            rx_filter: Some(0x7E8),
            pdu: vec![0x31, 0x01, 0x02, 0x01],
            requires_extended_session: true,
        }],
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn rkyv_zero_copy_profile_roundtrip_and_coframe_eval() {
        let profile = sample_oem_profile();
        let bytes = compile_profile_to_bytes(&profile).unwrap();
        let archived = access_archived_profile(&bytes).unwrap();
        assert_eq!(archived.oem.as_str(), "Renault/Dacia");
        assert_eq!(archived.commands.len(), 2);

        // Co-frame response for 22 10 1C: Boost = 0x04B0 (1200 * 0.1 = 120.0 kPa), IAT = 0x4B (75 - 40 = 35 C)
        let cmd = &archived.commands[1];
        let boost = eval_archived_signal::<16>(&cmd.signals[0], &[0x04, 0xB0, 0x4B], None).unwrap();
        let iat = eval_archived_signal::<16>(&cmd.signals[1], &[0x04, 0xB0, 0x4B], None).unwrap();
        assert!((boost - 120.0).abs() < 0.001);
        assert!((iat - 35.0).abs() < 0.001);
    }
}
