mod mem_audit;

use mcp_elm327_sim::engine::{spawn_tcp_simulator, FaultInjection, FaultType, SimConfig};
use mem_audit::{begin_alloc_audit, current_and_peak_rss_bytes, end_alloc_audit, CountingAllocator};
use obd_math::formula::compile_carscanner_formula;
use obd_math::lvc::{SensorTable, SharedVarBank, FLAG_VALID, FLAG_VIRTUAL};
use obd_math::rpn::{eval_rpn, Op};
use obd_math::virtual_sensors::{
    analyze_bms_cells_mv, calc_fuel_rate_lph, calc_speed_density_maf_gps, infer_flex_ethanol_fraction,
    is_dfco_active, sensor_id,
};
use obd_pids::fleet::{
    build_family_ecu_profile, find_family_by_slug, match_family_by_vin, select_maf_strategy,
    MafStrategy, VehicleFamilyId, FLEET_CATALOG,
};
use obd_pids::profile::{access_archived_profile, compile_profile_to_bytes, eval_archived_signal, sample_oem_profile};
use obd_pids::sae::{lookup_sae_mode01, parse_dtc_list, DtcCode, SupportedPidsBitmap};
use obd_protocol::adapter_guard::{assess_adapter, check_action_pid_safety, AdapterRiskLevel};
use obd_protocol::elm327::{Elm327Driver, ElmProtocol};
use obd_protocol::isotp::strip_service_echo;
use obd_protocol::ProtocolError;
use obd_telemetry::brc::{
    inspect_brc_stream, BrcHeader, BrcWriter, BRC_VERSION, DOTNET_TICKS_UNIX_EPOCH,
};
use obd_telemetry::obdlog_sync::{format_torque_upload_query, SessionConsolidator};
use obd_telemetry::{BinarySpoolWriter, FixedSampleRing, TelemetrySample, verify_tlog_blocks};
use obd_transport::mock::ScriptedRingTransport;
use obd_transport::tcp::TcpElmTransport;
use obd_transport::{AdapterEndpointInfo, LinkKind};
use std::fs::File;
use std::io::BufReader;

#[global_allocator]
static GLOBAL_ALLOC: CountingAllocator = CountingAllocator;

fn print_usage() {
    println!("FerrumOBD Daemon v0.1.0");
    println!("Usage:");
    println!("  ferrum-daemon self-test");
    println!("  ferrum-daemon list-profiles");
    println!("  ferrum-daemon inspect-brc <path-to-file.brc>");
    println!("  ferrum-daemon poll --tcp <host:port> [--profile <slug>]");
}

