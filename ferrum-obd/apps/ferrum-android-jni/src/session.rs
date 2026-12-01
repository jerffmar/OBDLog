use crate::shared_page::{conn_state, slot, status_flag, SharedTelemetryPage};
use mcp_elm327_sim::engine::{spawn_tcp_simulator, SharedSimEngine, SimConfig};
use obd_math::lvc::{SensorTable, SharedVarBank, FLAG_VALID, FLAG_VIRTUAL};
use obd_math::rpn::eval_rpn;
use obd_math::virtual_sensors::{
    analyze_bms_cells_mv, calc_fuel_rate_lph, calc_speed_density_maf_gps, infer_flex_ethanol_fraction,
    is_dfco_active, sensor_id, AccelState, AccelTimer,
};
use obd_pids::fleet::{
    build_family_ecu_profile, find_family_by_slug, select_maf_strategy, FleetSpec, MafStrategy,
    VehicleFamilyId,
};
use obd_pids::profile::{access_archived_profile, compile_profile_to_bytes, eval_archived_signal};
use obd_pids::sae::{lookup_sae_mode01, parse_dtc_list, DtcCode, SupportedPidsBitmap};
use obd_protocol::adapter_guard::AdapterRiskLevel;
use obd_protocol::elm327::{Elm327Driver, ElmProtocol};
use obd_telemetry::brc::{
    BrcHeader, BrcWriter, BRC_VERSION, DOTNET_TICKS_UNIX_EPOCH,
};
use obd_telemetry::obdlog_sync::{format_torque_upload_query, SessionConsolidator};
use obd_transport::tcp::TcpElmTransport;
use obd_transport::{AdapterEndpointInfo, LinkKind};
use std::fs::File;
use std::io::BufWriter;
use std::pin::Pin;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex};
use std::thread::JoinHandle;
use std::time::{SystemTime, UNIX_EPOCH};

pub struct SessionParams {
    pub tcp_addr: String,
    pub profile_slug: String,
    pub adapter_name: String,
    pub mac_address: Option<[u8; 6]>,
    pub email: String,
    pub device_id: String,
    pub brc_path: Option<String>,
    pub simulator: bool,
}

pub struct FerrumJniSession {
    pub page: Pin<Box<SharedTelemetryPage>>,
    stop_flag: Arc<AtomicBool>,
    clear_dtc_flag: Arc<AtomicBool>,
    reset_map_flag: Arc<AtomicBool>,
    gps_coords: Arc<Mutex<Option<(f64, f64)>>>,
    last_upload_query: Arc<Mutex<String>>,
    worker: Option<JoinHandle<()>>,
}

impl Default for FerrumJniSession {
    fn default() -> Self {
        Self::new()
    }
}

impl FerrumJniSession {
    pub fn new() -> Self {
        Self {
            page: Box::pin(SharedTelemetryPage::new()),
            stop_flag: Arc::new(AtomicBool::new(false)),
            clear_dtc_flag: Arc::new(AtomicBool::new(false)),
            reset_map_flag: Arc::new(AtomicBool::new(false)),
            gps_coords: Arc::new(Mutex::new(None)),
            last_upload_query: Arc::new(Mutex::new(String::new())),
            worker: None,
        }
    }

    pub fn request_clear_dtcs(&self) {
        self.clear_dtc_flag.store(true, Ordering::SeqCst);
    }

    pub fn request_reset_map_defaults(&self) {
        self.reset_map_flag.store(true, Ordering::SeqCst);
    }

    pub fn update_gps(&self, lat: f64, lon: f64) {
        if let Ok(mut g) = self.gps_coords.lock() {
            *g = Some((lat, lon));
        }
    }

    pub fn last_upload_query(&self) -> String {
        self.last_upload_query
            .lock()
            .map(|s| s.clone())
            .unwrap_or_default()
    }

    pub fn stop(&mut self) {
        self.stop_flag.store(true, Ordering::SeqCst);
        if let Some(handle) = self.worker.take() {
            let _ = handle.join();
        }
        self.page.set_conn_state(conn_state::DISCONNECTED);
    }

