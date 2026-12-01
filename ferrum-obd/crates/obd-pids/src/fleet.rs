use crate::profile::{ActionPidSpec, EcuProfile, ProfileCommand, ProfileSignal};
use crate::sae::{SupportedPidsBitmap, Unit};
use obd_math::virtual_sensors::EngineSpec;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum VehicleFamilyId {
    RenaultDaciaK7mKline,
    RenaultDaciaD4dHybrid,
    RenaultDaciaB4dH4mCan,
    VagKlineMe75Iaw,
    VagMqbUds,
    StellantisFiatCan29And11,
    StellantisPsaCanKwpUds,
    GmChevyMultecGmlan,
    FordPwmAndCan,
    ToyotaIsoAndCan,
    HondaCan29Pgmfi,
    HyundaiKiaCanUds,
    NissanConsultCan,
    EvBmsUniversalUds,
    GenericObd2Auto,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum MafStrategy {
    PhysicalMafPid10,
    VirtualSpeedDensityMapIat,
    LoadOnlyFallback,
}

/// Automatically picks physical MAF (`01 10`) or Speed-Density (`MAP 01 0B` + `RPM 01 0C`),
/// enabling zero-config consumption telemetry for `K7M`, `D4D`, `B4D`, Fiat Fire/Firefly, GM Multec, and Honda.
pub fn select_maf_strategy(supported: &SupportedPidsBitmap) -> MafStrategy {
    if supported.is_supported(0x10) {
        MafStrategy::PhysicalMafPid10
    } else if supported.is_supported(0x0B) && supported.is_supported(0x0C) {
        MafStrategy::VirtualSpeedDensityMapIat
    } else {
        MafStrategy::LoadOnlyFallback
    }
}

#[derive(Debug, Clone, Copy)]
pub struct FleetSpec {
    pub id: VehicleFamilyId,
    pub slug: &'static str,
    pub display_name: &'static str,
    pub supported_engines: &'static str,
    /// Ordered ELM327 `ATSP` protocol codes to probe (`5` = KWP Fast, `4` = KWP 5-baud, `6` = CAN 11b 500k, `7` = CAN 29b 500k, etc.)
    pub protocol_order: &'static [u8],
    /// Optional K-Line target `(3-byte ATSH header, 5-baud init addr, ATWM wakeup bytes)`
    pub kline_target: Option<([u8; 3], u8, &'static [u8])>,
    pub default_tx_header: u32,
    pub default_rx_filter: Option<u32>,
    pub engine_spec: EngineSpec,
}

pub static FLEET_CATALOG: &[FleetSpec] = &[
    FleetSpec {
        id: VehicleFamilyId::RenaultDaciaK7mKline,
        slug: "renault-k7m",
        display_name: "Dacia/Renault 1.6 8V K7M (Sirius 32 / EMS3132 / Valeo V42)",
        supported_engines: "K7M 1.6 8V / K7J 1.4 8V (Logan I, Sandero I, Clio II, Kangoo, Symbol)",
        protocol_order: &[5, 4, 6],
        kline_target: Some(([0x81, 0x7A, 0xF1], 0x7A, &[0x81, 0x7A, 0xF1, 0x3E])),
        default_tx_header: 0x7E0,
        default_rx_filter: Some(0x7E8),
        engine_spec: EngineSpec {
            displacement_l: 1.598,
            volumetric_efficiency: 0.84,
            is_flex_fuel: true,
            baseline_ethanol_fraction: 0.27,
        },
    },
    FleetSpec {
        id: VehicleFamilyId::RenaultDaciaD4dHybrid,
        slug: "renault-d4d",
        display_name: "Dacia/Renault 1.0 16V D4D (EMS3134 / S3000 / Valeo V40-V42)",
        supported_engines: "D4D 1.0 16V / D4F 1.2 16V (Logan, Sandero, Clio, Twingo, March 1.0 16V)",
        protocol_order: &[5, 6, 4],
        kline_target: Some(([0x81, 0x7A, 0xF1], 0x7A, &[0x81, 0x7A, 0xF1, 0x3E])),
        default_tx_header: 0x7E0,
        default_rx_filter: Some(0x7E8),
        engine_spec: EngineSpec {
            displacement_l: 0.999,
            volumetric_efficiency: 0.87,
            is_flex_fuel: true,
            baseline_ethanol_fraction: 0.27,
        },
    },
    FleetSpec {
        id: VehicleFamilyId::RenaultDaciaB4dH4mCan,
        slug: "renault-b4d",
        display_name: "Dacia/Renault B4D 1.0 SCe / H4M 1.6 SCe / K4M / H5H (CAN)",
        supported_engines: "B4D 1.0 12V, H4M 1.6 16V, K4M, H5H 1.3 TCe (EMS3120/3125/3155)",
        protocol_order: &[6, 7],
        kline_target: None,
        default_tx_header: 0x7E0,
        default_rx_filter: Some(0x7E8),
        engine_spec: EngineSpec {
            displacement_l: 0.999,
            volumetric_efficiency: 0.88,
            is_flex_fuel: true,
            baseline_ethanol_fraction: 0.27,
        },
    },
    FleetSpec {
        id: VehicleFamilyId::VagKlineMe75Iaw,
        slug: "vag-kline",
        display_name: "VW/Audi/Seat K-Line (Bosch ME7.5 / Marelli IAW 4BV/4GV)",
        supported_engines: "EA111 1.0/1.6 VHT, AP 1.6/1.8/2.0, 1.8T 20V (Gol G4/G5, Fox, Golf IV)",
        protocol_order: &[5, 3, 6],
        kline_target: Some(([0x81, 0x10, 0xF1], 0x01, &[0x81, 0x10, 0xF1, 0x3E])),
        default_tx_header: 0x7E0,
        default_rx_filter: Some(0x7E8),
        engine_spec: EngineSpec {
            displacement_l: 1.598,
            volumetric_efficiency: 0.85,
            is_flex_fuel: true,
            baseline_ethanol_fraction: 0.27,
        },
    },
    FleetSpec {
        id: VehicleFamilyId::VagMqbUds,
        slug: "vag-uds",
        display_name: "VW/Audi/Skoda/Seat MQB & PQ26 UDS (MED17 / MG1 / Simos)",
        supported_engines: "EA211 1.0/1.4 TSI, 1.6 MSI, EA888 2.0 TSI (Polo, Virtus, T-Cross, Golf VII)",
        protocol_order: &[6],
        kline_target: None,
        default_tx_header: 0x7E0,
        default_rx_filter: Some(0x7E8),
        engine_spec: EngineSpec {
            displacement_l: 1.395,
            volumetric_efficiency: 0.92,
            is_flex_fuel: true,
            baseline_ethanol_fraction: 0.27,
        },
    },
    FleetSpec {
        id: VehicleFamilyId::StellantisFiatCan29And11,
        slug: "fiat-stellantis",
        display_name: "Fiat/Jeep/Ram Stellantis (Marelli IAW 7GF/10GF / Multiair CAN 29b/11b)",
        supported_engines: "Fire Evo 1.0/1.4, Firefly 1.0/1.3, E.torQ 1.8, T200/T270 Turbo",
        protocol_order: &[7, 6, 5],
        kline_target: None,
        default_tx_header: 0x18DA10F1,
        default_rx_filter: Some(0x18DAF110),
        engine_spec: EngineSpec {
            displacement_l: 1.332,
            volumetric_efficiency: 0.86,
            is_flex_fuel: true,
            baseline_ethanol_fraction: 0.27,
        },
    },
    FleetSpec {
        id: VehicleFamilyId::StellantisPsaCanKwpUds,
        slug: "psa",
        display_name: "Peugeot/Citroen PSA (Bosch ME7.4.9 / MED17.4 / Valeo)",
        supported_engines: "TU3JP 1.4, TU5JP4/EC5 1.6 16V, PureTech 1.2, THP 1.6 (208, C3, C4)",
        protocol_order: &[6, 5],
        kline_target: None,
        default_tx_header: 0x7E0,
        default_rx_filter: Some(0x7E8),
        engine_spec: EngineSpec {
            displacement_l: 1.587,
            volumetric_efficiency: 0.86,
            is_flex_fuel: true,
            baseline_ethanol_fraction: 0.27,
        },
    },
    FleetSpec {
        id: VehicleFamilyId::GmChevyMultecGmlan,
        slug: "gm",
        display_name: "GM/Chevrolet GMLAN & K-Line (Multec H / ACDelco E83/E78 / Sirius D42)",
        supported_engines: "Família I 1.0/1.4/1.8 SPE/4, CSS Prime 1.0/1.2 Turbo (Onix, Corsa, Cruze)",
        protocol_order: &[6, 5, 2],
        kline_target: None,
        default_tx_header: 0x7E0,
        default_rx_filter: Some(0x7E8),
        engine_spec: EngineSpec {
            displacement_l: 1.389,
            volumetric_efficiency: 0.85,
            is_flex_fuel: true,
            baseline_ethanol_fraction: 0.27,
        },
    },
    FleetSpec {
        id: VehicleFamilyId::FordPwmAndCan,
        slug: "ford",
        display_name: "Ford J1850 PWM & CAN Mode 22 (Zetec Rocam / Sigma / Dragon / EcoBoost)",
        supported_engines: "Zetec Rocam 1.0/1.6, Sigma 1.6, Dragon 1.5, EcoBoost (Ka, Fiesta, Focus)",
        protocol_order: &[6, 1],
        kline_target: None,
        default_tx_header: 0x7E0,
        default_rx_filter: Some(0x7E8),
        engine_spec: EngineSpec {
            displacement_l: 1.497,
            volumetric_efficiency: 0.86,
            is_flex_fuel: true,
            baseline_ethanol_fraction: 0.27,
        },
    },
    FleetSpec {
        id: VehicleFamilyId::ToyotaIsoAndCan,
        slug: "toyota",
        display_name: "Toyota/Lexus (ISO 9141-2 & CAN Mode 21/22 — Corolla, Etios, Yaris, Hilux)",
        supported_engines: "1ZR/2ZR 1.8/2.0, 2NR-FE 1.3/1.5, 1GD-FTV 2.8 Diesel",
        protocol_order: &[6, 3],
        kline_target: None,
        default_tx_header: 0x7E0,
        default_rx_filter: Some(0x7E8),
        engine_spec: EngineSpec {
            displacement_l: 1.798,
            volumetric_efficiency: 0.89,
            is_flex_fuel: true,
            baseline_ethanol_fraction: 0.27,
        },
    },
    FleetSpec {
        id: VehicleFamilyId::HondaCan29Pgmfi,
        slug: "honda-29bit",
        display_name: "Honda PGM-FI CAN 29-bit & ISO (Civic, Fit, City, HR-V)",
        supported_engines: "L15A/L15B 1.5 i-VTEC, R18A 1.8, 1.5 Turbo EarthDreams",
        protocol_order: &[7, 6, 3],
        kline_target: None,
        default_tx_header: 0x18DA10F1,
        default_rx_filter: Some(0x18DAF110),
        engine_spec: EngineSpec {
            displacement_l: 1.497,
            volumetric_efficiency: 0.89,
            is_flex_fuel: true,
            baseline_ethanol_fraction: 0.27,
        },
    },
    FleetSpec {
        id: VehicleFamilyId::HyundaiKiaCanUds,
        slug: "hyundai-kia",
        display_name: "Hyundai/Kia Kefico & Bosch MEG17 (HB20, Creta, i30, Sportage)",
        supported_engines: "Kappa 1.0/1.0 TGDI, Gamma 1.6, Nu 2.0",
        protocol_order: &[6, 5],
        kline_target: None,
        default_tx_header: 0x7E0,
        default_rx_filter: Some(0x7E8),
        engine_spec: EngineSpec {
            displacement_l: 1.591,
            volumetric_efficiency: 0.88,
            is_flex_fuel: true,
            baseline_ethanol_fraction: 0.27,
        },
    },
    FleetSpec {
        id: VehicleFamilyId::NissanConsultCan,
        slug: "nissan",
        display_name: "Nissan Consult-III+ CAN & Aliança Renault (March, Versa, Kicks, Sentra)",
        supported_engines: "D4D 1.0 16V, HR10DE 1.0 12V, HR16DE 1.6, MR20DE 2.0",
        protocol_order: &[6, 5],
        kline_target: None,
        default_tx_header: 0x7E0,
        default_rx_filter: Some(0x7E8),
        engine_spec: EngineSpec {
            displacement_l: 1.598,
            volumetric_efficiency: 0.87,
            is_flex_fuel: true,
            baseline_ethanol_fraction: 0.27,
        },
    },
    FleetSpec {
        id: VehicleFamilyId::EvBmsUniversalUds,
        slug: "ev-bms",
        display_name: "EV/PHEV BMS Forense (VW MEB, Hyundai E-GMP, BYD, Renault E-Tech)",
        supported_engines: "BEV / PHEV High-Voltage Battery Management Systems (SoH, Cell Delta mV)",
        protocol_order: &[6, 7],
        kline_target: None,
        default_tx_header: 0x7E4,
        default_rx_filter: Some(0x7EC),
        engine_spec: EngineSpec {
            displacement_l: 0.0,
            volumetric_efficiency: 0.0,
            is_flex_fuel: false,
            baseline_ethanol_fraction: 0.0,
        },
    },
    FleetSpec {
        id: VehicleFamilyId::GenericObd2Auto,
        slug: "generic-auto",
        display_name: "Universal OBD-II / EOBD / OBDBr (Auto-Negociação 1996–2026+)",
        supported_engines: "Qualquer veículo compatível com SAE J1979 / ISO 15765 / KWP2000 / ISO 9141 / J1850",
        protocol_order: &[6, 7, 5, 3, 4, 1, 2, 8, 9],
        kline_target: None,
        default_tx_header: 0x7DF,
        default_rx_filter: None,
        engine_spec: EngineSpec {
            displacement_l: 1.6,
            volumetric_efficiency: 0.85,
            is_flex_fuel: true,
            baseline_ethanol_fraction: 0.27,
        },
    },
];

pub fn find_family_by_id(id: VehicleFamilyId) -> &'static FleetSpec {
    FLEET_CATALOG
        .iter()
        .find(|f| f.id == id)
        .unwrap_or(&FLEET_CATALOG[FLEET_CATALOG.len() - 1])
}

/// Resolves a vehicle family by canonical slug or common user alias (`k7m`, `d4d`, `sandero-k7m`, etc.).
pub fn find_family_by_slug(slug: &str) -> Option<&'static FleetSpec> {
    let s = slug.trim().to_ascii_lowercase();
    if let Some(exact) = FLEET_CATALOG.iter().find(|f| f.slug == s) {
        return Some(exact);
    }
    match s.as_str() {
        "k7m" | "sandero-k7m" | "logan-k7m" | "sirius32" | "ems3132" => {
            Some(find_family_by_id(VehicleFamilyId::RenaultDaciaK7mKline))
        }
        "d4d" | "logan-d4d" | "clio-d4d" | "sandero-d4d" | "ems3134" => {
            Some(find_family_by_id(VehicleFamilyId::RenaultDaciaD4dHybrid))
        }
        "b4d" | "h4m" | "sce" | "ems3120" => {
            Some(find_family_by_id(VehicleFamilyId::RenaultDaciaB4dH4mCan))
        }
        "vw" | "vag" | "mqb" => Some(find_family_by_id(VehicleFamilyId::VagMqbUds)),
        "fiat" | "jeep" | "stellantis" => {
            Some(find_family_by_id(VehicleFamilyId::StellantisFiatCan29And11))
        }
        "peugeot" | "citroen" => Some(find_family_by_id(VehicleFamilyId::StellantisPsaCanKwpUds)),
        "chevrolet" | "multec" => Some(find_family_by_id(VehicleFamilyId::GmChevyMultecGmlan)),
        "honda" => Some(find_family_by_id(VehicleFamilyId::HondaCan29Pgmfi)),
        "hyundai" | "kia" => Some(find_family_by_id(VehicleFamilyId::HyundaiKiaCanUds)),
        "ev" | "bms" => Some(find_family_by_id(VehicleFamilyId::EvBmsUniversalUds)),
        "auto" | "obd2" => Some(find_family_by_id(VehicleFamilyId::GenericObd2Auto)),
        _ => None,
    }
}

