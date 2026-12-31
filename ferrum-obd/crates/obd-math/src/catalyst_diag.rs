//! Guided active diagnostic state machine for Upstream/Downstream O2 Sensors (B1S1/B1S2),
//! Catalyst Efficiency (P0420 validation), and Mixture/Vacuum coherence (STFT, LTFT, MAP).
//!
//! Designed for maximum ELM327 sampling rate (minimal PID queue) and zero-allocation
//! streaming statistics using Welford's online algorithm.

use serde::{Deserialize, Serialize};

/// Incremental streaming mean, variance, min, and max using Welford's algorithm.
/// Zero heap allocations (`Copy`, stack-resident).
#[derive(Debug, Clone, Copy, Serialize, Deserialize)]
pub struct WelfordStats {
    pub count: u64,
    pub mean: f64,
    pub m2: f64,
    pub min: f32,
    pub max: f32,
}

impl Default for WelfordStats {
    fn default() -> Self {
        Self::new()
    }
}

impl WelfordStats {
    pub const fn new() -> Self {
        Self {
            count: 0,
            mean: 0.0,
            m2: 0.0,
            min: f32::INFINITY,
            max: f32::NEG_INFINITY,
        }
    }

    #[inline]
    pub fn push(&mut self, value: f32) {
        if !value.is_finite() {
            return;
        }
        self.count += 1;
        let x = value as f64;
        let delta = x - self.mean;
        self.mean += delta / (self.count as f64);
        let delta2 = x - self.mean;
        self.m2 += delta * delta2;
        if value < self.min {
            self.min = value;
        }
        if value > self.max {
            self.max = value;
        }
    }

    #[inline]
    pub fn mean_f32(&self) -> f32 {
        if self.count == 0 {
            0.0
        } else {
            self.mean as f32
        }
    }

    #[inline]
    pub fn std_dev(&self) -> f32 {
        if self.count < 2 {
            0.0
        } else {
            (self.m2 / ((self.count - 1) as f64)).max(0.0).sqrt() as f32
        }
    }

    #[inline]
    pub fn amplitude(&self) -> f32 {
        if self.count == 0 {
            0.0
        } else {
            (self.max - self.min).max(0.0)
        }
    }
}

/// Optimized Mode 01 polling scheduler minimizing ELM327 bus overhead.
#[derive(Debug, Clone, Copy, Default)]
pub struct ActiveDiagScheduler {
    pub cycle: u64,
    pub last_precheck_ms: u64,
}

impl ActiveDiagScheduler {
    pub const HIGH_FREQ_PIDS: &'static [u8] = &[0x0C, 0x14, 0x15];
    pub const MED_FREQ_PIDS: &'static [u8] = &[0x06, 0x07, 0x0B];
    pub const PRECHECK_PIDS: &'static [u8] = &[0x05, 0x0D, 0x03, 0x01];

    /// Returns whether medium-frequency PIDs (`STFT`, `LTFT`, `MAP`) should be polled this cycle.
    #[inline]
    pub fn should_poll_medium(&self) -> bool {
        self.cycle % 2 == 0
    }

    /// Returns whether pre-check PIDs (`ECT`, `Speed`, `FuelStatus`, `Readiness`) should be polled.
    #[inline]
    pub fn should_poll_precheck(&self, now_ms: u64) -> bool {
        self.cycle == 0 || now_ms.saturating_sub(self.last_precheck_ms) >= 5_000
    }

    #[inline]
    pub fn advance(&mut self, now_ms: u64, polled_precheck: bool) {
        self.cycle += 1;
        if polled_precheck {
            self.last_precheck_ms = now_ms;
        }
    }
}

// --- SAE J1979 Mode 01 Decoders ---

#[inline]
pub fn decode_rpm(a: u8, b: u8) -> f32 {
    ((u16::from(a) * 256 + u16::from(b)) as f32) / 4.0
}

#[inline]
pub fn decode_o2_volts(a: u8) -> f32 {
    (a as f32) / 200.0
}

#[inline]
pub fn decode_fuel_trim_pct(a: u8) -> f32 {
    (a as f32) / 1.28 - 100.0
}

#[inline]
pub fn decode_map_kpa(a: u8) -> f32 {
    a as f32
}

#[inline]
pub fn decode_ect_c(a: u8) -> f32 {
    (a as f32) - 40.0
}

#[inline]
pub fn decode_speed_kmh(a: u8) -> f32 {
    a as f32
}

/// Fuel System Status (`01 03`): `0x02` = Closed Loop.
#[inline]
pub fn decode_closed_loop(a: u8) -> bool {
    a == 0x02
}

