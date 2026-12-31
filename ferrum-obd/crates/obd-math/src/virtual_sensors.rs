/// Well-known `SensorId` constants shared across `obd-pids`, `obd-math`, and `obd-telemetry`.
pub mod sensor_id {
    pub const ENGINE_LOAD_PCT: u16 = 0x0004;
    pub const COOLANT_TEMP_C: u16 = 0x0005;
    pub const STFT1_PCT: u16 = 0x0006;
    pub const LTFT1_PCT: u16 = 0x0007;
    pub const MAP_KPA: u16 = 0x000B;
    pub const RPM: u16 = 0x000C;
    pub const VSS_KMH: u16 = 0x000D;
    pub const TIMING_ADV_DEG: u16 = 0x000E;
    pub const IAT_C: u16 = 0x000F;
    pub const MAF_GPS: u16 = 0x0010;
    pub const TPS_PCT: u16 = 0x0011;
    pub const FUEL_LEVEL_PCT: u16 = 0x002F;
    pub const CONTROL_MODULE_V: u16 = 0x0042;
    pub const AMBIENT_TEMP_C: u16 = 0x0046;
    pub const ETHANOL_PCT: u16 = 0x0052;

    // Virtual / Computed Sensors (0x0100+)
    pub const VIRTUAL_MAF_GPS: u16 = 0x0100;
    pub const VIRTUAL_ETHANOL_PCT: u16 = 0x0101;
    pub const VIRTUAL_FUEL_LPH: u16 = 0x0102;
    pub const VIRTUAL_INSTANT_KML: u16 = 0x0103;
    pub const EV_BMS_SOH_PCT: u16 = 0x0200;
    pub const EV_BMS_CELL_DELTA_MV: u16 = 0x0201;
}

#[derive(Debug, Clone, Copy)]
pub struct EngineSpec {
    pub displacement_l: f32,
    pub volumetric_efficiency: f32,
    pub is_flex_fuel: bool,
    pub baseline_ethanol_fraction: f32,
}

impl Default for EngineSpec {
    fn default() -> Self {
        Self {
            displacement_l: 1.0,
            volumetric_efficiency: 0.85,
            is_flex_fuel: true,
            baseline_ethanol_fraction: 0.27, // Brazil E27 baseline
        }
    }
}

/// Speed-Density MAF estimation (g/s) for engines lacking a physical MAF sensor (Whitepaper §1.2.D).
pub fn calc_speed_density_maf_gps(
    rpm: f32,
    map_kpa: f32,
    iat_c: f32,
    displacement_l: f32,
    volumetric_efficiency: f32,
) -> f32 {
    if rpm <= 0.0 || map_kpa <= 0.0 || displacement_l <= 0.0 {
        return 0.0;
    }
    let temp_k = (iat_c + 273.15).max(200.0);
    const R_AIR: f32 = 287.05;
    let imap = rpm * map_kpa / temp_k;
    (imap / 120.0) * volumetric_efficiency * displacement_l * (1000.0 / R_AIR)
}

/// Infers ethanol fraction `E in [0.27, 1.0]` from Long Term Fuel Trim (LTFT) learning drift.
/// Positive LTFT indicates leaner baseline requiring more fuel (higher ethanol blend).
pub fn infer_flex_ethanol_fraction(
    ltft_pct: f32,
    baseline_e: f32,
    ect_c: f32,
    is_closed_loop: bool,
) -> f32 {
    if !is_closed_loop || ect_c < 70.0 {
        return baseline_e.clamp(0.0, 1.0);
    }
    // ~55% stoichiometry delta between E27 (13.16 AFR) and E100 (9.00 AFR)
    let estimated = baseline_e + (ltft_pct / 100.0) * 1.45;
    estimated.clamp(0.27, 1.0)
}

