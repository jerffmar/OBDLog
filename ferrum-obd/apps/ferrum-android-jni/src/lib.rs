//! Android JNI zero-copy bridge (`com.autometrics.ferrumobd.jni.FerrumNative`).

pub mod session;
pub mod shared_page;

use jni::objects::{JClass, JString};
use jni::sys::{jboolean, jdouble, jfloat, jint, jlong, jobject, jstring, JNI_FALSE, JNI_TRUE};
use jni::JNIEnv;
use obd_math::formula::compile_carscanner_formula;
use obd_math::rpn::{eval_rpn, Op};
use obd_pids::fleet::FLEET_CATALOG;
use obd_protocol::adapter_guard::assess_adapter;
use obd_transport::{AdapterEndpointInfo, LinkKind};
use serde_json::json;
use session::{FerrumJniSession, SessionParams};

fn get_str(env: &mut JNIEnv, s: JString) -> String {
    env.get_string(&s)
        .map(|js| js.to_string_lossy().into_owned())
        .unwrap_or_default()
}

fn parse_mac(mac_str: &str) -> Option<[u8; 6]> {
    let mut bytes = [0u8; 6];
    let mut idx = 0usize;
    for part in mac_str.split([':', '-']) {
        if idx >= 6 || part.len() != 2 {
            return None;
        }
        bytes[idx] = u8::from_str_radix(part, 16).ok()?;
        idx += 1;
    }
    if idx == 6 {
        Some(bytes)
    } else {
        None
    }
}

pub fn list_profiles_json_string() -> String {
    let arr: Vec<serde_json::Value> = FLEET_CATALOG
        .iter()
        .map(|s| {
            json!({
                "slug": s.slug,
                "display_name": s.display_name,
                "engines": s.supported_engines,
                "protocols": s.protocol_order,
                "displacement_l": s.engine_spec.displacement_l,
                "volumetric_efficiency": s.engine_spec.volumetric_efficiency,
                "is_kline": s.kline_target.is_some(),
                "is_flex": s.engine_spec.is_flex_fuel
            })
        })
        .collect();
    serde_json::to_string(&arr).unwrap_or_else(|_| "[]".into())
}

pub fn eval_custom_formula_hex(formula: &str, payload_hex: &str) -> Option<f32> {
    let clean: Vec<u8> = payload_hex
        .as_bytes()
        .iter()
        .copied()
        .filter(|b| !b.is_ascii_whitespace())
        .collect();
    if clean.len() < 2 || clean.len() % 2 != 0 {
        return None;
    }
    let mut payload = [0u8; 64];
    let mut p_len = 0usize;
    for pair in clean.chunks_exact(2) {
        if p_len >= payload.len() {
            break;
        }
        let s = core::str::from_utf8(pair).ok()?;
        payload[p_len] = u8::from_str_radix(s, 16).ok()?;
        p_len += 1;
    }
    let mut ops = [Op::PushConst(0.0); 32];
    let n = compile_carscanner_formula(formula, &mut ops).ok()?;
    eval_rpn::<8, 4>(&ops[..n], &payload[..p_len], None, None, 0.0).ok()
}

#[no_mangle]
pub extern "system" fn Java_com_autometrics_ferrumobd_jni_FerrumNative_nativeCreateSession(
    _env: JNIEnv,
    _cls: JClass,
) -> jlong {
    let session = Box::new(FerrumJniSession::new());
    Box::into_raw(session) as jlong
}