async fn run_self_test() -> Result<(), Box<dyn std::error::Error>> {
    println!("=== FerrumOBD Self-Test & RSS/Zero-Alloc Gate ===");

    // 1. Spawn in-process TCP ELM327 + Multi-ECU simulator
    let (addr, sim_eng) = spawn_tcp_simulator(SimConfig::default()).await?;
    let transport = TcpElmTransport::connect(&addr.to_string()).await?;
    let mut driver = Elm327Driver::new(transport);

    let endpoint = AdapterEndpointInfo {
        name: "OBDLink MX+ Sim",
        mac_address: Some([0x00, 0x04, 0x3E, 0x10, 0x20, 0x30]),
        link_kind: LinkKind::Simulated,
    };
    let caps = driver.init(&endpoint).await?;
    println!(
        "[1/8] ELM327 Init OK | ATCRA={} ATFCSH={} Risk={:?}",
        caps.supports_cra, caps.supports_fcsh, caps.risk_report.risk
    );

    // Verify Bad Adapter Guard blocks unsafe clones
    let bad_ep = AdapterEndpointInfo {
        name: "OBDII Mini v2.1",
        mac_address: Some([0x11, 0x22, 0x33, 0xAA, 0xBB, 0xCC]),
        link_kind: LinkKind::BluetoothClassic,
    };
    let bad_rep = assess_adapter(&bad_ep, b"ELM327 v2.1", false, false, false);
    assert_eq!(bad_rep.risk, AdapterRiskLevel::HighRiskBadAdapter);
    assert_eq!(
        check_action_pid_safety(bad_rep.risk, Some(12.6)),
        Err(ProtocolError::UnsafeAdapterForAction)
    );

    // 2. Discover Supported PIDs (01 00) & Read Multi-Frame ISO-TP VIN (09 02)
    let (_, pid00_payload) = driver.request_payload(&[0x01, 0x00], Some(1), 100).await?;
    let mut bitmap = SupportedPidsBitmap::default();
    bitmap.update_block(0x00, pid00_payload);
    assert!(bitmap.is_supported(0x0C));

    let (_, vin_payload) = driver.request_payload(&[0x09, 0x02], Some(3), 120).await?;
    let vin_owned = std::str::from_utf8(&vin_payload[1..]).unwrap_or("").to_string();
    assert_eq!(vin_owned, "93YBSR7RHCJ923018");
    println!("[2/8] ISO-TP Multi-Frame VIN Decoded: {vin_owned}");

    // 3. Read DTCs (Mode 03)
    let (_, dtc_payload) = driver.request_payload(&[0x03], Some(1), 130).await?;
    let mut dtcs = [DtcCode([0; 5]); 4];
    let dtc_n = parse_dtc_list(dtc_payload, true, &mut dtcs);
    assert_eq!(dtc_n, 2);
    println!(
        "[3/8] Mode 03 DTCs: {}, {}",
        dtcs[0].as_str(),
        dtcs[1].as_str()
    );

    // 4. UDS Extended Session (10 03), Fault Recovery (BROWNOUT + STOPPED + NRC 0x78) & SGW NRC 0x33
    driver.set_target_zero_alloc(0x7E0, Some(0x7E8)).await?;
    let (_, _) = driver.request_payload(&[0x10, 0x03], Some(1), 150).await?;
    driver.shadow.extended_session_active = true;

    {
        let mut g = sim_eng.lock().unwrap();
        g.inject_fault(FaultInjection {
            fault_type: FaultType::BrownoutResetEchoOn,
            trigger_on_command_prefix: Some("22101C".into()),
            occurrences: 1,
        });
        g.inject_fault(FaultInjection {
            fault_type: FaultType::UdsNrc78ResponsePending,
            trigger_on_command_prefix: Some("22F40C".into()),
            occurrences: 1,
        });
    }
    // Re-enter 1003 after simulated brownout inside 22101C -> note brownout clears extended_session in sim
    let res_brownout = driver.request_payload(&[0x22, 0x10, 0x1C], Some(1), 200).await;
    // Brownout warm-reinit succeeded and re-queried 22101C; since brownout cleared ECU extended session, ECU returned NRC 0x22 -> expected!
    assert!(matches!(
        res_brownout,
        Err(ProtocolError::Elm(obd_protocol::ElmErrorKind::NegativeResponse { sid: 0x22, nrc: 0x22 }))
    ));
    let (_, _) = driver.request_payload(&[0x10, 0x03], Some(1), 210).await?;
    let (_, uds_rpm) = driver.request_payload(&[0x22, 0xF4, 0x0C], Some(1), 220).await?;
    assert_eq!(uds_rpm, &[0x21, 0x98]); // 2150 * 4 = 8600 = 0x2198

    // Check SGW / SFD NRC 0x33 protection
    let sgw_res = driver.execute_action_pid(&[0x31, 0x01, 0x02, 0x01], Some(12.6), 230).await;
    assert_eq!(
        sgw_res,
        Err(ProtocolError::SecurityGatewayBlocked { sid: 0x31, nrc: 0x33 })
    );
    println!("[4/8] Brownout Warm-Reinit + UDS NRC 0x78 + SGW NRC 0x33 Guard OK");

    // 5. Pure Zero-Alloc Hot-Path Audit (1,000 CAN + K-Line iterations: ELM327 + ISO-TP + KWP2000 + rkyv + RPN + LVC + Ring)
    let profile_bytes = compile_profile_to_bytes(&sample_oem_profile())?;
    let archived_profile = access_archived_profile(&profile_bytes)?;
    let coframe_cmd = &archived_profile.commands[1];

    let k7m_prof_bytes = compile_profile_to_bytes(&build_family_ecu_profile(VehicleFamilyId::RenaultDaciaK7mKline))?;
    let k7m_archived = access_archived_profile(&k7m_prof_bytes)?;
    let k7m_mode21 = &k7m_archived.commands[0];

    let mut formula_ops = [Op::PushConst(0.0); 16];
    let f_len = compile_carscanner_formula("(A * 256 + B) / 4", &mut formula_ops).unwrap();

    let scripted: [&'static [u8]; 2] = [b"7E804410C2198\r\r>", b"7E80662101C04B04B\r\r>"];
    let mut ring_drv = Elm327Driver::new(ScriptedRingTransport::new(scripted, 2, true));
    ring_drv.capabilities.supports_cra = true;
    ring_drv.shadow.tx_header = Some(0x7E0);
    ring_drv.shadow.rx_filter = Some(0x7E8);

    let kline_scripted: [&'static [u8]; 2] = [
        b"84F17A410C2198F5\r\r>",
        b"89F17A61A00D48248101549CE0\r\r>",
    ];
    let mut kline_ring_drv = Elm327Driver::new(ScriptedRingTransport::new(kline_scripted, 2, true));
    kline_ring_drv.bus_framing = obd_protocol::kline::BusFraming::KlineKwp2000;

    let lvc = SensorTable::<1024>::new();
    let mut vars = SharedVarBank::<8>::new();
    let mut sample_ring = FixedSampleRing::<512>::new();
    let rpm_def = lookup_sae_mode01(0x0C).unwrap();

    begin_alloc_audit();
    for iter in 0..1000u64 {
        let now_ms = 1000 + iter * 20;
        let (_, sdu0) = ring_drv.request_pdu(&[0x01, 0x0C], Some(1), now_ms).await?;
        let p0 = strip_service_echo(sdu0, &[0x01, 0x0C])?;
        let rpm_val = eval_rpn(rpm_def.rpn, p0, Some(&lvc), Some(&mut vars), 0.02)?;
        let rpm_cs = eval_rpn(&formula_ops[..f_len], p0, Some(&lvc), Some(&mut vars), 0.02)?;
        let _ = rpm_cs;
        lvc.write(sensor_id::RPM, rpm_val, now_ms, FLAG_VALID);
        sample_ring.push_drop_oldest(TelemetrySample {
            timestamp_ms: now_ms,
            sensor_id: sensor_id::RPM,
            flags: FLAG_VALID as u16,
            value: rpm_val,
        });

        let (_, sdu1) = ring_drv.request_pdu(&[0x22, 0x10, 0x1C], Some(1), now_ms + 10).await?;
        let p1 = strip_service_echo(sdu1, &[0x22, 0x10, 0x1C])?;
        let boost = eval_archived_signal(&coframe_cmd.signals[0], p1, Some(&lvc))?;
        lvc.write(0x0110, boost, now_ms + 10, FLAG_VALID);

        // K-Line KWP2000 hot-path check (Dacia/Renault K7M/D4D `21 A0`)
        let (_, ksdu0) = kline_ring_drv.request_pdu(&[0x01, 0x0C], None, now_ms + 12).await?;
        let _kp0 = strip_service_echo(ksdu0, &[0x01, 0x0C])?;
        let (_, ksdu1) = kline_ring_drv.request_pdu(&[0x21, 0xA0], None, now_ms + 15).await?;
        let kp1 = strip_service_echo(ksdu1, &[0x21, 0xA0])?;
        let k_inj = eval_archived_signal(&k7m_mode21.signals[3], kp1, Some(&lvc))?;
        lvc.write(0x0120, k_inj, now_ms + 15, FLAG_VALID);
    }
    let (hotpath_allocs, hotpath_bytes) = end_alloc_audit();
    assert_eq!(
        hotpath_allocs, 0,
        "Hot path must perform 0 heap allocations (saw {hotpath_allocs} calls, {hotpath_bytes} bytes)"
    );
    println!("[5/8] Zero-Alloc Hot Path Verified: 1,000 CAN + K-Line iterations -> hotpath_alloc_calls = {hotpath_allocs}");

    // 6. Virtual Sensors (Speed-Density + Ethanol + L/h + EV BMS + .BRC v2 + .tlog + OBDLog URL)
    let v_maf = calc_speed_density_maf_gps(2150.0, 54.0, 32.0, 1.0, 0.85);
    let eth_frac = infer_flex_ethanol_fraction(12.5, 0.27, 88.0, true);
    let dfco = is_dfco_active(2150.0, 12.0, 54.0, 88.0);
    let fuel_lph = calc_fuel_rate_lph(v_maf, eth_frac, 1.5, 12.5, dfco);
    lvc.write(sensor_id::VIRTUAL_MAF_GPS, v_maf, 20_000, FLAG_VALID | FLAG_VIRTUAL);
    lvc.write(sensor_id::VIRTUAL_ETHANOL_PCT, eth_frac * 100.0, 20_000, FLAG_VALID | FLAG_VIRTUAL);
    lvc.write(sensor_id::VIRTUAL_FUEL_LPH, fuel_lph, 20_000, FLAG_VALID | FLAG_VIRTUAL);

    let bms_rep = analyze_bms_cells_mv(&[3712, 3768, 3720, 3715]).unwrap();
    assert!(bms_rep.red_flag_imbalance);

    // .tlog CRC32 spool check
    let mut tlog_buf = Vec::new();
    let mut spool = BinarySpoolWriter::new(&mut tlog_buf);
    while let Some(s) = sample_ring.pop() {
        spool.write_sample(&s)?;
    }
    spool.flush_block()?;
    assert!(verify_tlog_blocks(&tlog_buf)? > 0);

    // .BRC v2 roundtrip
    let mut brc_bytes = Vec::new();
    let mut brc_w = BrcWriter::create(
        &mut brc_bytes,
        &BrcHeader {
            version: BRC_VERSION,
            vin: vin_owned.clone(),
            car_name: "TestCar".into(),
            profile: "Sandero II 1.0 B4D".into(),
            adapter: "FerrumOBD".into(),
            start_ticks: DOTNET_TICKS_UNIX_EPOCH + 1_700_000_000_000 * 10_000,
        },
    )?;
    brc_w.write_sensor_def(0x0C, "Engine RPM", "RPM", 6)?;
    brc_w.write_data_point(0.1, 0x0C, 2150.0)?;
    brc_w.flush()?;
    let brc_sum = inspect_brc_stream(std::io::Cursor::new(&brc_bytes))?;
    assert_eq!(brc_sum.data_points, 1);

    // OBDLog /upload query format check
    let mut consolidator = SessionConsolidator::new("039c93");
    let sess = consolidator.current_session_id(1_700_000_000_000).to_owned();
    let mut obdlog_q = String::with_capacity(256);
    format_torque_upload_query(
        "dev@jerffmar.com",
        "039c93",
        &sess,
        1_700_000_000_000,
        &lvc,
        Some((-23.55052, -46.633308)),
        &mut obdlog_q,
    );
    assert!(obdlog_q.contains("kff100c=2150.00"));
    assert!(obdlog_q.contains("kff1203="));

    println!(
        "[6/8] Virtual Sensors OK | vMAF={v_maf:.2} g/s | Eth={:.1}% | Fuel={fuel_lph:.2} L/h | BMS delta={}mV (flag={})",
        eth_frac * 100.0,
        bms_rep.delta_mv,
        bms_rep.red_flag_imbalance
    );

    // 7. Universal Multi-Vehicle + Dacia/Renault K7M (1.598L) & D4D (0.999L) K-Line + 29-bit CAN Verification
    assert_eq!(FLEET_CATALOG.len(), 15);
    assert_eq!(select_maf_strategy(&bitmap), MafStrategy::VirtualSpeedDensityMapIat);
    let k7m_spec = find_family_by_slug("k7m").unwrap();
    let d4d_spec = find_family_by_slug("d4d").unwrap();
    assert_eq!(match_family_by_vin(&vin_owned, Some("K7M")).id, k7m_spec.id);
    assert_eq!(match_family_by_vin(&vin_owned, Some("D4D")).id, d4d_spec.id);

    // Switch live simulator session to K-Line KWP2000 Fast Init (`ATSP5`) for Renault EMS3132/EMS3134
    driver.select_protocol(ElmProtocol::KwpFast).await?;
    let (hdr, iia, wm) = k7m_spec.kline_target.unwrap();
    driver.configure_kline_session(hdr, iia, wm).await?;
    let (ksrc, start_comm) = driver.request_pdu(&[0x81], None, 300).await?;
    assert_eq!(ksrc, 0x7A);
    assert_eq!(start_comm, &[0xC1, 0xEA, 0x8F]);
    let (_, sess_ok) = driver.request_pdu(&[0x10, 0xC0], None, 310).await?;
    assert_eq!(sess_ok, &[0x50, 0xC0]);
    let (_, k_payload) = driver.request_payload(&[0x21, 0xA0], None, 320).await?;
    let k_rpm = eval_archived_signal(&k7m_mode21.signals[0], k_payload, Some(&lvc))?;
    let k_map = eval_archived_signal(&k7m_mode21.signals[1], k_payload, Some(&lvc))?;
    let k_inj = eval_archived_signal(&k7m_mode21.signals[3], k_payload, Some(&lvc))?;
    let k7m_maf = calc_speed_density_maf_gps(
        k_rpm,
        k_map,
        30.0,
        k7m_spec.engine_spec.displacement_l,
        k7m_spec.engine_spec.volumetric_efficiency,
    );
    let d4d_maf = calc_speed_density_maf_gps(
        k_rpm,
        k_map,
        30.0,
        d4d_spec.engine_spec.displacement_l,
        d4d_spec.engine_spec.volumetric_efficiency,
    );
    assert!(k7m_maf > d4d_maf);

    // Switch to 29-bit CAN (`ATSP7`) for Honda PGM-FI / Fiat Stellantis
    driver.select_protocol(ElmProtocol::Can29Bit500k).await?;
    driver.set_target_zero_alloc(0x18DA10F1, Some(0x18DAF110)).await?;
    let (rx29, rpm29) = driver.request_payload(&[0x01, 0x0C], Some(1), 350).await?;
    assert_eq!(rx29, 0x18DAF110);
    assert_eq!(rpm29, &[0x21, 0x98]);

    println!(
        "[7/8] Fleet & K7M/D4D OK | Families={} | K-Line 21A0 RPM={k_rpm:.0} MAP={k_map:.0}kPa Inj={k_inj:.2}ms | vMAF K7M={k7m_maf:.2}g/s D4D={d4d_maf:.2}g/s | CAN29={rx29:#010X}",
        FLEET_CATALOG.len()
    );

    // 8. RSS Gate (< 25.0 MB)
    let (cur_rss, peak_rss) = current_and_peak_rss_bytes();
    let cur_mb = (cur_rss as f64) / (1024.0 * 1024.0);
    let peak_mb = (peak_rss as f64) / (1024.0 * 1024.0);
    println!("[8/8] Memory Gate: Current RSS = {cur_mb:.2} MB | Peak RSS = {peak_mb:.2} MB (Limit: 25.00 MB)");
    assert!(
        peak_mb < 25.0,
        "Peak RSS {peak_mb:.2} MB exceeded 25.00 MB limit!"
    );

    println!("ALL SELF-TEST GATES PASSED.");
    Ok(())
}

fn run_inspect_brc(path: &str) -> Result<(), Box<dyn std::error::Error>> {
    let f = File::open(path)?;
    let reader = BufReader::with_capacity(16 * 1024, f);
    let summary = inspect_brc_stream(reader)?;
    let hdr = summary.header.as_ref().expect("header");
    let (cur_rss, peak_rss) = current_and_peak_rss_bytes();
    println!("=== Car Scanner .BRC v{} Inspection ===", hdr.version);
    println!("VIN:         {}", hdr.vin);
    println!("Vehicle:     {} ({})", hdr.car_name, hdr.profile);
    println!("Adapter:     {}", hdr.adapter);
    println!("Start Unix:  {} ms", hdr.start_unix_ms());
    println!("Sensors:     {}", summary.sensors.len());
    println!("Data Points: {}", summary.data_points);
    println!("GPS Points:  {}", summary.gps_points);
    if summary.max_rel_sec > 0.0 {
        println!(
            "Duration:    {:.1} s ({:.1} min)",
            summary.max_rel_sec,
            summary.max_rel_sec / 60.0
        );
    }
    println!(
        "Memory RSS:  Current {:.2} MB | Peak {:.2} MB",
        cur_rss as f64 / (1024.0 * 1024.0),
        peak_rss as f64 / (1024.0 * 1024.0)
    );
    Ok(())
}

fn run_list_profiles() {
    println!("=== FerrumOBD Supported Vehicle Families ({}) ===", FLEET_CATALOG.len());
    for spec in FLEET_CATALOG {
        println!(
            "- {:<16} | proto={:?} | disp={:.3}L VE={:.2} | {}",
            spec.slug,
            spec.protocol_order,
            spec.engine_spec.displacement_l,
            spec.engine_spec.volumetric_efficiency,
            spec.display_name
        );
    }
}

async fn run_poll_tcp(addr: &str, profile_slug: Option<&str>) -> Result<(), Box<dyn std::error::Error>> {
    let spec = profile_slug
        .and_then(find_family_by_slug)
        .unwrap_or_else(|| find_family_by_slug("generic-auto").unwrap());

    let transport = TcpElmTransport::connect(addr).await?;
    let mut driver = Elm327Driver::new(transport);
    let ep = AdapterEndpointInfo {
        name: "TCP ELM327",
        mac_address: None,
        link_kind: LinkKind::WifiTcp,
    };
    let caps = driver.init(&ep).await?;
    println!(
        "Connected to {addr} | profile={} | risk={:?}",
        spec.slug, caps.risk_report.risk
    );

    if let Some((hdr, iia, wm)) = spec.kline_target {
        if let Some(p) = ElmProtocol::from_code(spec.protocol_order[0]) {
            let _ = driver.select_protocol(p).await;
            let _ = driver.configure_kline_session(hdr, iia, wm).await;
            let _ = driver.request_pdu(&[0x81], None, 0).await;
            let _ = driver.request_pdu(&[0x10, 0xC0], None, 0).await;
        }
    } else {
        let mut protos = [ElmProtocol::Auto; 9];
        let mut n = 0usize;
        for &code in spec.protocol_order {
            if let Some(p) = ElmProtocol::from_code(code) {
                protos[n] = p;
                n += 1;
            }
        }
        if let Ok(matched) = driver.auto_negotiate_protocol(&protos[..n], 0).await {
            println!("Negotiated protocol: {matched:?}");
        }
    }

    let lvc = SensorTable::<1024>::new();
    let mut vars = SharedVarBank::<8>::new();
    let rpm_def = lookup_sae_mode01(0x0C).unwrap();
    let spd_def = lookup_sae_mode01(0x0D).unwrap();
    let ect_def = lookup_sae_mode01(0x05).unwrap();

    for tick in 0..10u64 {
        let now_ms = tick * 200;
        if let Ok((_, p)) = driver.request_payload(&[0x01, 0x0C], Some(1), now_ms).await {
            if let Ok(v) = eval_rpn(rpm_def.rpn, p, Some(&lvc), Some(&mut vars), 0.2) {
                lvc.write(sensor_id::RPM, v, now_ms, FLAG_VALID);
            }
        }
        if let Ok((_, p)) = driver.request_payload(&[0x01, 0x0D], Some(1), now_ms).await {
            if let Ok(v) = eval_rpn(spd_def.rpn, p, Some(&lvc), Some(&mut vars), 0.2) {
                lvc.write(sensor_id::VSS_KMH, v, now_ms, FLAG_VALID);
            }
        }
        if let Ok((_, p)) = driver.request_payload(&[0x01, 0x05], Some(1), now_ms).await {
            if let Ok(v) = eval_rpn(ect_def.rpn, p, Some(&lvc), Some(&mut vars), 0.2) {
                lvc.write(sensor_id::COOLANT_TEMP_C, v, now_ms, FLAG_VALID);
            }
        }
        println!(
            "tick={tick} RPM={:.0} Speed={:.0} km/h ECT={:.1} C",
            lvc.read(sensor_id::RPM).map(|s| s.value).unwrap_or(0.0),
            lvc.read(sensor_id::VSS_KMH).map(|s| s.value).unwrap_or(0.0),
            lvc.read(sensor_id::COOLANT_TEMP_C).map(|s| s.value).unwrap_or(0.0),
        );
        tokio::time::sleep(tokio::time::Duration::from_millis(200)).await;
    }
    Ok(())
}

fn main() -> Result<(), Box<dyn std::error::Error>> {
    let args: Vec<String> = std::env::args().collect();
    match args.get(1).map(String::as_str) {
        Some("self-test") => {
            let rt = tokio::runtime::Builder::new_current_thread()
                .thread_stack_size(256 * 1024)
                .enable_all()
                .build()?;
            rt.block_on(run_self_test())
        }
        Some("list-profiles") => {
            run_list_profiles();
            Ok(())
        }
        Some("inspect-brc") => {
            let path = args.get(2).ok_or("missing <path-to-file.brc>")?;
            run_inspect_brc(path)
        }
        Some("poll") => {
            if args.get(2).map(String::as_str) == Some("--tcp") {
                let addr = args.get(3).ok_or("missing <host:port>")?;
                let profile = if args.get(4).map(String::as_str) == Some("--profile") {
                    args.get(5).map(String::as_str)
                } else {
                    None
                };
                let rt = tokio::runtime::Builder::new_current_thread()
                    .thread_stack_size(256 * 1024)
                    .enable_all()
                    .build()?;
                rt.block_on(run_poll_tcp(addr, profile))
            } else {
                print_usage();
                Ok(())
            }
        }
        _ => {
            print_usage();
            Ok(())
        }
    }
}