/// Auto-detects the vehicle family from a 17-character VIN (WMI + optional engine hint such as `"K7M"` or `"D4D"`).
pub fn match_family_by_vin(vin: &str, engine_hint: Option<&str>) -> &'static FleetSpec {
    let v = vin.trim().to_ascii_uppercase();
    let wmi = v.get(0..3).unwrap_or("");
    let hint = engine_hint.unwrap_or("").to_ascii_uppercase();

    // Renault / Dacia WMIs: 93Y (Brazil), UU1 (Romania/Dacia), VF1 (France), 8A1 (Argentina)
    if matches!(wmi, "93Y" | "UU1" | "VF1" | "8A1") {
        if hint.contains("K7M") || hint.contains("1.6 8V") || hint.contains("EMS3132") {
            return find_family_by_id(VehicleFamilyId::RenaultDaciaK7mKline);
        }
        if hint.contains("D4D") || hint.contains("1.0 16V") || hint.contains("EMS3134") {
            return find_family_by_id(VehicleFamilyId::RenaultDaciaD4dHybrid);
        }
        // VIN year char (position 10, index 9): '7','8','9','A','B','C','D','E','F','G' -> 2007-2016 Gen I/II transition
        let yr = v.as_bytes().get(9).copied().unwrap_or(b'H');
        if matches!(yr, b'1'..=b'9' | b'A'..=b'F') {
            return find_family_by_id(VehicleFamilyId::RenaultDaciaK7mKline);
        }
        return find_family_by_id(VehicleFamilyId::RenaultDaciaB4dH4mCan);
    }

    if matches!(wmi, "9BW" | "WVW" | "WAU" | "VSS" | "TMB" | "3VW") {
        let yr = v.as_bytes().get(9).copied().unwrap_or(b'H');
        if matches!(yr, b'1'..=b'9' | b'A'..=b'C') {
            return find_family_by_id(VehicleFamilyId::VagKlineMe75Iaw);
        }
        return find_family_by_id(VehicleFamilyId::VagMqbUds);
    }

    if matches!(wmi, "9BD" | "ZFA" | "988" | "1C4" | "3C4") {
        return find_family_by_id(VehicleFamilyId::StellantisFiatCan29And11);
    }
    if matches!(wmi, "936" | "935" | "VF3" | "VF7" | "8AD" | "8BC") {
        return find_family_by_id(VehicleFamilyId::StellantisPsaCanKwpUds);
    }
    if matches!(wmi, "9BG" | "1G1" | "KL1" | "8AG") {
        return find_family_by_id(VehicleFamilyId::GmChevyMultecGmlan);
    }
    if matches!(wmi, "9BF" | "1FA" | "1FT" | "WF0" | "3FA") {
        return find_family_by_id(VehicleFamilyId::FordPwmAndCan);
    }
    if matches!(wmi, "9BR" | "JTD" | "JT2" | "8AJ") {
        return find_family_by_id(VehicleFamilyId::ToyotaIsoAndCan);
    }
    if matches!(wmi, "93H" | "JHM" | "1HG" | "2HG") {
        return find_family_by_id(VehicleFamilyId::HondaCan29Pgmfi);
    }
    if matches!(wmi, "9BH" | "KMH" | "KNA" | "5NP") {
        return find_family_by_id(VehicleFamilyId::HyundaiKiaCanUds);
    }
    if matches!(wmi, "94D" | "JN1" | "3N1") {
        return find_family_by_id(VehicleFamilyId::NissanConsultCan);
    }
    if matches!(wmi, "LGX" | "LC0") || hint.contains("BEV") || hint.contains("EV") {
        return find_family_by_id(VehicleFamilyId::EvBmsUniversalUds);
    }

    find_family_by_id(VehicleFamilyId::GenericObd2Auto)
}