    pub fn start(&mut self, params: SessionParams) -> bool {
        self.stop();
        self.stop_flag.store(false, Ordering::SeqCst);
        self.page.set_conn_state(conn_state::CONNECTING);

        let page_ptr = (&*self.page as *const SharedTelemetryPage) as usize;
        let stop_flag = Arc::clone(&self.stop_flag);
        let clear_dtc_flag = Arc::clone(&self.clear_dtc_flag);
        let reset_map_flag = Arc::clone(&self.reset_map_flag);
        let gps_coords = Arc::clone(&self.gps_coords);
        let last_upload_query = Arc::clone(&self.last_upload_query);

        let builder = std::thread::Builder::new()
            .name("ferrum-obd-worker".into())
            .stack_size(256 * 1024);

        let Ok(handle) = builder.spawn(move || {
            // Safety: `self.page` is `Pin<Box<SharedTelemetryPage>>` and `stop()` joins this thread
            // before `FerrumJniSession` is dropped or restarted.
            let page: &SharedTelemetryPage = unsafe { &*(page_ptr as *const SharedTelemetryPage) };
            let Ok(rt) = tokio::runtime::Builder::new_current_thread()
                .enable_all()
                .build()
            else {
                page.set_conn_state(conn_state::ERROR);
                return;
            };
            rt.block_on(run_session_loop(
                page,
                params,
                stop_flag,
                clear_dtc_flag,
                reset_map_flag,
                gps_coords,
                last_upload_query,
            ));
        }) else {
            self.page.set_conn_state(conn_state::ERROR);
            return false;
        };

        self.worker = Some(handle);
        true
    }
}

impl Drop for FerrumJniSession {
    fn drop(&mut self) {
        self.stop();
    }
}

fn unix_ms() -> u64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_millis() as u64)
        .unwrap_or(1_700_000_000_000)
}

fn risk_to_u32(risk: AdapterRiskLevel) -> u32 {
    match risk {
        AdapterRiskLevel::CertifiedReference => 0,
        AdapterRiskLevel::StandardCompatible => 1,
        AdapterRiskLevel::SuspectClone => 2,
        AdapterRiskLevel::HighRiskBadAdapter => 3,
    }
}

fn update_sim_drive_cycle(eng: &SharedSimEngine, tick: u64) {
    let phase = (tick % 120) as f32;
    let (rpm, speed, map_kpa, dfco_coast) = if phase < 15.0 {
        (850.0, 0.0, 34.0, false)
    } else if phase < 65.0 {
        let p = (phase - 15.0) / 50.0;
        let spd = (p * 112.0).min(115.0);
        let rpm = 1400.0 + p * 4100.0;
        let map = 48.0 + p * 47.0;
        (rpm, spd, map, false)
    } else if phase < 85.0 {
        // Deceleration Fuel Cut-Off coasting window
        let p = (phase - 65.0) / 20.0;
        let spd = 112.0 - p * 60.0;
        (2300.0, spd, 20.0, true)
    } else {
        // Steady cruise
        (2150.0, 68.0, 52.0, false)
    };
    if let Ok(mut g) = eng.lock() {
        g.sim_rpm = rpm as u16;
        g.sim_speed = speed as u8;
        g.sim_map = map_kpa as u8;
        g.sim_ect_c = 89;
        g.sim_iat_c = if dfco_coast { 29 } else { 33 };
    }
}