/// Reading-only ethanol fraction inference from LTFT + STFT in warm closed-loop operation.
/// Returns `None` when cold (`ect_c < 70.0`) or open-loop so callers can display `N/A` instead of a manual baseline.
pub fn infer_ethanol_from_trims(
    ltft_pct: f32,
    stft_pct: f32,
    ect_c: f32,
    is_closed_loop: bool,
) -> Option<f32> {
    if !is_closed_loop || ect_c < 70.0 {
        return None;
    }
    let trim_factor = (1.0 + ltft_pct / 100.0) * (1.0 + stft_pct / 100.0);
    let estimated = 0.27 + (trim_factor - 1.0) * 1.45;
    Some(estimated.clamp(0.0, 1.0))
}

#[inline]
pub fn afr_for_ethanol(ethanol_fraction: f32) -> f32 {
    let e = ethanol_fraction.clamp(0.0, 1.0);
    14.7 * (1.0 - e) + 9.0 * e
}

#[inline]
pub fn density_g_per_l(ethanol_fraction: f32) -> f32 {
    let e = ethanol_fraction.clamp(0.0, 1.0);
    737.0 * (1.0 - e) + 789.0 * e
}

/// Deceleration Fuel Cut-Off (DFCO) detection.
#[inline]
pub fn is_dfco_active(rpm: f32, tps_pct: f32, map_kpa: f32, ect_c: f32) -> bool {
    ect_c >= 55.0 && rpm > 1300.0 && tps_pct < 1.5 && map_kpa < 26.0
}

/// Instantaneous fuel consumption in Liters/hour (`L/h`) with Flex AFR and DFCO cut-off.
pub fn calc_fuel_rate_lph(
    maf_gps: f32,
    ethanol_fraction: f32,
    stft_pct: f32,
    ltft_pct: f32,
    dfco: bool,
) -> f32 {
    if dfco || maf_gps <= 0.0 {
        return 0.0;
    }
    let afr = afr_for_ethanol(ethanol_fraction);
    let rho = density_g_per_l(ethanol_fraction);
    let trim_factor = (1.0 + (stft_pct + ltft_pct) / 100.0).clamp(0.5, 1.8);
    ((maf_gps * 3600.0) / (afr * rho)) * trim_factor
}

/// Acceleration timer state machine for 0–100 km/h and 0–60 mph (Whitepaper §4.2).
#[derive(Debug, Clone, Copy, PartialEq)]
pub enum AccelState {
    Armed,
    Running { start_ms: u64, time_60mph_ms: Option<u64> },
    Finished { time_0_100_kmh_ms: u64, time_0_60_mph_ms: u64 },
}

pub struct AccelTimer {
    state: AccelState,
    prev_speed: f32,
    prev_ts_ms: u64,
}

impl Default for AccelTimer {
    fn default() -> Self {
        Self::new()
    }
}

impl AccelTimer {
    pub const fn new() -> Self {
        Self {
            state: AccelState::Armed,
            prev_speed: 0.0,
            prev_ts_ms: 0,
        }
    }

    pub fn state(&self) -> AccelState {
        self.state
    }

    pub fn reset(&mut self) {
        self.state = AccelState::Armed;
        self.prev_speed = 0.0;
        self.prev_ts_ms = 0;
    }

    fn interp_crossing_ms(t0: u64, v0: f32, t1: u64, v1: f32, target: f32) -> u64 {
        if v1 <= v0 {
            return t1;
        }
        let frac = ((target - v0) / (v1 - v0)).clamp(0.0, 1.0);
        t0 + ((t1.saturating_sub(t0) as f32) * frac) as u64
    }

