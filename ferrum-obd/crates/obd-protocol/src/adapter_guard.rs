use crate::ProtocolError;
use obd_transport::{AdapterEndpointInfo, LinkKind};

pub const REASON_MAC_11_22_33: u16 = 1 << 0;
pub const REASON_MAC_00_00_00: u16 = 1 << 1;
pub const REASON_NAME_MINI: u16 = 1 << 2;
pub const REASON_PROPRIETARY_XTOOL: u16 = 1 << 3;
pub const REASON_KONNWEI_DROP_RISK: u16 = 1 << 4;
pub const REASON_FAKE_V21_BROKEN_FC: u16 = 1 << 5;
pub const REASON_WIFI_MOBILE_DATA_WARN: u16 = 1 << 6;

/// Risk classification derived from Whitepaper §3.3 ("Bad Adapters") & §8.2.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum AdapterRiskLevel {
    CertifiedReference,
    StandardCompatible,
    SuspectClone,
    HighRiskBadAdapter,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct BadAdapterReport {
    pub risk: AdapterRiskLevel,
    pub reasons_mask: u16,
}

fn contains_ascii_ci(haystack: &[u8], needle: &[u8]) -> bool {
    if needle.is_empty() || haystack.len() < needle.len() {
        return false;
    }
    haystack
        .windows(needle.len())
        .any(|w| w.eq_ignore_ascii_case(needle))
}

/// Evaluates adapter hardware reliability using endpoint metadata, `ATI` banner, and command probes.
pub fn assess_adapter(
    endpoint: &AdapterEndpointInfo<'_>,
    ati_banner: &[u8],
    is_stn: bool,
    supports_cra: bool,
    supports_fcsh: bool,
) -> BadAdapterReport {
    let mut reasons = 0u16;
    let name_bytes = endpoint.name.as_bytes();

    if let Some(mac) = endpoint.mac_address {
        if mac[0] == 0x11 && mac[1] == 0x22 && mac[2] == 0x33 {
            reasons |= REASON_MAC_11_22_33;
        }
        if mac[0] == 0x00 && mac[1] == 0x00 && mac[2] == 0x00 {
            reasons |= REASON_MAC_00_00_00;
        }
    }

    if contains_ascii_ci(name_bytes, b"mini") {
        reasons |= REASON_NAME_MINI;
    }
    if contains_ascii_ci(name_bytes, b"xtool") || contains_ascii_ci(ati_banner, b"xtool") {
        reasons |= REASON_PROPRIETARY_XTOOL;
    }
    if contains_ascii_ci(name_bytes, b"konnwei") {
        reasons |= REASON_KONNWEI_DROP_RISK;
    }
    if contains_ascii_ci(ati_banner, b"v2.1") && (!supports_cra || !supports_fcsh) {
        reasons |= REASON_FAKE_V21_BROKEN_FC;
    }
    if endpoint.link_kind == LinkKind::WifiTcp {
        reasons |= REASON_WIFI_MOBILE_DATA_WARN;
    }

    let is_reference = is_stn
        || contains_ascii_ci(name_bytes, b"obdlink")
        || contains_ascii_ci(name_bytes, b"vlinker")
        || contains_ascii_ci(name_bytes, b"veepeak");

    let high_risk_bits = REASON_MAC_11_22_33
        | REASON_MAC_00_00_00
        | REASON_PROPRIETARY_XTOOL
        | REASON_FAKE_V21_BROKEN_FC;

    let risk = if (reasons & high_risk_bits) != 0 {
        AdapterRiskLevel::HighRiskBadAdapter
    } else if (reasons & (REASON_NAME_MINI | REASON_KONNWEI_DROP_RISK)) != 0 {
        AdapterRiskLevel::SuspectClone
    } else if is_reference && reasons == 0 {
        AdapterRiskLevel::CertifiedReference
    } else {
        AdapterRiskLevel::StandardCompatible
    };

    BadAdapterReport {
        risk,
        reasons_mask: reasons,
    }
}

/// Guards Action PIDs / Coding / ECU writes against bad adapters and low 12V battery voltage (Whitepaper §8.2).
pub fn check_action_pid_safety(
    risk: AdapterRiskLevel,
    battery_volts: Option<f32>,
) -> Result<(), ProtocolError> {
    if risk == AdapterRiskLevel::HighRiskBadAdapter {
        return Err(ProtocolError::UnsafeAdapterForAction);
    }
    if let Some(v) = battery_volts {
        if v < 11.8 {
            return Err(ProtocolError::LowBatteryForAction);
        }
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn flags_bad_clone_mac_and_broken_v21() {
        let ep = AdapterEndpointInfo {
            name: "OBDII Mini v2.1",
            mac_address: Some([0x11, 0x22, 0x33, 0x44, 0x55, 0x66]),
            link_kind: LinkKind::BluetoothClassic,
        };
        let rep = assess_adapter(&ep, b"ELM327 v2.1", false, false, false);
        assert_eq!(rep.risk, AdapterRiskLevel::HighRiskBadAdapter);
        assert_ne!(rep.reasons_mask & REASON_MAC_11_22_33, 0);
        assert_ne!(rep.reasons_mask & REASON_NAME_MINI, 0);
        assert_ne!(rep.reasons_mask & REASON_FAKE_V21_BROKEN_FC, 0);
        assert_eq!(
            check_action_pid_safety(rep.risk, Some(12.6)),
            Err(ProtocolError::UnsafeAdapterForAction)
        );
    }

    #[test]
    fn recognizes_reference_stn_adapter_and_blocks_low_voltage() {
        let ep = AdapterEndpointInfo {
            name: "OBDLink MX+",
            mac_address: Some([0x00, 0x04, 0x3E, 0x11, 0x22, 0x33]),
            link_kind: LinkKind::BluetoothMfi,
        };
        let rep = assess_adapter(&ep, b"ELM327 v1.4b", true, true, true);
        assert_eq!(rep.risk, AdapterRiskLevel::CertifiedReference);
        assert!(check_action_pid_safety(rep.risk, Some(12.4)).is_ok());
        assert_eq!(
            check_action_pid_safety(rep.risk, Some(11.3)),
            Err(ProtocolError::LowBatteryForAction)
        );
    }
}