/// Builds a full `rkyv`-compilable `EcuProfile` for any supported family, with dedicated
/// `KWP2000 Mode 0x21` multi-signal OEM blocks for Dacia/Renault `K7M` and `D4D`.
pub fn build_family_ecu_profile(id: VehicleFamilyId) -> EcuProfile {
    let spec = find_family_by_id(id);
    match id {
        VehicleFamilyId::RenaultDaciaK7mKline | VehicleFamilyId::RenaultDaciaD4dHybrid => {
            let model_name = if id == VehicleFamilyId::RenaultDaciaK7mKline {
                "Logan / Sandero / Clio 1.6 8V K7M (EMS3132 / Sirius 32)"
            } else {
                "Logan / Sandero / Clio / March 1.0 16V D4D (EMS3134 / S3000 / V42)"
            };
            EcuProfile {
                oem: "Dacia/Renault".into(),
                model: model_name.into(),
                protocol: "KWP2000_FAST_ATSP5".into(),
                init_commands: vec![
                    "ATSP5".into(),
                    "ATSH817AF1".into(),
                    "ATIIA7A".into(),
                    "ATWM817AF13E".into(),
                    "81".into(),
                    "10C0".into(),
                ],
                keepalive_ms: 2000,
                commands: vec![
                    // Mode 21 A0 co-harvesting 5 OEM signals in 1 KWP2000 transaction
                    ProfileCommand {
                        tx_header: 0x817AF1,
                        rx_filter: None,
                        pdu: vec![0x21, 0xA0],
                        expected_frames: Some(1),
                        tier: 0,
                        interval_ms: 80,
                        start_diag_cmds: String::new(),
                        stop_diag_cmds: String::new(),
                        signals: vec![
                            ProfileSignal {
                                sensor_id: 0x000C,
                                name: "K7M/D4D OEM Engine RPM".into(),
                                bit_offset: 0,
                                bit_len: 16,
                                signed: false,
                                scale: 0.25,
                                offset: 0.0,
                                min: 0.0,
                                max: 8500.0,
                                unit_code: Unit::Rpm as u8,
                            },
                            ProfileSignal {
                                sensor_id: 0x000B,
                                name: "K7M/D4D OEM Intake MAP".into(),
                                bit_offset: 16,
                                bit_len: 8,
                                signed: false,
                                scale: 1.0,
                                offset: 0.0,
                                min: 0.0,
                                max: 255.0,
                                unit_code: Unit::KiloPascal as u8,
                            },
                            ProfileSignal {
                                sensor_id: 0x0005,
                                name: "K7M/D4D OEM Coolant Temp".into(),
                                bit_offset: 24,
                                bit_len: 8,
                                signed: false,
                                scale: 1.0,
                                offset: -40.0,
                                min: -40.0,
                                max: 150.0,
                                unit_code: Unit::Celsius as u8,
                            },
                            ProfileSignal {
                                sensor_id: 0x0120,
                                name: "K7M/D4D Injection Time (ms)".into(),
                                bit_offset: 32,
                                bit_len: 16,
                                signed: false,
                                scale: 0.01,
                                offset: 0.0,
                                min: 0.0,
                                max: 60.0,
                                unit_code: Unit::Ratio as u8,
                            },
                            ProfileSignal {
                                sensor_id: 0x000E,
                                name: "K7M/D4D Ignition Advance".into(),
                                bit_offset: 48,
                                bit_len: 8,
                                signed: false,
                                scale: 0.5,
                                offset: -64.0,
                                min: -30.0,
                                max: 60.0,
                                unit_code: Unit::Degrees as u8,
                            },
                        ],
                    },
                ],
                actions: vec![ActionPidSpec {
                    name: "Reset Renault Fuel/Idle Adaptives (31 A2 00)".into(),
                    tx_header: 0x817AF1,
                    rx_filter: None,
                    pdu: vec![0x31, 0xA2, 0x00],
                    requires_extended_session: true,
                }],
            }
        }
        _ => EcuProfile {
            oem: spec.slug.into(),
            model: spec.display_name.into(),
            protocol: format!("ATSP{}", spec.protocol_order[0]),
            init_commands: vec![format!("ATSP{}", spec.protocol_order[0])],
            keepalive_ms: 2000,
            commands: vec![ProfileCommand {
                tx_header: spec.default_tx_header,
                rx_filter: spec.default_rx_filter,
                pdu: vec![0x01, 0x0C],
                expected_frames: Some(1),
                tier: 0,
                interval_ms: 50,
                start_diag_cmds: String::new(),
                stop_diag_cmds: String::new(),
                signals: vec![ProfileSignal {
                    sensor_id: 0x000C,
                    name: "Engine RPM".into(),
                    bit_offset: 0,
                    bit_len: 16,
                    signed: false,
                    scale: 0.25,
                    offset: 0.0,
                    min: 0.0,
                    max: 9000.0,
                    unit_code: Unit::Rpm as u8,
                }],
            }],
            actions: Vec::new(),
        },
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::profile::{access_archived_profile, compile_profile_to_bytes, eval_archived_signal};

    #[test]
    fn fleet_catalog_has_all_15_families_and_matches_vins() {
        assert_eq!(FLEET_CATALOG.len(), 15);
        assert_eq!(
            match_family_by_vin("93YBSR7RHCJ923018", Some("K7M")).id,
            VehicleFamilyId::RenaultDaciaK7mKline
        );
        assert_eq!(
            match_family_by_vin("93YBSR7RHCJ923018", Some("D4D")).id,
            VehicleFamilyId::RenaultDaciaD4dHybrid
        );
        assert_eq!(
            match_family_by_vin("93YBSR7RHCJ923018", None).id,
            VehicleFamilyId::RenaultDaciaK7mKline
        );
        assert_eq!(
            match_family_by_vin("93Y4SRD64KJ123456", None).id,
            VehicleFamilyId::RenaultDaciaB4dH4mCan
        );
        assert_eq!(
            match_family_by_vin("9BWAB45U0GP123456", None).id,
            VehicleFamilyId::VagMqbUds
        );
        assert_eq!(
            match_family_by_vin("9BD195A4ZF0123456", None).id,
            VehicleFamilyId::StellantisFiatCan29And11
        );
        assert_eq!(
            match_family_by_vin("93HGM6650GZ123456", None).id,
            VehicleFamilyId::HondaCan29Pgmfi
        );
    }

    #[test]
    fn k7m_and_d4d_rkyv_profiles_decode_kwp2000_mode21_block() {
        let prof = build_family_ecu_profile(VehicleFamilyId::RenaultDaciaK7mKline);
        let bytes = compile_profile_to_bytes(&prof).unwrap();
        let archived = access_archived_profile(&bytes).unwrap();
        let cmd = &archived.commands[0];
        // SDU payload after `61 A0`: RPM=0x0D48 (3400*0.25=850), MAP=0x24 (36kPa), ECT=0x81 (129-40=89C), Inj=0x0154 (340*0.01=3.40ms), Adv=0x9C (156*0.5-64=14.0 deg)
        let payload = [0x0D, 0x48, 0x24, 0x81, 0x01, 0x54, 0x9C];
        let rpm = eval_archived_signal::<16>(&cmd.signals[0], &payload, None).unwrap();
        let map = eval_archived_signal::<16>(&cmd.signals[1], &payload, None).unwrap();
        let ect = eval_archived_signal::<16>(&cmd.signals[2], &payload, None).unwrap();
        let inj = eval_archived_signal::<16>(&cmd.signals[3], &payload, None).unwrap();
        let adv = eval_archived_signal::<16>(&cmd.signals[4], &payload, None).unwrap();
        assert!((rpm - 850.0).abs() < 0.01);
        assert!((map - 36.0).abs() < 0.01);
        assert!((ect - 89.0).abs() < 0.01);
        assert!((inj - 3.40).abs() < 0.01);
        assert!((adv - 14.0).abs() < 0.01);
    }

    #[test]
    fn selects_virtual_maf_when_pid_0110_absent() {
        let mut bm = SupportedPidsBitmap::default();
        // 01 0B (MAP) + 01 0C (RPM) supported, 01 10 (MAF) absent
        bm.update_block(0x00, &[0x00, 0x30, 0x00, 0x00]);
        assert_eq!(select_maf_strategy(&bm), MafStrategy::VirtualSpeedDensityMapIat);
        bm.update_block(0x00, &[0x00, 0x31, 0x00, 0x00]);
        assert_eq!(select_maf_strategy(&bm), MafStrategy::PhysicalMafPid10);
    }
}