/// Monitor Status (`01 01`): checks spark-ignition Catalyst monitor ready bit.
#[inline]
pub fn decode_catalyst_ready(c: u8, d: u8) -> bool {
    let supported = (c & 0x01) != 0;
    let incomplete = (d & 0x01) != 0;
    supported && !incomplete
}

#[derive(Debug, Clone, Copy, Default, Serialize, Deserialize)]
pub struct SensorSample {
    pub timestamp_ms: u64,
    pub rpm: Option<f32>,
    pub b1s1_v: Option<f32>,
    pub b1s2_v: Option<f32>,
    pub stft_pct: Option<f32>,
    pub ltft_pct: Option<f32>,
    pub map_kpa: Option<f32>,
    pub ect_c: Option<f32>,
    pub speed_kmh: Option<f32>,
    pub closed_loop: Option<bool>,
    pub catalyst_ready: Option<bool>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum TestStage {
    PreCheck,
    IdleBaseline,
    SteadyCruise2500,
    SnapThrottle,
    GenerateReport,
}

#[derive(Debug, Clone, Copy, Default, Serialize, Deserialize)]
pub struct StageMetrics {
    pub map_kpa: WelfordStats,
    pub stft_pct: WelfordStats,
    pub ltft_pct: WelfordStats,
    pub fuel_trim_sum_pct: WelfordStats,
    pub b1s1_v: WelfordStats,
    pub b1s2_v: WelfordStats,
    pub b1s1_crossings: u32,
    pub b1s1_cross_hz: f32,
    pub b1s1_avg_transition_ms: f32,
    pub osc_ratio: f32,
    pub snap_b1s1_max_v: f32,
    pub snap_b1s1_min_v: f32,
    pub snap_map_min_kpa: f32,
    pub snap_blips_detected: u32,
    pub valid_duration_ms: u64,
    pub discarded_samples: u32,
    pub timeout_samples: u32,
}

impl StageMetrics {
    fn new() -> Self {
        Self {
            snap_b1s1_max_v: f32::NEG_INFINITY,
            snap_b1s1_min_v: f32::INFINITY,
            snap_map_min_kpa: f32::INFINITY,
            ..Self::default()
        }
    }

