use obd_math::rpn::Op;
use obd_math::virtual_sensors::sensor_id;

#[repr(u8)]
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Unit {
    Rpm = 0,
    KmPerHour = 1,
    Celsius = 2,
    KiloPascal = 3,
    GramsPerSec = 4,
    Percent = 5,
    Degrees = 6,
    Volts = 7,
    LitersPerHour = 8,
    KmPerLiter = 9,
    Ratio = 10,
    MilliVolt = 11,
}

pub struct StaticPidDef {
    pub pid: u8,
    pub sensor_id: u16,
    pub name: &'static str,
    pub unit: Unit,
    pub expected_data_len: u8,
    pub rpn: &'static [Op],
}

static RPN_PCT_100_255: &[Op] = &[Op::LoadByte(0), Op::PushConst(100.0 / 255.0), Op::Mul];
static RPN_TEMP_MINUS_40: &[Op] = &[Op::LoadByte(0), Op::PushConst(40.0), Op::Sub];
static RPN_FUEL_TRIM: &[Op] = &[
    Op::LoadByte(0),
    Op::PushConst(128.0),
    Op::Sub,
    Op::PushConst(100.0 / 128.0),
    Op::Mul,
];
static RPN_BYTE_0_RAW: &[Op] = &[Op::LoadByte(0)];
static RPN_RPM: &[Op] = &[Op::LoadU16Be(0), Op::PushConst(0.25), Op::Mul];
static RPN_TIMING: &[Op] = &[
    Op::LoadByte(0),
    Op::PushConst(2.0),
    Op::Div,
    Op::PushConst(64.0),
    Op::Sub,
];
static RPN_MAF: &[Op] = &[Op::LoadU16Be(0), Op::PushConst(0.01), Op::Mul];
static RPN_CTRL_VOLT: &[Op] = &[Op::LoadU16Be(0), Op::PushConst(0.001), Op::Mul];

pub static SAE_MODE01_PIDS: &[StaticPidDef] = &[
    StaticPidDef {
        pid: 0x04,
        sensor_id: sensor_id::ENGINE_LOAD_PCT,
        name: "Engine Load",
        unit: Unit::Percent,
        expected_data_len: 1,
        rpn: RPN_PCT_100_255,
    },
    StaticPidDef {
        pid: 0x05,
        sensor_id: sensor_id::COOLANT_TEMP_C,
        name: "Coolant Temp",
        unit: Unit::Celsius,
        expected_data_len: 1,
        rpn: RPN_TEMP_MINUS_40,
    },
    StaticPidDef {
        pid: 0x06,
        sensor_id: sensor_id::STFT1_PCT,
        name: "STFT Bank 1",
        unit: Unit::Percent,
        expected_data_len: 1,
        rpn: RPN_FUEL_TRIM,
    },
    StaticPidDef {
        pid: 0x07,
        sensor_id: sensor_id::LTFT1_PCT,
        name: "LTFT Bank 1",
        unit: Unit::Percent,
        expected_data_len: 1,
        rpn: RPN_FUEL_TRIM,
    },
    StaticPidDef {
        pid: 0x0B,
        sensor_id: sensor_id::MAP_KPA,
        name: "Intake MAP",
        unit: Unit::KiloPascal,
        expected_data_len: 1,
        rpn: RPN_BYTE_0_RAW,
    },
    StaticPidDef {
        pid: 0x0C,
        sensor_id: sensor_id::RPM,
        name: "Engine RPM",
        unit: Unit::Rpm,
        expected_data_len: 2,
        rpn: RPN_RPM,
    },
    StaticPidDef {
        pid: 0x0D,
        sensor_id: sensor_id::VSS_KMH,
        name: "Vehicle Speed",
        unit: Unit::KmPerHour,
        expected_data_len: 1,
        rpn: RPN_BYTE_0_RAW,
    },
    StaticPidDef {
        pid: 0x0E,
        sensor_id: sensor_id::TIMING_ADV_DEG,
        name: "Timing Advance",
        unit: Unit::Degrees,
        expected_data_len: 1,
        rpn: RPN_TIMING,
    },
    StaticPidDef {
        pid: 0x0F,
        sensor_id: sensor_id::IAT_C,
        name: "Intake Air Temp",
        unit: Unit::Celsius,
        expected_data_len: 1,
        rpn: RPN_TEMP_MINUS_40,
    },
    StaticPidDef {
        pid: 0x10,
        sensor_id: sensor_id::MAF_GPS,
        name: "MAF Rate",
        unit: Unit::GramsPerSec,
        expected_data_len: 2,
        rpn: RPN_MAF,
    },
    StaticPidDef {
        pid: 0x11,
        sensor_id: sensor_id::TPS_PCT,
        name: "Throttle Pos",
        unit: Unit::Percent,
        expected_data_len: 1,
        rpn: RPN_PCT_100_255,
    },
    StaticPidDef {
        pid: 0x2F,
        sensor_id: sensor_id::FUEL_LEVEL_PCT,
        name: "Fuel Tank Level",
        unit: Unit::Percent,
        expected_data_len: 1,
        rpn: RPN_PCT_100_255,
    },
    StaticPidDef {
        pid: 0x42,
        sensor_id: sensor_id::CONTROL_MODULE_V,
        name: "Control Module Voltage",
        unit: Unit::Volts,
        expected_data_len: 2,
        rpn: RPN_CTRL_VOLT,
    },
    StaticPidDef {
        pid: 0x46,
        sensor_id: sensor_id::AMBIENT_TEMP_C,
        name: "Ambient Air Temp",
        unit: Unit::Celsius,
        expected_data_len: 1,
        rpn: RPN_TEMP_MINUS_40,
    },
    StaticPidDef {
        pid: 0x52,
        sensor_id: sensor_id::ETHANOL_PCT,
        name: "Ethanol Fuel %",
        unit: Unit::Percent,
        expected_data_len: 1,
        rpn: RPN_PCT_100_255,
    },
];

