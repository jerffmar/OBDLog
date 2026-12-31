//! Zero-copy 4096-byte `DirectByteBuffer` telemetry page shared between Rust and Android Kotlin/Compose.

use core::sync::atomic::{AtomicU32, AtomicU64, AtomicU8, Ordering};

pub const SHARED_PAGE_MAGIC: u32 = 0x464F_4244; // "FOBD"

pub mod conn_state {
    pub const DISCONNECTED: u32 = 0;
    pub const CONNECTING: u32 = 1;
    pub const NEGOTIATING: u32 = 2;
    pub const LIVE: u32 = 3;
    pub const SIMULATOR: u32 = 4;
    pub const ERROR: u32 = 5;
}

pub mod status_flag {
    pub const DFCO: u32 = 1 << 0;
    pub const CLOSED_LOOP: u32 = 1 << 1;
    pub const BMS_RED_FLAG: u32 = 1 << 2;
    pub const SGW_BLOCKED: u32 = 1 << 3;
    pub const BRC_RECORDING: u32 = 1 << 4;
    pub const CLOUD_READY: u32 = 1 << 5;
    pub const ELM_CONNECTED: u32 = 1 << 6;
    pub const ECU_CONNECTED: u32 = 1 << 7;
}

pub mod slot {
    pub const RPM: usize = 0;
    pub const SPEED_KMH: usize = 1;
    pub const COOLANT_C: usize = 2;
    pub const IAT_C: usize = 3;
    pub const MAP_KPA: usize = 4;
    pub const MAF_GPS: usize = 5;
    pub const ENGINE_LOAD_PCT: usize = 6;
    pub const TPS_PCT: usize = 7;
    pub const BATTERY_VOLTS: usize = 8;
    pub const FUEL_LEVEL_PCT: usize = 9;
    pub const STFT_PCT: usize = 10;
    pub const LTFT_PCT: usize = 11;
    pub const TIMING_ADV_DEG: usize = 12;
    pub const ETHANOL_PCT: usize = 13;
    pub const FUEL_RATE_LPH: usize = 14;
    pub const INSTANT_KML: usize = 15;
    pub const AVG_TRIP_KML: usize = 16;
    pub const TRIP_DIST_KM: usize = 17;
    pub const INJ_PULSE_MS: usize = 18;
    pub const BOOST_KPA: usize = 19;
    pub const ACCEL_0_TO_100_S: usize = 20;
    pub const ACCEL_0_TO_60_MPH_S: usize = 21;
    pub const EV_SOH_PCT: usize = 22;
    pub const EV_SOC_PCT: usize = 23;
    pub const EV_MIN_CELL_MV: usize = 24;
    pub const EV_MAX_CELL_MV: usize = 25;
    pub const EV_CELL_DELTA_MV: usize = 26;
    pub const GPS_LAT: usize = 27;
    pub const GPS_LON: usize = 28;
    pub const CUSTOM_PID_VAL: usize = 29;
    pub const SAMPLES_LOGGED: usize = 30;
    pub const RESERVED: usize = 31;
}

/// Fixed 4096-byte `#[repr(C, align(8))]` shared telemetry page exposed via `NewDirectByteBuffer`.
#[repr(C, align(8))]
pub struct SharedTelemetryPage {
    pub magic: AtomicU32,            // 0..4
    pub seq: AtomicU32,              // 4..8 (SeqLock: odd while writing, even when stable)
    pub timestamp_ms: AtomicU64,     // 8..16
    pub conn_state: AtomicU32,       // 16..20
    pub protocol_code: AtomicU32,    // 20..24
    pub adapter_risk: AtomicU32,     // 24..28
    pub adapter_reasons: AtomicU32,  // 28..32
    pub maf_strategy: AtomicU32,     // 32..36
    pub tx_hz_x10: AtomicU32,        // 36..40
    pub dtc_count: AtomicU32,        // 40..44
    pub status_flags: AtomicU32,     // 44..48
    pub slots_bits: [AtomicU32; 32], // 48..176 (32 x f32 bit patterns)
    pub vin_ascii: [AtomicU8; 24],   // 176..200
    pub dtc_ascii: [AtomicU8; 64],   // 200..264
    _reserved: [u8; 3832],           // 264..4096
}

