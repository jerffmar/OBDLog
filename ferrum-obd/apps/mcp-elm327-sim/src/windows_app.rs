use mcp_elm327_sim::engine::{spawn_tcp_simulator_on, SharedSimEngine, SimConfig};
use std::error::Error;
use std::io;
use std::net::{Ipv4Addr, SocketAddr};
#[cfg(windows)]
use std::thread;
use std::time::Instant;
use tokio::runtime::Builder;
use tokio::time::{sleep, Duration};

const DEFAULT_PORT: u16 = 35000;

enum RunMode {
    Tcp(u16),
    BluetoothSpp,
}

fn main() {
    if let Err(error) = run() {
        eprintln!("FerrumOBD simulator error: {error}");
        std::process::exit(1);
    }
}

fn run() -> Result<(), Box<dyn Error>> {
    match parse_mode()? {
        None => Ok(()),
        Some(RunMode::Tcp(port)) => run_tcp(port),
        Some(RunMode::BluetoothSpp) => run_bluetooth_spp(),
    }
}

fn parse_mode() -> Result<Option<RunMode>, Box<dyn Error>> {
    parse_mode_args(std::env::args().skip(1))
}

fn parse_mode_args(
    args: impl IntoIterator<Item = String>,
) -> Result<Option<RunMode>, Box<dyn Error>> {
    let args: Vec<String> = args.into_iter().collect();
    match args.as_slice() {
        [] => Ok(Some(RunMode::Tcp(DEFAULT_PORT))),
        [help] if help == "--help" || help == "-h" => {
            print_help();
            Ok(None)
        }
        [flag] if flag == "--bluetooth-spp" => Ok(Some(RunMode::BluetoothSpp)),
        [flag, port] if flag == "--port" => Ok(Some(RunMode::Tcp(port.parse::<u16>()?))),
        [argument, ..] => Err(format!("invalid argument: {argument}; use --help").into()),
    }
}

fn print_help() {
    println!("FerrumOBD ELM327 Simulator (visible and labelled as a simulator)");
    println!("Usage: ferrum-elm327-sim.exe [--port <port> | --bluetooth-spp | --help]");
    println!("Default: TCP loopback at 127.0.0.1:{DEFAULT_PORT}");
    println!(
        "Bluetooth mode: Windows Classic Bluetooth RFCOMM/SPP service named FerrumOBD Simulator"
    );
}

fn run_tcp(port: u16) -> Result<(), Box<dyn Error>> {
    let address = SocketAddr::from((Ipv4Addr::LOCALHOST, port));
    let runtime = Builder::new_multi_thread()
        .worker_threads(2)
        .enable_all()
        .build()?;
    let (bound_address, engine) =
        runtime.block_on(spawn_tcp_simulator_on(address, SimConfig::default()))?;

    println!("FerrumOBD ELM327 SIMULATOR — explicit development/test mode");
    println!("TCP loopback only; no Bluetooth adapter is claimed or controlled.");
    println!("Connect a TCP-capable OBD client to {bound_address}");
    println!("RPM and vehicle speed change over a 120-second sample drive cycle.");
    println!("Press Ctrl+C to stop.");

    runtime.block_on(run_drive_cycle(engine))?;
    Ok(())
}

#[cfg(windows)]
fn run_bluetooth_spp() -> Result<(), Box<dyn Error>> {
    windows_spp::run()
}

#[cfg(not(windows))]
fn run_bluetooth_spp() -> Result<(), Box<dyn Error>> {
    Err("--bluetooth-spp is available only in the Windows executable".into())
}

async fn run_drive_cycle(engine: SharedSimEngine) -> io::Result<()> {
    let started = Instant::now();
    loop {
        let phase = started.elapsed().as_secs_f32() % 120.0;
        update_engine(&engine, phase)?;
        sleep(Duration::from_millis(200)).await;
    }
}

#[cfg(windows)]
fn start_drive_cycle_thread(engine: SharedSimEngine) {
    thread::spawn(move || {
        let started = Instant::now();
        loop {
            let phase = started.elapsed().as_secs_f32() % 120.0;
            if let Err(error) = update_engine(&engine, phase) {
                eprintln!("Simulator drive cycle stopped: {error}");
                return;
            }
            thread::sleep(Duration::from_millis(200));
        }
    });
}

fn update_engine(engine: &SharedSimEngine, phase: f32) -> io::Result<()> {
    let (rpm, speed, map, coolant, intake) = drive_cycle_values(phase);
    let mut engine = engine
        .lock()
        .map_err(|_| io::Error::new(io::ErrorKind::Other, "simulator state lock was poisoned"))?;
    engine.sim_rpm = rpm;
    engine.sim_speed = speed;
    engine.sim_map = map;
    engine.sim_ect_c = coolant;
    engine.sim_iat_c = intake;
    Ok(())
}

fn drive_cycle_values(phase: f32) -> (u16, u8, u8, i16, i16) {
    if phase < 15.0 {
        (850, 0, 34, 89, 33)
    } else if phase < 65.0 {
        let progress = (phase - 15.0) / 50.0;
        (
            (1400.0 + progress * 4100.0) as u16,
            (progress * 112.0).min(115.0) as u8,
            (48.0 + progress * 47.0) as u8,
            89,
            33,
        )
    } else if phase < 85.0 {
        let progress = (phase - 65.0) / 20.0;
        (2300, (112.0 - progress * 60.0) as u8, 20, 89, 29)
    } else {
        (2150, 68, 52, 89, 33)
    }
}

#[cfg(windows)]
mod windows_spp;

#[cfg(test)]
mod tests {
    use super::{drive_cycle_values, parse_mode_args, RunMode, DEFAULT_PORT};

    #[test]
    fn drive_cycle_covers_idle_acceleration_coast_and_cruise() {
        assert_eq!(drive_cycle_values(0.0), (850, 0, 34, 89, 33));
        assert!(drive_cycle_values(40.0).0 > 1400);
        assert_eq!(drive_cycle_values(75.0).0, 2300);
        assert_eq!(drive_cycle_values(100.0), (2150, 68, 52, 89, 33));
    }

    #[test]
    fn default_mode_stays_on_tcp_loopback() {
        let args = Vec::<String>::new();
        assert!(matches!(
            parse_mode_args(args).unwrap(),
            Some(RunMode::Tcp(DEFAULT_PORT))
        ));
    }

    #[test]
    fn bluetooth_mode_requires_an_explicit_flag() {
        assert!(matches!(
            parse_mode_args(vec!["--bluetooth-spp".to_owned()]).unwrap(),
            Some(RunMode::BluetoothSpp)
        ));
    }
}