pub fn lookup_sae_mode01(pid: u8) -> Option<&'static StaticPidDef> {
    SAE_MODE01_PIDS.iter().find(|p| p.pid == pid)
}

/// Bitmap decoded from `01 00`, `01 20`, `01 40`, `01 60`, etc.
#[derive(Debug, Clone, Copy, Default)]
pub struct SupportedPidsBitmap(pub [u32; 8]);

impl SupportedPidsBitmap {
    /// Updates bitmap block for base PID (`0x00`, `0x20`, `0x40`, ...) from 4-byte response `[A, B, C, D]`.
    pub fn update_block(&mut self, base_pid: u8, data: &[u8]) {
        if data.len() < 4 || (base_pid % 0x20) != 0 {
            return;
        }
        let idx = usize::from(base_pid / 0x20);
        if idx < self.0.len() {
            self.0[idx] = u32::from_be_bytes([data[0], data[1], data[2], data[3]]);
        }
    }

    pub fn is_supported(&self, pid: u8) -> bool {
        if pid == 0 {
            return true;
        }
        let zero_based = pid - 1;
        let block = usize::from(zero_based / 32);
        let bit = 31 - usize::from(zero_based % 32);
        if block >= self.0.len() {
            return false;
        }
        ((self.0[block] >> bit) & 1) != 0
    }
}

/// Decoded I/M Readiness status from PID `01 01` (Whitepaper §4.1).
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct ImReadinessStatus {
    pub mil_on: bool,
    pub dtc_count: u8,
    pub is_compression_ignition: bool,
    pub monitors_supported_mask: u16,
    pub monitors_incomplete_mask: u16,
}

pub fn decode_im_readiness_0101(data: &[u8]) -> Option<ImReadinessStatus> {
    if data.len() < 4 {
        return None;
    }
    let mil_on = (data[0] & 0x80) != 0;
    let dtc_count = data[0] & 0x7F;
    let is_compression_ignition = (data[1] & 0x08) != 0;
    let supported = (u16::from(data[1] & 0x07) << 8) | u16::from(data[2]);
    let incomplete = (u16::from((data[1] >> 4) & 0x07) << 8) | u16::from(data[3]);
    Some(ImReadinessStatus {
        mil_on,
        dtc_count,
        is_compression_ignition,
        monitors_supported_mask: supported,
        monitors_incomplete_mask: incomplete,
    })
}