const _: () = assert!(core::mem::size_of::<SharedTelemetryPage>() == 4096);

impl Default for SharedTelemetryPage {
    fn default() -> Self {
        Self::new()
    }
}

impl SharedTelemetryPage {
    pub const fn new() -> Self {
        Self {
            magic: AtomicU32::new(SHARED_PAGE_MAGIC),
            seq: AtomicU32::new(0),
            timestamp_ms: AtomicU64::new(0),
            conn_state: AtomicU32::new(conn_state::DISCONNECTED),
            protocol_code: AtomicU32::new(0),
            adapter_risk: AtomicU32::new(1),
            adapter_reasons: AtomicU32::new(0),
            maf_strategy: AtomicU32::new(1),
            tx_hz_x10: AtomicU32::new(0),
            dtc_count: AtomicU32::new(0),
            status_flags: AtomicU32::new(0),
            slots_bits: [const { AtomicU32::new(0) }; 32],
            vin_ascii: [const { AtomicU8::new(0) }; 24],
            dtc_ascii: [const { AtomicU8::new(0) }; 64],
            _reserved: [0u8; 3832],
        }
    }

    pub fn as_mut_ptr(&self) -> *mut u8 {
        (self as *const Self) as *mut u8
    }

    pub fn set_conn_state(&self, state: u32) {
        let s = self.seq.load(Ordering::Relaxed);
        self.seq.store(s.wrapping_add(1), Ordering::Release);
        self.conn_state.store(state, Ordering::Relaxed);
        self.seq.store(s.wrapping_add(2), Ordering::Release);
    }

    #[allow(clippy::too_many_arguments)]
    pub fn publish_frame(
        &self,
        timestamp_ms: u64,
        conn: u32,
        protocol_code: u32,
        adapter_risk: u32,
        adapter_reasons: u32,
        maf_strategy: u32,
        tx_hz_x10: u32,
        dtc_count: u32,
        status_flags: u32,
        slots: &[f32; 32],
    ) {
        let s = self.seq.load(Ordering::Relaxed);
        self.seq.store(s.wrapping_add(1), Ordering::Release);
        self.timestamp_ms.store(timestamp_ms, Ordering::Relaxed);
        self.conn_state.store(conn, Ordering::Relaxed);
        self.protocol_code.store(protocol_code, Ordering::Relaxed);
        self.adapter_risk.store(adapter_risk, Ordering::Relaxed);
        self.adapter_reasons.store(adapter_reasons, Ordering::Relaxed);
        self.maf_strategy.store(maf_strategy, Ordering::Relaxed);
        self.tx_hz_x10.store(tx_hz_x10, Ordering::Relaxed);
        self.dtc_count.store(dtc_count, Ordering::Relaxed);
        self.status_flags.store(status_flags, Ordering::Relaxed);
        for (i, &val) in slots.iter().enumerate() {
            self.slots_bits[i].store(val.to_bits(), Ordering::Relaxed);
        }
        self.seq.store(s.wrapping_add(2), Ordering::Release);
    }

    pub fn set_vin(&self, vin: &[u8]) {
        let s = self.seq.load(Ordering::Relaxed);
        self.seq.store(s.wrapping_add(1), Ordering::Release);
        let n = vin.len().min(self.vin_ascii.len() - 1);
        for i in 0..n {
            self.vin_ascii[i].store(vin[i], Ordering::Relaxed);
        }
        for i in n..self.vin_ascii.len() {
            self.vin_ascii[i].store(0, Ordering::Relaxed);
        }
        self.seq.store(s.wrapping_add(2), Ordering::Release);
    }

    pub fn set_dtcs(&self, dtc_csv: &[u8], count: u32) {
        let s = self.seq.load(Ordering::Relaxed);
        self.seq.store(s.wrapping_add(1), Ordering::Release);
        let n = dtc_csv.len().min(self.dtc_ascii.len() - 1);
        for i in 0..n {
            self.dtc_ascii[i].store(dtc_csv[i], Ordering::Relaxed);
        }
        for i in n..self.dtc_ascii.len() {
            self.dtc_ascii[i].store(0, Ordering::Relaxed);
        }
        self.dtc_count.store(count, Ordering::Relaxed);
        self.seq.store(s.wrapping_add(2), Ordering::Release);
    }
}