    pub fn update(&mut self, speed_kmh: f32, ts_ms: u64) -> AccelState {
        match self.state {
            AccelState::Armed => {
                if self.prev_speed <= 1.0 && speed_kmh > 1.0 && self.prev_ts_ms > 0 {
                    let start_ms = Self::interp_crossing_ms(
                        self.prev_ts_ms,
                        self.prev_speed,
                        ts_ms,
                        speed_kmh,
                        1.0,
                    );
                    self.state = AccelState::Running {
                        start_ms,
                        time_60mph_ms: None,
                    };
                }
            }
            AccelState::Running {
                start_ms,
                mut time_60mph_ms,
            } => {
                if speed_kmh < 0.5 {
                    self.state = AccelState::Armed;
                } else {
                    const MPH60_KMH: f32 = 96.5606;
                    if time_60mph_ms.is_none() && speed_kmh >= MPH60_KMH {
                        let cross = Self::interp_crossing_ms(
                            self.prev_ts_ms,
                            self.prev_speed,
                            ts_ms,
                            speed_kmh,
                            MPH60_KMH,
                        );
                        time_60mph_ms = Some(cross.saturating_sub(start_ms));
                    }
                    if speed_kmh >= 100.0 {
                        let cross_100 = Self::interp_crossing_ms(
                            self.prev_ts_ms,
                            self.prev_speed,
                            ts_ms,
                            speed_kmh,
                            100.0,
                        );
                        let t_100 = cross_100.saturating_sub(start_ms);
                        let t_60 = time_60mph_ms.unwrap_or(t_100);
                        self.state = AccelState::Finished {
                            time_0_100_kmh_ms: t_100,
                            time_0_60_mph_ms: t_60,
                        };
                    } else {
                        self.state = AccelState::Running {
                            start_ms,
                            time_60mph_ms,
                        };
                    }
                }
            }
            AccelState::Finished { .. } => {}
        }

        self.prev_speed = speed_kmh;
        self.prev_ts_ms = ts_ms;
        self.state
    }
}

/// EV / PHEV BMS forensic analysis (Whitepaper §7.2: flags cell voltage delta > 50 mV).
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct BmsCellReport {
    pub min_cell_mv: u16,
    pub max_cell_mv: u16,
    pub delta_mv: u16,
    pub mean_mv: f32,
    pub red_flag_imbalance: bool,
}

pub fn analyze_bms_cells_mv(cells_mv: &[u16]) -> Option<BmsCellReport> {
    if cells_mv.is_empty() {
        return None;
    }
    let mut min_v = u16::MAX;
    let mut max_v = 0u16;
    let mut sum = 0u64;
    for &c in cells_mv {
        if c < min_v {
            min_v = c;
        }
        if c > max_v {
            max_v = c;
        }
        sum += u64::from(c);
    }
    let delta = max_v.saturating_sub(min_v);
    Some(BmsCellReport {
        min_cell_mv: min_v,
        max_cell_mv: max_v,
        delta_mv: delta,
        mean_mv: (sum as f32) / (cells_mv.len() as f32),
        red_flag_imbalance: delta > 50,
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn speed_density_and_dfco_behave_physically() {
        let maf = calc_speed_density_maf_gps(2500.0, 55.0, 30.0, 1.0, 0.85);
        assert!(maf > 4.0 && maf < 12.0);
        assert!(is_dfco_active(2400.0, 0.5, 19.0, 88.0));
        assert_eq!(calc_fuel_rate_lph(maf, 0.27, 0.0, 0.0, true), 0.0);
        let lph = calc_fuel_rate_lph(maf, 0.27, 2.0, 3.0, false);
        assert!(lph > 1.5 && lph < 5.0);
    }

    #[test]
    fn bms_flags_cell_imbalance_over_50mv() {
        let ok = analyze_bms_cells_mv(&[3720, 3735, 3718, 3740]).unwrap();
        assert!(!ok.red_flag_imbalance);
        assert_eq!(ok.delta_mv, 22);

        let bad = analyze_bms_cells_mv(&[3720, 3655, 3738]).unwrap();
        assert!(bad.red_flag_imbalance);
        assert_eq!(bad.delta_mv, 83);
    }

    #[test]
    fn accel_timer_interpolates_0_to_100() {
        let mut t = AccelTimer::new();
        t.update(0.0, 1000);
        t.update(51.0, 4000);
        let st = t.update(101.0, 8000);
        match st {
            AccelState::Finished { time_0_100_kmh_ms, time_0_60_mph_ms } => {
                assert!(time_0_100_kmh_ms > 6500 && time_0_100_kmh_ms < 8000);
                assert!(time_0_60_mph_ms < time_0_100_kmh_ms);
            }
            other => panic!("unexpected state: {other:?}"),
        }
    }
}