/// Builds a Mode `02` Freeze-Frame request PDU (`[0x02, pid, frame_idx]`).
#[inline]
pub const fn build_freeze_frame_pdu(pid: u8, frame_idx: u8) -> [u8; 3] {
    [0x02, pid, frame_idx]
}

/// Zero-alloc 5-byte ASCII DTC representation (`P0171`, `U0100`, etc.).
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct DtcCode(pub [u8; 5]);

impl DtcCode {
    pub fn as_str(&self) -> &str {
        core::str::from_utf8(&self.0).unwrap_or("P0000")
    }
}

const HEX_CH: &[u8; 16] = b"0123456789ABCDEF";

/// Decodes SAE Mode `03`/`07`/`0A` DTC bytes (either `[count, hi, lo, ...]` on CAN or raw `[hi, lo, ...]`).
pub fn parse_dtc_list(payload: &[u8], has_count_prefix: bool, out: &mut [DtcCode]) -> usize {
    let bytes = if has_count_prefix && !payload.is_empty() {
        &payload[1..]
    } else {
        payload
    };
    let mut written = 0usize;
    for pair in bytes.chunks_exact(2) {
        if written >= out.len() {
            break;
        }
        let hi = pair[0];
        let lo = pair[1];
        if hi == 0 && lo == 0 {
            continue;
        }
        let sys = match hi >> 6 {
            0 => b'P',
            1 => b'C',
            2 => b'B',
            _ => b'U',
        };
        let d1 = HEX_CH[usize::from((hi >> 4) & 0x03)];
        let d2 = HEX_CH[usize::from(hi & 0x0F)];
        let d3 = HEX_CH[usize::from(lo >> 4)];
        let d4 = HEX_CH[usize::from(lo & 0x0F)];
        out[written] = DtcCode([sys, d1, d2, d3, d4]);
        written += 1;
    }
    written
}

/// Mode `06` onboard monitoring test result (CAN ISO 15765-4 format: 9 bytes per record).
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct Mode06Monitor {
    pub mid: u8,
    pub tid: u8,
    pub uasid: u8,
    pub value: u16,
    pub min: u16,
    pub max: u16,
    pub passed: bool,
}

pub fn parse_mode06_monitors(payload: &[u8], out: &mut [Mode06Monitor]) -> usize {
    let mut count = 0usize;
    for chunk in payload.chunks_exact(9) {
        if count >= out.len() {
            break;
        }
        let mid = chunk[0];
        let tid = chunk[1];
        let uasid = chunk[2];
        let value = u16::from_be_bytes([chunk[3], chunk[4]]);
        let min = u16::from_be_bytes([chunk[5], chunk[6]]);
        let max = u16::from_be_bytes([chunk[7], chunk[8]]);
        let passed = value >= min && value <= max;
        out[count] = Mode06Monitor {
            mid,
            tid,
            uasid,
            value,
            min,
            max,
            passed,
        };
        count += 1;
    }
    count
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn decodes_supported_pids_and_dtcs_and_mode06() {
        let mut bm = SupportedPidsBitmap::default();
        // Bit 12 (0x0C) is bit (32 - 12) = 20 -> 0x0010_0000 -> [0x00, 0x10, 0x00, 0x00]
        bm.update_block(0x00, &[0x00, 0x10, 0x00, 0x00]);
        assert!(bm.is_supported(0x0C));
        assert!(!bm.is_supported(0x0D));

        let mut dtcs = [DtcCode([0; 5]); 4];
        let n = parse_dtc_list(&[0x02, 0x01, 0x71, 0x03, 0x00, 0xC1, 0x00], true, &mut dtcs);
        assert_eq!(n, 3);
        assert_eq!(dtcs[0].as_str(), "P0171");
        assert_eq!(dtcs[1].as_str(), "P0300");
        assert_eq!(dtcs[2].as_str(), "U0100");

        let mut m06 = [Mode06Monitor {
            mid: 0,
            tid: 0,
            uasid: 0,
            value: 0,
            min: 0,
            max: 0,
            passed: false,
        }; 2];
        let mc = parse_mode06_monitors(&[0xA2, 0x0B, 0x24, 0x00, 0x02, 0x00, 0x00, 0x00, 0x10], &mut m06);
        assert_eq!(mc, 1);
        assert!(m06[0].passed);
        assert_eq!(m06[0].value, 2);
    }
}