    fn finalize(&mut self) {
        if self.valid_duration_ms > 0 {
            self.b1s1_cross_hz = (self.b1s1_crossings as f32) / (self.valid_duration_ms as f32 / 1000.0);
        }
        let s1_std = self.b1s1_v.std_dev();
        let s2_std = self.b1s2_v.std_dev();
        self.osc_ratio = if s1_std > 0.01 { s2_std / s1_std } else { 0.0 };
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum Severity {
    Ok,
    Warning,
    Critical,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct MetricCheck {
    pub parameter: String,
    pub measured: f32,
    pub severity: Severity,
    pub message: String,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum DiagnosticVerdict {
    HealthyCatalyst,
    FaultyUpstreamO2,
    InefficientCatalystP0420,
    VacuumLeakSuspected,
    MixtureOutOfRange,
    Inconclusive,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct DiagnosticReport {
    pub verdict: DiagnosticVerdict,
    pub summary: String,
    pub catalyst_verdict_invalidated: bool,
    pub catalyst_ready: Option<bool>,
    pub initial_dtcs: Vec<String>,
    pub idle: StageMetrics,
    pub cruise_2500: StageMetrics,
    pub snap_throttle: StageMetrics,
    pub checks: Vec<MetricCheck>,
}

impl DiagnosticReport {
    pub fn to_json(&self) -> Result<String, serde_json::Error> {
        serde_json::to_string_pretty(self)
    }

    pub fn to_csv(&self) -> String {
        let mut out = String::from("stage,metric,mean,min,max,std_dev,count\n");
        let stages = [
            ("idle", &self.idle),
            ("cruise_2500", &self.cruise_2500),
            ("snap_throttle", &self.snap_throttle),
        ];
        for (name, m) in stages {
            for (metric, st) in [
                ("map_kpa", &m.map_kpa),
                ("stft_pct", &m.stft_pct),
                ("ltft_pct", &m.ltft_pct),
                ("fuel_trim_sum_pct", &m.fuel_trim_sum_pct),
                ("b1s1_v", &m.b1s1_v),
                ("b1s2_v", &m.b1s2_v),
            ] {
                out.push_str(&format!(
                    "{name},{metric},{:.4},{:.4},{:.4},{:.4},{}\n",
                    st.mean_f32(),
                    if st.count > 0 { st.min } else { 0.0 },
                    if st.count > 0 { st.max } else { 0.0 },
                    st.std_dev(),
                    st.count
                ));
            }
        }
        out
    }
}

#[derive(Debug, Clone)]
pub struct StageUpdate {
    pub stage: TestStage,
    pub progress_pct: u8,
    pub paused: bool,
    pub instruction: &'static str,
    pub alert: Option<String>,
    pub report: Option<DiagnosticReport>,
}

pub struct CatalystDiagSession {
    stage: TestStage,
    last_ts_ms: Option<u64>,
    engine_warm_seen: bool,
    precheck_ok_ms: u64,
    rpm_out_of_range_ms: u64,
    paused: bool,
    last_alert: Option<String>,
    catalyst_ready: Option<bool>,
    initial_dtcs: Vec<String>,
    idle: StageMetrics,
    cruise: StageMetrics,
    snap: StageMetrics,
    last_stft: Option<f32>,
    last_ltft: Option<f32>,
    // B1S1 crossing tracking at 0.45 V
    prev_b1s1_high: Option<bool>,
    last_cross_ts_ms: Option<u64>,
    transition_sum_ms: u64,
    transition_count: u32,
    // Snap throttle blip tracking
    blip_armed: bool,
}

impl Default for CatalystDiagSession {
    fn default() -> Self {
        Self::new(Vec::new())
    }
}

impl CatalystDiagSession {
    const PRECHECK_HOLD_MS: u64 = 3_000;
    const IDLE_DURATION_MS: u64 = 60_000;
    const CRUISE_DURATION_MS: u64 = 60_000;
    const SNAP_DURATION_MS: u64 = 15_000;
    const RPM_PAUSE_GRACE_MS: u64 = 2_000;
    const B1S1_THRESHOLD_V: f32 = 0.45;

    pub fn new(initial_dtcs: Vec<String>) -> Self {
        Self {
            stage: TestStage::PreCheck,
            last_ts_ms: None,
            engine_warm_seen: false,
            precheck_ok_ms: 0,
            rpm_out_of_range_ms: 0,
            paused: false,
            last_alert: None,
            catalyst_ready: None,
            initial_dtcs,
            idle: StageMetrics::new(),
            cruise: StageMetrics::new(),
            snap: StageMetrics::new(),
            last_stft: None,
            last_ltft: None,
            prev_b1s1_high: None,
            last_cross_ts_ms: None,
            transition_sum_ms: 0,
            transition_count: 0,
            blip_armed: true,
        }
    }

    pub fn stage(&self) -> TestStage {
        self.stage
    }

    fn reset_crossing_tracker(&mut self) {
        self.prev_b1s1_high = None;
        self.last_cross_ts_ms = None;
        self.transition_sum_ms = 0;
        self.transition_count = 0;
    }

    fn current_metrics_mut(&mut self) -> &mut StageMetrics {
        match self.stage {
            TestStage::IdleBaseline => &mut self.idle,
            TestStage::SteadyCruise2500 => &mut self.cruise,
            TestStage::SnapThrottle => &mut self.snap,
            _ => &mut self.idle,
        }
    }

    fn is_sample_corrupt(&self, sample: &SensorSample) -> bool {
        if let Some(ect) = sample.ect_c {
            if !ect.is_finite() || (self.engine_warm_seen && ect < 0.0) {
                return true;
            }
        }
        if let Some(map) = sample.map_kpa {
            if !map.is_finite() || map < 10.0 {
                return true;
            }
        }
        for v in [sample.b1s1_v, sample.b1s2_v].into_iter().flatten() {
            if !v.is_finite() || v < -0.05 || v > 1.35 {
                return true;
            }
        }
        for v in [sample.rpm, sample.stft_pct, sample.ltft_pct, sample.speed_kmh]
            .into_iter()
            .flatten()
        {
            if !v.is_finite() {
                return true;
            }
        }
        false
    }

    fn record_common_stats(&mut self, sample: &SensorSample) {
        let b1s1 = sample.b1s1_v;
        let ts = sample.timestamp_ms;
        if let Some(v) = b1s1 {
            let is_high = v >= Self::B1S1_THRESHOLD_V;
            if let Some(prev) = self.prev_b1s1_high {
                if prev != is_high {
                    self.current_metrics_mut().b1s1_crossings += 1;
                    if let Some(prev_ts) = self.last_cross_ts_ms {
                        let dt = ts.saturating_sub(prev_ts);
                        if dt > 0 && dt < 10_000 {
                            self.transition_sum_ms += dt;
                            self.transition_count += 1;
                            let avg = (self.transition_sum_ms as f32) / (self.transition_count as f32);
                            self.current_metrics_mut().b1s1_avg_transition_ms = avg;
                        }
                    }
                    self.last_cross_ts_ms = Some(ts);
                }
            }
            self.prev_b1s1_high = Some(is_high);
        }

        if let Some(stft) = sample.stft_pct {
            self.last_stft = Some(stft);
        }
        if let Some(ltft) = sample.ltft_pct {
            self.last_ltft = Some(ltft);
        }

        let last_stft = self.last_stft;
        let last_ltft = self.last_ltft;
        let m = self.current_metrics_mut();
        if let Some(v) = sample.map_kpa {
            m.map_kpa.push(v);
        }
        if let Some(v) = sample.stft_pct {
            m.stft_pct.push(v);
        }
        if let Some(v) = sample.ltft_pct {
            m.ltft_pct.push(v);
        }
        if let (Some(s), Some(l)) = (last_stft, last_ltft) {
            if sample.stft_pct.is_some() || sample.ltft_pct.is_some() {
                m.fuel_trim_sum_pct.push(s + l);
            }
        }
        if let Some(v) = sample.b1s1_v {
            m.b1s1_v.push(v);
        }
        if let Some(v) = sample.b1s2_v {
            m.b1s2_v.push(v);
        }
    }

    pub fn push_sample(&mut self, sample: SensorSample) -> StageUpdate {
        if let Some(ready) = sample.catalyst_ready {
            self.catalyst_ready = Some(ready);
        }
        if let Some(ect) = sample.ect_c {
            if ect >= 50.0 {
                self.engine_warm_seen = true;
            }
        }

        let dt_ms = self
            .last_ts_ms
            .map(|prev| sample.timestamp_ms.saturating_sub(prev).min(2_000))
            .unwrap_or(0);
        self.last_ts_ms = Some(sample.timestamp_ms);

        // Resilience: track timeouts (NO DATA) and discard corrupt packets
        if sample.rpm.is_none() && sample.b1s1_v.is_none() && sample.b1s2_v.is_none() {
            self.current_metrics_mut().timeout_samples += 1;
            self.last_alert = Some("Timeout / NO DATA do adaptador ELM327".into());
            return self.make_update(None);
        }
        if self.is_sample_corrupt(&sample) {
            self.current_metrics_mut().discarded_samples += 1;
            self.last_alert = Some("Amostra corrompida descartada".into());
            return self.make_update(None);
        }

        self.last_alert = None;

        match self.stage {
            TestStage::PreCheck => {
                let speed_ok = sample.speed_kmh.map(|s| s <= 0.5).unwrap_or(false);
                let ect_ok = sample.ect_c.map(|e| e >= 88.0).unwrap_or(false);
                let cl_ok = sample.closed_loop.unwrap_or(false);
                if speed_ok && ect_ok && cl_ok {
                    self.precheck_ok_ms += dt_ms;
                    if self.precheck_ok_ms >= Self::PRECHECK_HOLD_MS {
                        self.stage = TestStage::IdleBaseline;
                        self.rpm_out_of_range_ms = 0;
                        self.paused = false;
                        self.reset_crossing_tracker();
                    }
                } else {
                    self.precheck_ok_ms = 0;
                }
                self.make_update(None)
            }
            TestStage::IdleBaseline => {
                let rpm_ok = sample.rpm.map(|r| (650.0..=1050.0).contains(&r)).unwrap_or(true);
                if rpm_ok {
                    self.rpm_out_of_range_ms = 0;
                    self.paused = false;
                    self.idle.valid_duration_ms += dt_ms;
                    self.record_common_stats(&sample);
                    if self.idle.valid_duration_ms >= Self::IDLE_DURATION_MS {
                        self.idle.finalize();
                        self.stage = TestStage::SteadyCruise2500;
                        self.rpm_out_of_range_ms = 0;
                        self.reset_crossing_tracker();
                    }
                } else {
                    self.rpm_out_of_range_ms += dt_ms;
                    if self.rpm_out_of_range_ms > Self::RPM_PAUSE_GRACE_MS {
                        self.paused = true;
                        self.last_alert = Some("RPM fora da faixa de marcha lenta (650–1050 RPM)".into());
                    }
                }
                self.make_update(None)
            }
            TestStage::SteadyCruise2500 => {
                let rpm_ok = sample.rpm.map(|r| (2300.0..=2700.0).contains(&r)).unwrap_or(true);
                if rpm_ok {
                    self.rpm_out_of_range_ms = 0;
                    self.paused = false;
                    self.cruise.valid_duration_ms += dt_ms;
                    self.record_common_stats(&sample);
                    if self.cruise.valid_duration_ms >= Self::CRUISE_DURATION_MS {
                        self.cruise.finalize();
                        self.stage = TestStage::SnapThrottle;
                        self.rpm_out_of_range_ms = 0;
                        self.blip_armed = true;
                        self.reset_crossing_tracker();
                    }
                } else {
                    self.rpm_out_of_range_ms += dt_ms;
                    if self.rpm_out_of_range_ms > Self::RPM_PAUSE_GRACE_MS {
                        self.paused = true;
                        self.last_alert = Some("Mantenha a rotação estável em 2500 RPM (±200)".into());
                    }
                }
                self.make_update(None)
            }
            TestStage::SnapThrottle => {
                self.paused = false;
                self.snap.valid_duration_ms += dt_ms;
                self.record_common_stats(&sample);
                if let Some(rpm) = sample.rpm {
                    if self.blip_armed && rpm >= 3500.0 {
                        self.snap.snap_blips_detected += 1;
                        self.blip_armed = false;
                    } else if !self.blip_armed && rpm <= 1400.0 {
                        self.blip_armed = true;
                    }
                }
                if let Some(v) = sample.b1s1_v {
                    if v > self.snap.snap_b1s1_max_v {
                        self.snap.snap_b1s1_max_v = v;
                    }
                    if v < self.snap.snap_b1s1_min_v {
                        self.snap.snap_b1s1_min_v = v;
                    }
                }
                if let Some(map) = sample.map_kpa {
                    if map < self.snap.snap_map_min_kpa {
                        self.snap.snap_map_min_kpa = map;
                    }
                }
                if self.snap.valid_duration_ms >= Self::SNAP_DURATION_MS {
                    self.snap.finalize();
                    self.stage = TestStage::GenerateReport;
                    let report = self.build_report();
                    return self.make_update(Some(report));
                }
                self.make_update(None)
            }
            TestStage::GenerateReport => {
                let report = self.build_report();
                self.make_update(Some(report))
            }
        }
    }

    fn make_update(&self, report: Option<DiagnosticReport>) -> StageUpdate {
        let (progress, instruction) = match self.stage {
            TestStage::PreCheck => (
                ((self.precheck_ok_ms * 100) / Self::PRECHECK_HOLD_MS).min(100) as u8,
                "Desligue o ar-condicionado, faróis e desembaçador. Deixe em ponto morto",
            ),
            TestStage::IdleBaseline => (
                ((self.idle.valid_duration_ms * 100) / Self::IDLE_DURATION_MS).min(100) as u8,
                "Mantenha o motor em marcha lenta sem tocar no acelerador",
            ),
            TestStage::SteadyCruise2500 => (
                ((self.cruise.valid_duration_ms * 100) / Self::CRUISE_DURATION_MS).min(100) as u8,
                "Pise suavemente e mantenha 2500 RPM estável (±200 RPM)",
            ),
            TestStage::SnapThrottle => (
                ((self.snap.valid_duration_ms * 100) / Self::SNAP_DURATION_MS).min(100) as u8,
                "Dê 2 toques rápidos no acelerador até 3500–4000 RPM e solte o pedal",
            ),
            TestStage::GenerateReport => (100, "Diagnóstico concluído — verifique o laudo"),
        };
        StageUpdate {
            stage: self.stage,
            progress_pct: progress,
            paused: self.paused,
            instruction,
            alert: self.last_alert.clone(),
            report,
        }
    }

    pub fn build_report(&self) -> DiagnosticReport {
        let mut checks = Vec::with_capacity(8);

        // 1. B1S1 Amplitude @ 2500 RPM
        let s1_amp = self.cruise.b1s1_v.amplitude();
        let s1_min = self.cruise.b1s1_v.min;
        let s1_max = self.cruise.b1s1_v.max;
        let s1_amp_sev = if self.cruise.b1s1_v.count == 0 || s1_amp < 0.35 {
            Severity::Critical
        } else if s1_min < 0.20 && s1_max > 0.75 {
            Severity::Ok
        } else {
            Severity::Warning
        };
        checks.push(MetricCheck {
            parameter: "B1S1 Amplitude (2500 RPM)".into(),
            measured: s1_amp,
            severity: s1_amp_sev,
            message: match s1_amp_sev {
                Severity::Ok => "Excursão normal (rico/pobre)".into(),
                Severity::Warning => "Amplitude reduzida — monitorar sonda pré-catalisador".into(),
                Severity::Critical => "Sonda B1S1 travada ou amplitude crítica (< 0.35 V)".into(),
            },
        });

        // 2. B1S1 Frequency @ 2500 RPM
        let s1_hz = self.cruise.b1s1_cross_hz;
        let s1_hz_sev = if s1_hz >= 0.8 {
            Severity::Ok
        } else if s1_hz >= 0.4 {
            Severity::Warning
        } else {
            Severity::Critical
        };
        checks.push(MetricCheck {
            parameter: "B1S1 Frequência (2500 RPM)".into(),
            measured: s1_hz,
            severity: s1_hz_sev,
            message: match s1_hz_sev {
                Severity::Ok => "Chaveamento rápido normal".into(),
                Severity::Warning => "Sonda B1S1 moderadamente lenta".into(),
                Severity::Critical => "Sonda B1S1 lenta/preguiçosa (< 0.4 Hz)".into(),
            },
        });

        // 3. B1S2 Mean @ 2500 RPM
        let s2_mean = self.cruise.b1s2_v.mean_f32();
        let s2_std = self.cruise.b1s2_v.std_dev();
        let s2_mean_sev = if (0.55..=0.78).contains(&s2_mean) && s2_std < 0.05 {
            Severity::Ok
        } else if (0.35..=0.80).contains(&s2_mean) && s2_std <= 0.12 {
            Severity::Warning
        } else {
            Severity::Critical
        };
        checks.push(MetricCheck {
            parameter: "B1S2 Média (2500 RPM)".into(),
            measured: s2_mean,
            severity: s2_mean_sev,
            message: match s2_mean_sev {
                Severity::Ok => "Tensão pós-catalisador estável".into(),
                Severity::Warning => "Tensão pós-catalisador oscilando".into(),
                Severity::Critical => "B1S2 acompanhando B1S1 ou fora de faixa".into(),
            },
        });

        // 4. OSC Ratio std(B1S2)/std(B1S1)
        let osc = self.cruise.osc_ratio;
        let osc_sev = if osc < 0.25 {
            Severity::Ok
        } else if osc <= 0.50 {
            Severity::Warning
        } else {
            Severity::Critical
        };
        checks.push(MetricCheck {
            parameter: "Razão OSC (std B1S2/B1S1)".into(),
            measured: osc,
            severity: osc_sev,
            message: match osc_sev {
                Severity::Ok => "Excelente retenção de oxigênio".into(),
                Severity::Warning => "Retenção de oxigênio reduzida".into(),
                Severity::Critical => "B1S2 espelhando B1S1 (forte indício de P0420)".into(),
            },
        });

        // 5. B1S2 Std Dev @ 2500 RPM
        let s2_std_sev = if s2_std < 0.05 {
            Severity::Ok
        } else if s2_std <= 0.12 {
            Severity::Warning
        } else {
            Severity::Critical
        };
        checks.push(MetricCheck {
            parameter: "B1S2 Desvio Padrão (2500 RPM)".into(),
            measured: s2_std,
            severity: s2_std_sev,
            message: match s2_std_sev {
                Severity::Ok => "Sinal pós-catalisador reto".into(),
                Severity::Warning => "Oscilação moderada na B1S2".into(),
                Severity::Critical => "Baixa capacidade de retenção de O2".into(),
            },
        });

        // 6. STFT + LTFT sum
        let trim_sum = self.idle.fuel_trim_sum_pct.mean_f32();
        let trim_abs = trim_sum.abs();
        let trim_sev = if trim_abs <= 8.0 {
            Severity::Ok
        } else if trim_abs <= 15.0 {
            Severity::Warning
        } else {
            Severity::Critical
        };
        checks.push(MetricCheck {
            parameter: "STFT + LTFT (Lenta)".into(),
            measured: trim_sum,
            severity: trim_sev,
            message: match trim_sev {
                Severity::Ok => "Mistura dentro da faixa ideal".into(),
                Severity::Warning => "Correção de mistura em alerta".into(),
                Severity::Critical => "Mistura fora de faixa crítica (> ±15%)".into(),
            },
        });

        // 7. MAP @ Idle
        let idle_map = self.idle.map_kpa.mean_f32();
        let map_sev = if idle_map <= 38.0 {
            Severity::Ok
        } else if idle_map <= 44.0 {
            Severity::Warning
        } else {
            Severity::Critical
        };
        checks.push(MetricCheck {
            parameter: "MAP em Lenta".into(),
            measured: idle_map,
            severity: map_sev,
            message: match map_sev {
                Severity::Ok => "Vácuo de admissão normal".into(),
                Severity::Warning => "Vácuo levemente baixo (39–44 kPa)".into(),
                Severity::Critical => "Vácuo muito baixo (>= 45 kPa) — suspeita de entrada falsa de ar".into(),
            },
        });

        // 8. MAP @ Cut-off (Snap Throttle)
        let cutoff_map = if self.snap.snap_map_min_kpa.is_finite() {
            self.snap.snap_map_min_kpa
        } else {
            0.0
        };
        let cutoff_sev = if cutoff_map <= 22.0 {
            Severity::Ok
        } else if cutoff_map <= 28.0 {
            Severity::Warning
        } else {
            Severity::Critical
        };
        checks.push(MetricCheck {
            parameter: "MAP em Cut-off".into(),
            measured: cutoff_map,
            severity: cutoff_sev,
            message: match cutoff_sev {
                Severity::Ok => "Vácuo em desaceleração normal".into(),
                Severity::Warning => "Vácuo em desaceleração reduzido".into(),
                Severity::Critical => "Perda de vácuo ou restrição no escape".into(),
            },
        });

        // Cross-rule Decision Tree
        let b1s1_snap_lean_fail =
            self.snap.snap_b1s1_min_v.is_finite() && self.snap.snap_b1s1_min_v >= 0.15;
        let b1s1_faulty = s1_hz < 0.4 || s1_amp < 0.35 || b1s1_snap_lean_fail;

        let idle_stft = self.idle.stft_pct.mean_f32();
        let cruise_stft = self.cruise.stft_pct.mean_f32();
        let vacuum_leak =
            idle_map >= 42.0 && idle_stft > 10.0 && (idle_stft - cruise_stft) >= 6.0;

        let (verdict, summary, cat_invalidated) = if b1s1_faulty {
            (
                DiagnosticVerdict::FaultyUpstreamO2,
                "Sonda pré-catalisador (B1S1) lenta, travada ou sem resposta em cut-off. Veredito do catalisador invalidado até substituir/revisar a B1S1.".into(),
                true,
            )
        } else if vacuum_leak {
            (
                DiagnosticVerdict::VacuumLeakSuspected,
                "Forte indício de entrada falsa de ar: MAP elevado em lenta (>= 42 kPa) com STFT positivo alto que reduz a 2500 RPM.".into(),
                false,
            )
        } else if osc > 0.50 && s2_std > 0.12 {
            (
                DiagnosticVerdict::InefficientCatalystP0420,
                "Catalisador ineficiente ou vazamento no escape antes da B1S2: B1S1 normal, porém B1S2 espelha a B1S1 (confirma P0420).".into(),
                false,
            )
        } else if s1_hz >= 0.8 && s2_std < 0.05 && (0.60..=0.75).contains(&s2_mean) && osc < 0.25 {
            (
                DiagnosticVerdict::HealthyCatalyst,
                "Catalisador e sondas lambda saudáveis: B1S1 rápida, B1S2 estável e excelente retenção de oxigênio.".into(),
                false,
            )
        } else if trim_abs > 15.0 {
            (
                DiagnosticVerdict::MixtureOutOfRange,
                "Mistura ar/combustível fora da faixa segura (STFT + LTFT > ±15%). Verifique bicos, pressão de linha ou combustível.".into(),
                false,
            )
        } else {
            (
                DiagnosticVerdict::Inconclusive,
                "Resultado intermediário — verifique os parâmetros em alerta e repita o teste se necessário.".into(),
                false,
            )
        };

        DiagnosticReport {
            verdict,
            summary,
            catalyst_verdict_invalidated: cat_invalidated,
            catalyst_ready: self.catalyst_ready,
            initial_dtcs: self.initial_dtcs.clone(),
            idle: self.idle,
            cruise_2500: self.cruise,
            snap_throttle: self.snap,
            checks,
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn run_full_scenario(
        idle_map: f32,
        idle_stft: f32,
        cruise_stft: f32,
        s1_fn: impl Fn(u64) -> f32,
        s2_fn: impl Fn(u64) -> f32,
        snap_s1_min: f32,
        snap_map_min: f32,
    ) -> DiagnosticReport {
        let mut sess = CatalystDiagSession::new(vec!["P0420".into()]);
        let mut t = 0u64;
        let dt = 250u64;

        // PreCheck (4 seconds to satisfy 3s hold)
        for _ in 0..17 {
            sess.push_sample(SensorSample {
                timestamp_ms: t,
                rpm: Some(850.0),
                b1s1_v: Some(0.45),
                b1s2_v: Some(0.68),
                ect_c: Some(92.0),
                speed_kmh: Some(0.0),
                closed_loop: Some(true),
                catalyst_ready: Some(true),
                ..Default::default()
            });
            t += dt;
        }
        assert_eq!(sess.stage(), TestStage::IdleBaseline);

        // IdleBaseline (60s)
        while sess.stage() == TestStage::IdleBaseline {
            sess.push_sample(SensorSample {
                timestamp_ms: t,
                rpm: Some(850.0),
                b1s1_v: Some(s1_fn(t)),
                b1s2_v: Some(s2_fn(t)),
                stft_pct: Some(idle_stft),
                ltft_pct: Some(1.0),
                map_kpa: Some(idle_map),
                ..Default::default()
            });
            t += dt;
        }
        assert_eq!(sess.stage(), TestStage::SteadyCruise2500);

        // SteadyCruise2500 (60s)
        while sess.stage() == TestStage::SteadyCruise2500 {
            sess.push_sample(SensorSample {
                timestamp_ms: t,
                rpm: Some(2500.0),
                b1s1_v: Some(s1_fn(t)),
                b1s2_v: Some(s2_fn(t)),
                stft_pct: Some(cruise_stft),
                ltft_pct: Some(1.0),
                map_kpa: Some(32.0),
                ..Default::default()
            });
            t += dt;
        }
        assert_eq!(sess.stage(), TestStage::SnapThrottle);

        // SnapThrottle (15s) with 2 blips and cut-off
        let mut report = None;
        for i in 0..70 {
            let (rpm, s1, map) = match i % 30 {
                5..=8 => (3700.0, 0.88, 70.0),
                10..=15 => (1800.0, snap_s1_min, snap_map_min),
                _ => (950.0, 0.45, 34.0),
            };
            let upd = sess.push_sample(SensorSample {
                timestamp_ms: t,
                rpm: Some(rpm),
                b1s1_v: Some(s1),
                b1s2_v: Some(0.68),
                map_kpa: Some(map),
                ..Default::default()
            });
            if let Some(r) = upd.report {
                report = Some(r);
                break;
            }
            t += dt;
        }
        report.expect("Report should be generated after SnapThrottle")
    }

    #[test]
    fn scenario_1_healthy_catalyst_and_o2_sensors() {
        let report = run_full_scenario(
            34.0,
            1.5,
            1.0,
            |t| if (t / 500) % 2 == 0 { 0.12 } else { 0.82 }, // 2.0 Hz crossings
            |_| 0.68,                                         // rock-steady downstream
            0.08,
            18.0,
        );
        assert_eq!(report.verdict, DiagnosticVerdict::HealthyCatalyst);
        assert!(!report.catalyst_verdict_invalidated);
        assert!(report.cruise_2500.osc_ratio < 0.25);
        assert!(report.to_json().unwrap().contains("HealthyCatalyst"));
        assert!(report.to_csv().contains("cruise_2500,b1s1_v"));
    }

    #[test]
    fn scenario_2_inefficient_catalyst_p0420() {
        let report = run_full_scenario(
            35.0,
            2.0,
            1.5,
            |t| if (t / 500) % 2 == 0 { 0.12 } else { 0.82 }, // B1S1 normal 2.0 Hz
            |t| if (t / 500) % 2 == 0 { 0.15 } else { 0.78 }, // B1S2 mirroring B1S1
            0.09,
            19.0,
        );
        assert_eq!(report.verdict, DiagnosticVerdict::InefficientCatalystP0420);
        assert!(!report.catalyst_verdict_invalidated);
        assert!(report.cruise_2500.osc_ratio > 0.50);
    }

    #[test]
    fn scenario_3_sluggish_or_stuck_b1s1() {
        let report = run_full_scenario(
            35.0,
            2.0,
            1.5,
            |_| 0.48, // stuck B1S1
            |_| 0.65,
            0.42, // fails cut-off lean check
            19.0,
        );
        assert_eq!(report.verdict, DiagnosticVerdict::FaultyUpstreamO2);
        assert!(report.catalyst_verdict_invalidated);
    }

    #[test]
    fn scenario_4_vacuum_leak_high_map_and_stft_drop() {
        let report = run_full_scenario(
            45.0, // high MAP at idle
            14.0, // high positive STFT at idle
            2.0,  // drops near 0% at 2500 RPM
            |t| if (t / 500) % 2 == 0 { 0.12 } else { 0.82 },
            |_| 0.68,
            0.08,
            20.0,
        );
        assert_eq!(report.verdict, DiagnosticVerdict::VacuumLeakSuspected);
    }
}