#[no_mangle]
pub extern "system" fn Java_com_autometrics_ferrumobd_jni_FerrumNative_nativeDestroySession(
    _env: JNIEnv,
    _cls: JClass,
    handle: jlong,
) {
    if handle != 0 {
        unsafe {
            drop(Box::from_raw(handle as *mut FerrumJniSession));
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_autometrics_ferrumobd_jni_FerrumNative_nativeGetSharedBuffer(
    mut env: JNIEnv,
    _cls: JClass,
    handle: jlong,
) -> jobject {
    if handle == 0 {
        return core::ptr::null_mut();
    }
    let session = unsafe { &*(handle as *const FerrumJniSession) };
    let ptr = session.page.as_mut_ptr();
    unsafe {
        env.new_direct_byte_buffer(ptr, 4096)
            .map(|bb| bb.into_raw())
            .unwrap_or(core::ptr::null_mut())
    }
}

#[no_mangle]
pub extern "system" fn Java_com_autometrics_ferrumobd_jni_FerrumNative_nativeListProfilesJson(
    env: JNIEnv,
    _cls: JClass,
) -> jstring {
    let json = list_profiles_json_string();
    env.new_string(json)
        .map(|s| s.into_raw())
        .unwrap_or(core::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_autometrics_ferrumobd_jni_FerrumNative_nativeAssessAdapterJson(
    mut env: JNIEnv,
    _cls: JClass,
    name: JString,
    mac: JString,
    link_kind: jint,
) -> jstring {
    let name_s = get_str(&mut env, name);
    let mac_s = get_str(&mut env, mac);
    let lk = match link_kind {
        1 => LinkKind::BluetoothBle,
        2 => LinkKind::BluetoothMfi,
        3 => LinkKind::WifiTcp,
        4 => LinkKind::UsbSerial,
        _ => LinkKind::BluetoothClassic,
    };
    let ep = AdapterEndpointInfo {
        name: &name_s,
        mac_address: parse_mac(&mac_s),
        link_kind: lk,
    };
    let rep = assess_adapter(&ep, b"", false, true, true);
    let out = json!({
        "risk": format!("{:?}", rep.risk),
        "reasons_mask": rep.reasons_mask,
        "high_risk": matches!(rep.risk, obd_protocol::adapter_guard::AdapterRiskLevel::HighRiskBadAdapter),
        "suspect": matches!(rep.risk, obd_protocol::adapter_guard::AdapterRiskLevel::SuspectClone | obd_protocol::adapter_guard::AdapterRiskLevel::HighRiskBadAdapter)
    });
    env.new_string(out.to_string())
        .map(|s| s.into_raw())
        .unwrap_or(core::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_autometrics_ferrumobd_jni_FerrumNative_nativeStartLive(
    mut env: JNIEnv,
    _cls: JClass,
    handle: jlong,
    tcp_addr: JString,
    profile_slug: JString,
    adapter_name: JString,
    mac_hex: JString,
    email: JString,
    device_id: JString,
    brc_path: JString,
) -> jboolean {
    if handle == 0 {
        return JNI_FALSE;
    }
    let session = unsafe { &mut *(handle as *mut FerrumJniSession) };
    let mac_str = get_str(&mut env, mac_hex);
    let brc_s = get_str(&mut env, brc_path);
    let ok = session.start(SessionParams {
        tcp_addr: get_str(&mut env, tcp_addr),
        profile_slug: get_str(&mut env, profile_slug),
        adapter_name: get_str(&mut env, adapter_name),
        mac_address: parse_mac(&mac_str),
        email: get_str(&mut env, email),
        device_id: get_str(&mut env, device_id),
        brc_path: if brc_s.is_empty() { None } else { Some(brc_s) },
        simulator: false,
    });
    if ok { JNI_TRUE } else { JNI_FALSE }
}

#[no_mangle]
pub extern "system" fn Java_com_autometrics_ferrumobd_jni_FerrumNative_nativeStartSimulator(
    mut env: JNIEnv,
    _cls: JClass,
    handle: jlong,
    profile_slug: JString,
    email: JString,
    device_id: JString,
    brc_path: JString,
) -> jboolean {
    if handle == 0 {
        return JNI_FALSE;
    }
    let session = unsafe { &mut *(handle as *mut FerrumJniSession) };
    let brc_s = get_str(&mut env, brc_path);
    let ok = session.start(SessionParams {
        tcp_addr: String::new(),
        profile_slug: get_str(&mut env, profile_slug),
        adapter_name: "OBDLink MX+ Sim".into(),
        mac_address: Some([0x00, 0x04, 0x3E, 0x10, 0x20, 0x30]),
        email: get_str(&mut env, email),
        device_id: get_str(&mut env, device_id),
        brc_path: if brc_s.is_empty() { None } else { Some(brc_s) },
        simulator: true,
    });
    if ok { JNI_TRUE } else { JNI_FALSE }
}

#[no_mangle]
pub extern "system" fn Java_com_autometrics_ferrumobd_jni_FerrumNative_nativeStop(
    _env: JNIEnv,
    _cls: JClass,
    handle: jlong,
) {
    if handle != 0 {
        let session = unsafe { &mut *(handle as *mut FerrumJniSession) };
        session.stop();
    }
}

#[no_mangle]
pub extern "system" fn Java_com_autometrics_ferrumobd_jni_FerrumNative_nativeUpdateGps(
    _env: JNIEnv,
    _cls: JClass,
    handle: jlong,
    lat: jdouble,
    lon: jdouble,
) {
    if handle != 0 {
        let session = unsafe { &*(handle as *const FerrumJniSession) };
        session.update_gps(lat, lon);
    }
}

#[no_mangle]
pub extern "system" fn Java_com_autometrics_ferrumobd_jni_FerrumNative_nativeGetLastUploadQuery(
    env: JNIEnv,
    _cls: JClass,
    handle: jlong,
) -> jstring {
    let q = if handle != 0 {
        let session = unsafe { &*(handle as *const FerrumJniSession) };
        session.last_upload_query()
    } else {
        String::new()
    };
    env.new_string(q)
        .map(|s| s.into_raw())
        .unwrap_or(core::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_autometrics_ferrumobd_jni_FerrumNative_nativeEvalCustomFormula(
    mut env: JNIEnv,
    _cls: JClass,
    formula: JString,
    payload_hex: JString,
) -> jfloat {
    let f = get_str(&mut env, formula);
    let h = get_str(&mut env, payload_hex);
    eval_custom_formula_hex(&f, &h).unwrap_or(f32::NAN)
}

#[no_mangle]
pub extern "system" fn Java_com_autometrics_ferrumobd_jni_FerrumNative_nativeClearDtcs(
    _env: JNIEnv,
    _cls: JClass,
    handle: jlong,
) -> jboolean {
    if handle == 0 {
        return JNI_FALSE;
    }
    let session = unsafe { &*(handle as *const FerrumJniSession) };
    session.request_clear_dtcs();
    JNI_TRUE
}

#[no_mangle]
pub extern "system" fn Java_com_autometrics_ferrumobd_jni_FerrumNative_nativeResetMapDefaults(
    _env: JNIEnv,
    _cls: JClass,
    handle: jlong,
) -> jboolean {
    if handle == 0 {
        return JNI_FALSE;
    }
    let session = unsafe { &*(handle as *const FerrumJniSession) };
    session.request_reset_map_defaults();
    JNI_TRUE
}

#[no_mangle]
pub extern "system" fn Java_com_autometrics_ferrumobd_jni_FerrumNative_nativeScanAllSensors(
    _env: JNIEnv,
    _cls: JClass,
    handle: jlong,
) -> jboolean {
    if handle == 0 {
        return JNI_FALSE;
    }
    let session = unsafe { &*(handle as *const FerrumJniSession) };
    session.request_scan_all_sensors();
    JNI_TRUE
}

#[no_mangle]
pub extern "system" fn Java_com_autometrics_ferrumobd_jni_FerrumNative_nativeSetPriorityPidMask(
    _env: JNIEnv,
    _cls: JClass,
    handle: jlong,
    mask: jint,
) {
    if handle != 0 {
        let session = unsafe { &*(handle as *const FerrumJniSession) };
        session.set_priority_pid_mask(mask as u32);
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use core::sync::atomic::Ordering;
    use shared_page::{conn_state, slot, SHARED_PAGE_MAGIC};

    #[test]
    fn lists_all_15_profiles_and_evaluates_formulas() {
        let json = list_profiles_json_string();
        assert!(json.contains("renault-k7m"));
        assert!(json.contains("renault-d4d"));
        assert!(json.contains("honda-29bit"));
        let rpm = eval_custom_formula_hex("(A * 256 + B) / 4", "0C9C").unwrap();
        assert_eq!(rpm, 807.0);
    }

    #[test]
    fn simulator_session_populates_shared_page_for_k7m() {
        let mut sess = FerrumJniSession::new();
        assert_eq!(sess.page.magic.load(Ordering::Relaxed), SHARED_PAGE_MAGIC);
        assert!(sess.start(SessionParams {
            tcp_addr: String::new(),
            profile_slug: "renault-k7m".into(),
            adapter_name: "Sim".into(),
            mac_address: None,
            email: "dev@jerffmar.com".into(),
            device_id: "sandero-k7m".into(),
            brc_path: None,
            simulator: true,
        }));

        for _ in 0..40 {
            if sess.page.conn_state.load(Ordering::Acquire) == conn_state::SIMULATOR
                && f32::from_bits(sess.page.slots_bits[slot::RPM].load(Ordering::Relaxed)) > 0.0
            {
                break;
            }
            std::thread::sleep(std::time::Duration::from_millis(50));
        }

        assert_eq!(sess.page.conn_state.load(Ordering::Acquire), conn_state::SIMULATOR);
        let rpm = f32::from_bits(sess.page.slots_bits[slot::RPM].load(Ordering::Relaxed));
        let inj = f32::from_bits(sess.page.slots_bits[slot::INJ_PULSE_MS].load(Ordering::Relaxed));
        assert!(rpm > 100.0, "expected RPM > 100, got {rpm}");
        assert!(inj > 0.5, "expected K7M KWP2000 injection time > 0.5ms, got {inj}");
        sess.stop();
    }

    #[test]
    fn priority_pid_scheduler_respects_active_panel_modes() {
        use session::{
            should_poll_pid, PID_BIT_ECT, PID_BIT_LTFT, PID_BIT_MAP, PID_BIT_RPM, PID_BIT_SPEED,
            PID_BIT_STFT, PID_BIT_TIMING, PID_FLAG_RELAXED,
        };

        // Mask 0 falls back to DEFAULT_PRIORITY_MASK (RPM, MAP, MAF, Speed, TPS every tick)
        assert!(should_poll_pid(0, 1, 0));
        assert!(should_poll_pid(1, 3, 0));
        assert!(should_poll_pid(3, 5, 0));
        assert!(!should_poll_pid(10, 1, 0));

        // Motor mode: Timing/STFT/LTFT/MAP every tick; RPM/Speed degraded to every 8 ticks
        let motor_mask = PID_BIT_MAP | PID_BIT_STFT | PID_BIT_LTFT | PID_BIT_TIMING | PID_BIT_ECT;
        assert!(should_poll_pid(10, 1, motor_mask));
        assert!(should_poll_pid(8, 2, motor_mask));
        assert!(should_poll_pid(9, 3, motor_mask));
        assert!(should_poll_pid(1, 4, motor_mask));
        let rpm_hits = (0..24).filter(|&t| should_poll_pid(0, t, motor_mask)).count();
        let spd_hits = (0..24).filter(|&t| should_poll_pid(3, t, motor_mask)).count();
        assert_eq!(rpm_hits, 3);
        assert_eq!(spd_hits, 3);

        // Acceleration mode: only RPM + Speed every tick
        let accel_mask = PID_BIT_RPM | PID_BIT_SPEED;
        assert!(should_poll_pid(0, 7, accel_mask));
        assert!(should_poll_pid(3, 7, accel_mask));
        assert!((0..24).filter(|&t| should_poll_pid(8, t, accel_mask)).count() == 1);

        // Relaxed (Media) mode: priority PIDs polled every 4 ticks
        let media_mask = PID_FLAG_RELAXED | PID_BIT_RPM | PID_BIT_SPEED;
        assert_eq!((0..16).filter(|&t| should_poll_pid(0, t, media_mask)).count(), 4);
        assert_eq!((0..16).filter(|&t| should_poll_pid(3, t, media_mask)).count(), 4);
    }
}