async fn run_session_loop(
    page: &SharedTelemetryPage,
    params: SessionParams,
    stop_flag: Arc<AtomicBool>,
    clear_dtc_flag: Arc<AtomicBool>,
    reset_map_flag: Arc<AtomicBool>,
    gps_coords: Arc<Mutex<Option<(f64, f64)>>>,
    last_upload_query: Arc<Mutex<String>>,
) {
    let spec: &'static FleetSpec = find_family_by_slug(&params.profile_slug)
        .unwrap_or_else(|| find_family_by_slug("generic-auto").unwrap());

    let mut sim_handle: Option<SharedSimEngine> = None;
    let tcp_addr = if params.simulator {
        match spawn_tcp_simulator(SimConfig::default()).await {
            Ok((addr, eng)) => {
                sim_handle = Some(eng);
                addr.to_string()
            }
            Err(_) => {
                page.set_conn_state(conn_state::ERROR);
                return;
            }
        }
    } else {
        params.tcp_addr.clone()
    };

    let Ok(transport) = TcpElmTransport::connect(&tcp_addr).await else {
        page.set_conn_state(conn_state::ERROR);
        return;
    };

    let mut driver = Elm327Driver::new(transport);
    let ep = AdapterEndpointInfo {
        name: &params.adapter_name,
        mac_address: params.mac_address,
        link_kind: if params.simulator {
            LinkKind::Simulated
        } else {
            LinkKind::BluetoothClassic
        },
    };

    page.set_conn_state(conn_state::NEGOTIATING);
    let Ok(caps) = driver.init(&ep).await else {
        page.set_conn_state(conn_state::ERROR);
        return;
    };

    let now_start = unix_ms();
    let mut active_proto = ElmProtocol::Can11Bit500k;

    // Protocol & K-Line / CAN-29bit setup
    if let Some((hdr, iia, wm)) = spec.kline_target {
        if let Some(p) = ElmProtocol::from_code(spec.protocol_order[0]) {
            if driver.select_protocol(p).await.is_ok() {
                active_proto = p;
                let _ = driver.configure_kline_session(hdr, iia, wm).await;
                let _ = driver.request_pdu(&[0x81], None, now_start).await;
                let _ = driver.request_pdu(&[0x10, 0xC0], None, now_start).await;
            }
        }
    } else {
        let mut candidates = [ElmProtocol::Auto; 9];
        let mut n = 0usize;
        for &c in spec.protocol_order {
            if let Some(p) = ElmProtocol::from_code(c) {
                candidates[n] = p;
                n += 1;
            }
        }
        if let Ok(matched) = driver.auto_negotiate_protocol(&candidates[..n], now_start).await {
            active_proto = matched;
        }
        if spec.default_tx_header != 0x7DF {
            let _ = driver
                .set_target_zero_alloc(spec.default_tx_header, spec.default_rx_filter)
                .await;
        }
    }

    // Supported PIDs & Strategy
    let mut bitmap = SupportedPidsBitmap::default();
    if let Ok((_, p00)) = driver.request_payload(&[0x01, 0x00], Some(1), now_start).await {
        bitmap.update_block(0x00, p00);
    }
    let maf_strategy = select_maf_strategy(&bitmap);

    // Read VIN (Mode 09 02)
    let mut vin_str = String::from("UNKNOWN");
    if let Ok((_, vin_payload)) = driver.request_payload(&[0x09, 0x02], Some(3), now_start).await {
        if vin_payload.len() > 1 {
            if let Ok(v) = core::str::from_utf8(&vin_payload[1..]) {
                let clean = v.trim_matches(char::from(0)).trim();
                if !clean.is_empty() {
                    vin_str = clean.to_string();
                    page.set_vin(clean.as_bytes());
                }
            }
        }
    }

    // Read DTCs (Mode 03)
    let mut dtc_count = 0u32;
    if let Ok((_, dtc_payload)) = driver.request_payload(&[0x03], Some(1), now_start).await {
        let mut dtcs = [DtcCode([0; 5]); 8];
        let n = parse_dtc_list(dtc_payload, true, &mut dtcs);
        dtc_count = n as u32;
        if n > 0 {
            let mut csv = String::new();
            for (i, d) in dtcs[..n].iter().enumerate() {
                if i > 0 {
                    csv.push(',');
                }
                csv.push_str(d.as_str());
            }
            page.set_dtcs(csv.as_bytes(), dtc_count);
        } else {
            page.set_dtcs(b"", 0);
        }
    }

    // Compile rkyv profile for selected family (0-alloc evaluation inside loop)
    let family_profile = build_family_ecu_profile(spec.id);
    let profile_bytes = compile_profile_to_bytes(&family_profile).unwrap_or_default();
    let archived_profile = access_archived_profile(&profile_bytes).ok();

    // Optional Car Scanner .BRC v2 writer
    let mut brc_writer: Option<BrcWriter<BufWriter<File>>> = params
        .brc_path
        .as_deref()
        .filter(|p| !p.is_empty())
        .and_then(|path| File::create(path).ok())
        .and_then(|f| {
            let start_ticks = DOTNET_TICKS_UNIX_EPOCH + (now_start as i64) * 10_000;
            let hdr = BrcHeader {
                version: BRC_VERSION,
                vin: vin_str.clone(),
                car_name: "FerrumOBD Android".into(),
                profile: spec.display_name.into(),
                adapter: params.adapter_name.clone(),
                start_ticks,
            };
            let mut w = BrcWriter::create(BufWriter::with_capacity(16 * 1024, f), &hdr).ok()?;
            let _ = w.write_sensor_def(0x0C, "Engine RPM", "RPM", 6);
            let _ = w.write_sensor_def(0x0D, "Vehicle Speed", "km/h", 1);
            let _ = w.write_sensor_def(0x05, "Coolant Temp", "C", 2);
            let _ = w.write_sensor_def(0x0B, "Intake MAP", "kPa", 3);
            let _ = w.write_sensor_def(0x0102, "Fuel Rate", "L/h", 8);
            Some(w)
        });

    let lvc = SensorTable::<1024>::new();
    let mut vars = SharedVarBank::<8>::new();
    let mut accel = AccelTimer::new();
    let mut consolidator = SessionConsolidator::new(&params.device_id);
    let mut url_buf = String::with_capacity(384);
    let mut slots = [0.0f32; 32];

    let rpm_def = lookup_sae_mode01(0x0C).unwrap();
    let spd_def = lookup_sae_mode01(0x0D).unwrap();
    let map_def = lookup_sae_mode01(0x0B).unwrap();
    let ect_def = lookup_sae_mode01(0x05).unwrap();
    let iat_def = lookup_sae_mode01(0x0F).unwrap();
    let tps_def = lookup_sae_mode01(0x11).unwrap();
    let load_def = lookup_sae_mode01(0x04).unwrap();
    let stft_def = lookup_sae_mode01(0x06).unwrap();
    let ltft_def = lookup_sae_mode01(0x07).unwrap();
    let volt_def = lookup_sae_mode01(0x42).unwrap();

    let mut tick = 0u64;
    let mut prev_ms = unix_ms();
    let mut trip_dist_km = 0.0f32;
    let mut trip_fuel_l = 0.0f32;
    let mut engine_run_time_s = 0.0f32;
    let mut best_0_100_s = 0.0f32;
    let mut best_0_60_s = 0.0f32;
    let mut samples_logged = 0u64;
    let start_epoch_ms = prev_ms;

    let conn_code = if params.simulator {
        conn_state::SIMULATOR
    } else {
        conn_state::LIVE
    };

    while !stop_flag.load(Ordering::Relaxed) {
        if let Some(ref eng) = sim_handle {
            update_sim_drive_cycle(eng, tick);
        }

        let now_ms = unix_ms();
        let dt_sec = ((now_ms.saturating_sub(prev_ms)) as f32 / 1000.0).clamp(0.01, 2.0);
        prev_ms = now_ms;

        // Handle user-triggered Clear DTCs / MIL (OBD-II Mode 04)
        if clear_dtc_flag.swap(false, Ordering::SeqCst) {
            let _ = driver.request_payload(&[0x04], Some(1), now_ms).await;
            dtc_count = 0;
            page.set_dtcs(b"", 0);
        }

        // Handle user-triggered Reset Map / Trip Defaults
        if reset_map_flag.swap(false, Ordering::SeqCst) {
            let _ = driver.request_payload(&[0x04], Some(1), now_ms).await;
            trip_dist_km = 0.0;
            trip_fuel_l = 0.0;
            engine_run_time_s = 0.0;
            best_0_100_s = 0.0;
            best_0_60_s = 0.0;
            vars = SharedVarBank::<8>::new();
            accel = AccelTimer::new();
            dtc_count = 0;
            page.set_dtcs(b"", 0);
        }

        let is_kline = matches!(
            spec.id,
            VehicleFamilyId::RenaultDaciaK7mKline | VehicleFamilyId::RenaultDaciaD4dHybrid
        );

        // Poll OEM K7M/D4D Mode 21 A0 co-frame block when on K-Line
        if is_kline {
            if let Some(arch) = archived_profile {
                if let Some(cmd) = arch.commands.first() {
                    if let Ok((_, p)) = driver.request_payload(&[0x21, 0xA0], None, now_ms).await {
                        if let Ok(v) = eval_archived_signal(&cmd.signals[0], p, Some(&lvc)) {
                            slots[slot::RPM] = v;
                            lvc.write(sensor_id::RPM, v, now_ms, FLAG_VALID);
                        }
                        if let Ok(v) = eval_archived_signal(&cmd.signals[1], p, Some(&lvc)) {
                            slots[slot::MAP_KPA] = v;
                            lvc.write(sensor_id::MAP_KPA, v, now_ms, FLAG_VALID);
                        }
                        if let Ok(v) = eval_archived_signal(&cmd.signals[2], p, Some(&lvc)) {
                            slots[slot::COOLANT_C] = v;
                            lvc.write(sensor_id::COOLANT_TEMP_C, v, now_ms, FLAG_VALID);
                        }
                        if let Ok(v) = eval_archived_signal(&cmd.signals[3], p, Some(&lvc)) {
                            slots[slot::INJ_PULSE_MS] = v;
                        }
                        if let Ok(v) = eval_archived_signal(&cmd.signals[4], p, Some(&lvc)) {
                            slots[slot::TIMING_ADV_DEG] = v;
                        }
                    }
                }
            }
        }

        // Fast SAE polling (RPM, Speed, MAP, TPS)
        if !is_kline {
            if let Ok((_, p)) = driver.request_payload(&[0x01, 0x0C], Some(1), now_ms).await {
                if let Ok(v) = eval_rpn(rpm_def.rpn, p, Some(&lvc), Some(&mut vars), dt_sec) {
                    slots[slot::RPM] = v;
                    lvc.write(sensor_id::RPM, v, now_ms, FLAG_VALID);
                }
            }
            if let Ok((_, p)) = driver.request_payload(&[0x01, 0x0B], Some(1), now_ms).await {
                if let Ok(v) = eval_rpn(map_def.rpn, p, Some(&lvc), Some(&mut vars), dt_sec) {
                    slots[slot::MAP_KPA] = v;
                    lvc.write(sensor_id::MAP_KPA, v, now_ms, FLAG_VALID);
                }
            }
        }

        if let Ok((_, p)) = driver.request_payload(&[0x01, 0x0D], Some(1), now_ms).await {
            if let Ok(v) = eval_rpn(spd_def.rpn, p, Some(&lvc), Some(&mut vars), dt_sec) {
                slots[slot::SPEED_KMH] = v;
                lvc.write(sensor_id::VSS_KMH, v, now_ms, FLAG_VALID);
                match accel.update(v, now_ms) {
                    AccelState::Finished {
                        time_0_100_kmh_ms,
                        time_0_60_mph_ms,
                    } => {
                        best_0_100_s = time_0_100_kmh_ms as f32 / 1000.0;
                        best_0_60_s = time_0_60_mph_ms as f32 / 1000.0;
                    }
                    _ => {}
                }
            }
        }

        if let Ok((_, p)) = driver.request_payload(&[0x01, 0x11], Some(1), now_ms).await {
            if let Ok(v) = eval_rpn(tps_def.rpn, p, Some(&lvc), Some(&mut vars), dt_sec) {
                slots[slot::TPS_PCT] = v;
                lvc.write(sensor_id::TPS_PCT, v, now_ms, FLAG_VALID);
            }
        }

        // Slow / Medium tier sensors every 5 ticks
        if tick % 5 == 0 {
            for &(pid, def, sid, sl) in &[
                (0x05u8, ect_def, sensor_id::COOLANT_TEMP_C, slot::COOLANT_C),
                (0x0F, iat_def, sensor_id::IAT_C, slot::IAT_C),
                (0x04, load_def, sensor_id::ENGINE_LOAD_PCT, slot::ENGINE_LOAD_PCT),
                (0x06, stft_def, sensor_id::STFT1_PCT, slot::STFT_PCT),
                (0x07, ltft_def, sensor_id::LTFT1_PCT, slot::LTFT_PCT),
                (0x42, volt_def, sensor_id::CONTROL_MODULE_V, slot::BATTERY_VOLTS),
            ] {
                if let Ok((_, p)) = driver.request_payload(&[0x01, pid], Some(1), now_ms).await {
                    if let Ok(v) = eval_rpn(def.rpn, p, Some(&lvc), Some(&mut vars), dt_sec) {
                        slots[sl] = v;
                        lvc.write(sid, v, now_ms, FLAG_VALID);
                    }
                }
            }
        }

        // Virtual sensors: Speed-Density MAF + Flex Ethanol + Fuel L/h + DFCO
        let disp = if spec.engine_spec.displacement_l > 0.0 {
            spec.engine_spec.displacement_l
        } else {
            1.598
        };
        let ve = if spec.engine_spec.volumetric_efficiency > 0.0 {
            spec.engine_spec.volumetric_efficiency
        } else {
            0.85
        };
        let v_maf = calc_speed_density_maf_gps(
            slots[slot::RPM],
            slots[slot::MAP_KPA],
            slots[slot::IAT_C],
            disp,
            ve,
        );
        slots[slot::MAF_GPS] = v_maf;
        lvc.write(sensor_id::VIRTUAL_MAF_GPS, v_maf, now_ms, FLAG_VALID | FLAG_VIRTUAL);

        let closed_loop = slots[slot::COOLANT_C] >= 55.0;
        let eth_frac = infer_flex_ethanol_fraction(
            slots[slot::LTFT_PCT],
            spec.engine_spec.baseline_ethanol_fraction,
            slots[slot::COOLANT_C],
            closed_loop,
        );
        slots[slot::ETHANOL_PCT] = eth_frac * 100.0;
        lvc.write(
            sensor_id::VIRTUAL_ETHANOL_PCT,
            slots[slot::ETHANOL_PCT],
            now_ms,
            FLAG_VALID | FLAG_VIRTUAL,
        );

        let dfco = is_dfco_active(
            slots[slot::RPM],
            slots[slot::TPS_PCT],
            slots[slot::MAP_KPA],
            slots[slot::COOLANT_C],
        );
        let fuel_lph = calc_fuel_rate_lph(
            v_maf,
            eth_frac,
            slots[slot::STFT_PCT],
            slots[slot::LTFT_PCT],
            dfco,
        );
        slots[slot::FUEL_RATE_LPH] = fuel_lph;
        lvc.write(
            sensor_id::VIRTUAL_FUEL_LPH,
            fuel_lph,
            now_ms,
            FLAG_VALID | FLAG_VIRTUAL,
        );

        let instant_kml = if fuel_lph > 0.05 && slots[slot::SPEED_KMH] >= 2.0 {
            (slots[slot::SPEED_KMH] / fuel_lph).min(99.9)
        } else if dfco && slots[slot::SPEED_KMH] >= 2.0 {
            99.9
        } else {
            0.0
        };
        slots[slot::INSTANT_KML] = instant_kml;

        trip_dist_km += slots[slot::SPEED_KMH] * (dt_sec / 3600.0);
        trip_fuel_l += fuel_lph * (dt_sec / 3600.0);
        if slots[slot::RPM] >= 300.0 {
            engine_run_time_s += dt_sec;
        }
        slots[slot::TRIP_DIST_KM] = trip_dist_km;
        slots[slot::RESERVED] = engine_run_time_s;
        slots[slot::AVG_TRIP_KML] = if trip_fuel_l > 0.001 {
            (trip_dist_km / trip_fuel_l).min(99.9)
        } else {
            0.0
        };
        slots[slot::ACCEL_0_TO_100_S] = best_0_100_s;
        slots[slot::ACCEL_0_TO_60_MPH_S] = best_0_60_s;

        // EV BMS forensic sample (realistic pack values in simulator / EV profile)
        let mut flags = 0u32;
        if dfco {
            flags |= status_flag::DFCO;
        }
        if closed_loop {
            flags |= status_flag::CLOSED_LOOP;
        }
        if spec.id == VehicleFamilyId::EvBmsUniversalUds || params.simulator {
            let cells = if (tick / 60) % 2 == 0 {
                [3720u16, 3732, 3718, 3728]
            } else {
                [3710u16, 3768, 3715, 3722] // 58mV imbalance demo
            };
            if let Some(bms) = analyze_bms_cells_mv(&cells) {
                slots[slot::EV_SOH_PCT] = 94.2;
                slots[slot::EV_SOC_PCT] = 78.5;
                slots[slot::EV_MIN_CELL_MV] = f32::from(bms.min_cell_mv);
                slots[slot::EV_MAX_CELL_MV] = f32::from(bms.max_cell_mv);
                slots[slot::EV_CELL_DELTA_MV] = f32::from(bms.delta_mv);
                lvc.write(sensor_id::EV_BMS_SOH_PCT, 94.2, now_ms, FLAG_VALID | FLAG_VIRTUAL);
                lvc.write(
                    sensor_id::EV_BMS_CELL_DELTA_MV,
                    f32::from(bms.delta_mv),
                    now_ms,
                    FLAG_VALID | FLAG_VIRTUAL,
                );
                if bms.red_flag_imbalance {
                    flags |= status_flag::BMS_RED_FLAG;
                }
            }
        }

        let gps_opt = gps_coords.lock().ok().and_then(|g| *g);
        if let Some((lat, lon)) = gps_opt {
            slots[slot::GPS_LAT] = lat as f32;
            slots[slot::GPS_LON] = lon as f32;
        }

        if let Some(ref mut w) = brc_writer {
            let rel_s = (now_ms.saturating_sub(start_epoch_ms)) as f64 / 1000.0;
            let _ = w.write_data_point(rel_s, 0x0C, f64::from(slots[slot::RPM]));
            let _ = w.write_data_point(rel_s, 0x0D, f64::from(slots[slot::SPEED_KMH]));
            let _ = w.write_data_point(rel_s, 0x05, f64::from(slots[slot::COOLANT_C]));
            let _ = w.write_data_point(rel_s, 0x0B, f64::from(slots[slot::MAP_KPA]));
            let _ = w.write_data_point(rel_s, 0x0102, f64::from(slots[slot::FUEL_RATE_LPH]));
            if let Some((lat, lon)) = gps_opt {
                let _ = w.write_gps(rel_s, lat, lon);
            }
            if tick % 10 == 0 {
                let _ = w.flush();
            }
            flags |= status_flag::BRC_RECORDING;
        }

        samples_logged += 1;
        slots[slot::SAMPLES_LOGGED] = samples_logged as f32;

        // Build OBDLog /upload query every ~1s
        if tick % 5 == 0 {
            let sess = consolidator.current_session_id(now_ms).to_owned();
            format_torque_upload_query(
                &params.email,
                &params.device_id,
                &sess,
                now_ms,
                &lvc,
                gps_opt,
                &mut url_buf,
            );
            if let Ok(mut guard) = last_upload_query.lock() {
                guard.clear();
                guard.push_str(&url_buf);
            }
            flags |= status_flag::CLOUD_READY;
        }

        let hz_x10 = ((1.0 / dt_sec.max(0.01)) * 10.0).min(600.0) as u32;
        let maf_code = match maf_strategy {
            MafStrategy::PhysicalMafPid10 => 0,
            MafStrategy::VirtualSpeedDensityMapIat => 1,
            MafStrategy::LoadOnlyFallback => 2,
        };

        page.publish_frame(
            now_ms,
            conn_code,
            active_proto as u32,
            risk_to_u32(caps.risk_report.risk),
            u32::from(caps.risk_report.reasons_mask),
            maf_code,
            hz_x10,
            dtc_count,
            flags,
            &slots,
        );

        tick += 1;
        tokio::time::sleep(tokio::time::Duration::from_millis(120)).await;
    }

    if let Some(mut w) = brc_writer {
        let _ = w.flush();
    }
    page.set_conn_state(conn_state::DISCONNECTED);
}
