//! Native bridge to `AutoMetrics / OBDLog` (`collector-rs` `/OBDLog/upload` & `/api/import/batch`).

use core::fmt::Write as _;
use obd_math::lvc::SensorTable;
use obd_math::virtual_sensors::sensor_id;

/// Aggregates driving samples into a single `session_id` while consecutive samples stay within 15 minutes
/// (matching `OBDLog` trip consolidation rule in `main.md` & `dashboard.html`).
pub struct SessionConsolidator {
    device_id: [u8; 32],
    device_id_len: usize,
    session_id: [u8; 64],
    session_id_len: usize,
    last_sample_ms: u64,
    session_seq: u32,
}

impl SessionConsolidator {
    pub const TRIP_GAP_MS: u64 = 15 * 60 * 1000;

    pub fn new(device_id: &str) -> Self {
        let mut dev = [0u8; 32];
        let n = device_id.len().min(dev.len());
        dev[..n].copy_from_slice(&device_id.as_bytes()[..n]);
        Self {
            device_id: dev,
            device_id_len: n,
            session_id: [0u8; 64],
            session_id_len: 0,
            last_sample_ms: 0,
            session_seq: 0,
        }
    }

    pub fn current_session_id(&mut self, timestamp_ms: u64) -> &str {
        if self.session_id_len == 0
            || timestamp_ms.saturating_sub(self.last_sample_ms) >= Self::TRIP_GAP_MS
        {
            self.session_seq += 1;
            let dev = core::str::from_utf8(&self.device_id[..self.device_id_len]).unwrap_or("dev");
            let mut cursor = StackBuf(&mut self.session_id, 0);
            let _ = write!(cursor, "{dev}-{timestamp_ms}-{}", self.session_seq);
            self.session_id_len = cursor.1;
        }
        self.last_sample_ms = timestamp_ms;
        core::str::from_utf8(&self.session_id[..self.session_id_len]).unwrap_or("session")
    }
}

struct StackBuf<'a>(&'a mut [u8], usize);

impl<'a> core::fmt::Write for StackBuf<'a> {
    fn write_str(&mut self, s: &str) -> core::fmt::Result {
        let bytes = s.as_bytes();
        let avail = self.0.len().saturating_sub(self.1);
        let n = bytes.len().min(avail);
        self.0[self.1..self.1 + n].copy_from_slice(&bytes[..n]);
        self.1 += n;
        Ok(())
    }
}

/// Formats a Torque-compatible `GET /OBDLog/upload?...` query string reusing `out` (zero-realloc after warmup).
/// Keys match `collector-rs/src/services/parser.rs` (`kff100c`, `kff1001`, `kff1005`, `kff1006`, `kff1238`,
/// `kff1239`, `kff1203`, `kff1204`, `kff1007`, `kff1008`, `lat`, `lon`, plus optional custom/EV keys).
pub fn format_torque_upload_query<const N: usize>(
    email: &str,
    device_id: &str,
    session_id: &str,
    timestamp_ms: u64,
    lvc: &SensorTable<N>,
    gps: Option<(f64, f64)>,
    out: &mut String,
) {
    out.clear();
    let _ = write!(
        out,
        "/OBDLog/upload?eml={email}&id={device_id}&session={session_id}&time={timestamp_ms}"
    );

    const MAP: &[(u16, &str)] = &[
        (sensor_id::RPM, "kff100c"),
        (sensor_id::VSS_KMH, "kff1001"),
        (sensor_id::COOLANT_TEMP_C, "kff1005"),
        (sensor_id::IAT_C, "kff1006"),
        (sensor_id::CONTROL_MODULE_V, "kff1238"),
        (sensor_id::FUEL_LEVEL_PCT, "kff1239"),
        (sensor_id::VIRTUAL_FUEL_LPH, "kff1203"),
        (sensor_id::ENGINE_LOAD_PCT, "kff1204"),
        (sensor_id::TPS_PCT, "kff1007"),
        (sensor_id::AMBIENT_TEMP_C, "kff1008"),
        (sensor_id::VIRTUAL_ETHANOL_PCT, "k22eth"),
        (sensor_id::EV_BMS_SOH_PCT, "k22soh"),
        (sensor_id::EV_BMS_CELL_DELTA_MV, "k22cdelta"),
    ];

    for &(sid, key) in MAP {
        if let Some(snap) = lvc.read(sid) {
            let _ = write!(out, "&{key}={:.2}", snap.value);
        }
    }

    if let Some((lat, lon)) = gps {
        let _ = write!(out, "&lat={lat:.6}&lon={lon:.6}");
    }
}

/// Formats a single `ImportRecord` JSON fragment compatible with `POST /OBDLog/api/import/batch`.
pub fn format_batch_import_json<const N: usize>(
    device_id: &str,
    iso_timestamp: &str,
    lvc: &SensorTable<N>,
    gps: Option<(f64, f64)>,
    out: &mut String,
) {
    out.clear();
    let _ = write!(
        out,
        "{{\"device_id\":\"{device_id}\",\"records\":[{{\"timestamp\":\"{iso_timestamp}\""
    );
    if let Some((lat, lon)) = gps {
        let _ = write!(out, ",\"latitude\":{lat:.6},\"longitude\":{lon:.6}");
    }
    let fields: &[(u16, &str)] = &[
        (sensor_id::VSS_KMH, "speed"),
        (sensor_id::RPM, "rpm"),
        (sensor_id::COOLANT_TEMP_C, "coolant_temp"),
        (sensor_id::CONTROL_MODULE_V, "voltage"),
        (sensor_id::FUEL_LEVEL_PCT, "fuel_level"),
        (sensor_id::ENGINE_LOAD_PCT, "engine_load"),
        (sensor_id::TPS_PCT, "throttle_pos"),
    ];
    for &(sid, name) in fields {
        if let Some(snap) = lvc.read(sid) {
            let _ = write!(out, ",\"{name}\":{:.2}", snap.value);
        }
    }
    out.push_str(",\"source\":\"FerrumOBD\"}]}");
}

#[cfg(test)]
mod tests {
    use super::*;
    use obd_math::lvc::FLAG_VALID;

    #[test]
    fn consolidates_trips_under_15_min_and_formats_obdlog_upload() {
        let mut cons = SessionConsolidator::new("039c93");
        let s1 = cons.current_session_id(1_000).to_owned();
        let s2 = cons.current_session_id(1_000 + 10 * 60 * 1000).to_owned();
        assert_eq!(s1, s2);
        let s3 = cons.current_session_id(1_000 + 26 * 60 * 1000).to_owned();
        assert_ne!(s1, s3);

        let lvc = SensorTable::<512>::new();
        lvc.write(sensor_id::RPM, 2150.0, 1000, FLAG_VALID);
        lvc.write(sensor_id::VSS_KMH, 72.0, 1000, FLAG_VALID);
        lvc.write(sensor_id::VIRTUAL_FUEL_LPH, 4.35, 1000, FLAG_VALID);

        let mut url = String::with_capacity(256);
        format_torque_upload_query(
            "dev@jerffmar.com",
            "039c93",
            &s1,
            1700000000000,
            &lvc,
            Some((-23.55052, -46.633308)),
            &mut url,
        );
        assert!(url.starts_with("/OBDLog/upload?eml=dev@jerffmar.com&id=039c93"));
        assert!(url.contains("kff100c=2150.00"));
        assert!(url.contains("kff1001=72.00"));
        assert!(url.contains("kff1203=4.35"));
        assert!(url.contains("&lat=-23.550520&lon=-46.633308"));
    }
}
