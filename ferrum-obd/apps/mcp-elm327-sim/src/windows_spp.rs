use super::{start_drive_cycle_thread, SharedSimEngine};
use mcp_elm327_sim::engine::{SimConfig, SimEngine};
use std::error::Error;
use std::io::{self, Read, Write};
use std::mem::size_of;
use std::net::TcpStream;
use std::os::windows::io::{FromRawSocket, RawSocket};
use std::ptr::{addr_of_mut, null_mut};
use std::sync::atomic::{AtomicBool, Ordering};
use std::thread;
use std::time::Duration;
use windows_sys::core::{BOOL, GUID};
use windows_sys::Win32::Devices::Bluetooth::{
    BluetoothEnableDiscovery, BluetoothEnableIncomingConnections, BluetoothFindFirstRadio,
    BluetoothFindRadioClose, BluetoothIsConnectable, BluetoothIsDiscoverable, AF_BTH,
    BLUETOOTH_FIND_RADIO_PARAMS, BTHPROTO_RFCOMM, NS_BTH, SOCKADDR_BTH,
};
use windows_sys::Win32::Foundation::{CloseHandle, HANDLE};
use windows_sys::Win32::Networking::WinSock::{
    accept, bind, closesocket, getsockname, ioctlsocket, listen, socket, WSACleanup,
    WSAGetLastError, WSASetServiceW, WSAStartup, CSADDR_INFO, FIONBIO, INVALID_SOCKET,
    RNRSERVICE_DELETE, RNRSERVICE_REGISTER, SOCKET, SOCKET_ADDRESS, SOCKET_ERROR, SOCK_STREAM,
    WSADATA, WSAEWOULDBLOCK, WSAQUERYSETW,
};
use windows_sys::Win32::System::Console::{
    SetConsoleCtrlHandler, CTRL_BREAK_EVENT, CTRL_CLOSE_EVENT, CTRL_C_EVENT, CTRL_LOGOFF_EVENT,
    CTRL_SHUTDOWN_EVENT,
};

const SERVICE_NAME: &str = "FerrumOBD Simulator";
const SPP_SERVICE_CLASS: GUID = GUID::from_u128(0x00001101_0000_1000_8000_00805F9B34FB);
const BT_PORT_ANY: u32 = u32::MAX;
static STOP_REQUESTED: AtomicBool = AtomicBool::new(false);

pub(super) fn run() -> Result<(), Box<dyn Error>> {
    let _radio_visibility = RadioVisibility::enable()?;
    let _console_handler = ConsoleHandler::install()?;
    let mut server = SppServer::bind()?;
    let engine = std::sync::Arc::new(std::sync::Mutex::new(SimEngine::new(SimConfig::default())));
    start_drive_cycle_thread(engine.clone());

    println!("FerrumOBD ELM327 SIMULATOR — explicit development/test mode");
    println!("Bluetooth Classic RFCOMM/SPP service: {SERVICE_NAME}");
    println!("The Windows Bluetooth radio is temporarily discoverable while this mode runs.");
    println!("Pair with this PC, then connect to the FerrumOBD Simulator service.");
    println!("This is a test simulator, not a real vehicle or an ELM327 adapter.");
    println!("Press Ctrl+C to stop and remove the Bluetooth service.");

    while !STOP_REQUESTED.load(Ordering::Acquire) {
        match server.accept()? {
            Some(client) => {
                println!("Bluetooth client connected.");
                if let Err(error) = serve_client(client, &engine) {
                    eprintln!("Bluetooth client disconnected with an error: {error}");
                } else {
                    println!("Bluetooth client disconnected.");
                }
            }
            None => thread::sleep(Duration::from_millis(100)),
        }
    }

    Ok(())
}

fn serve_client(mut stream: TcpStream, engine: &SharedSimEngine) -> io::Result<()> {
    stream.set_read_timeout(Some(Duration::from_millis(200)))?;
    let mut input = [0u8; 256];
    let mut command = Vec::with_capacity(64);

    while !STOP_REQUESTED.load(Ordering::Acquire) {
        let count = match stream.read(&mut input) {
            Ok(0) => return Ok(()),
            Ok(count) => count,
            Err(error)
                if error.kind() == io::ErrorKind::WouldBlock
                    || error.kind() == io::ErrorKind::TimedOut =>
            {
                continue;
            }
            Err(error) => return Err(error),
        };

        for &byte in &input[..count] {
            if byte == b'\r' || byte == b'\n' {
                if command.is_empty() {
                    continue;
                }
                let raw_command = String::from_utf8_lossy(&command);
                let (response, delayed) = {
                    let mut engine = engine.lock().map_err(|_| {
                        io::Error::new(io::ErrorKind::Other, "simulator state lock was poisoned")
                    })?;
                    engine.process_command(&raw_command)
                };
                stream.write_all(response.as_bytes())?;
                if let Some(delayed) = delayed {
                    thread::sleep(Duration::from_millis(25));
                    stream.write_all(delayed.as_bytes())?;
                }
                command.clear();
            } else if command.len() < 256 {
                command.push(byte);
            } else {
                return Err(io::Error::new(
                    io::ErrorKind::InvalidData,
                    "Bluetooth command exceeded 256 bytes",
                ));
            }
        }
    }

    Ok(())
}

struct RadioVisibility {
    search: *mut core::ffi::c_void,
    radio: HANDLE,
    changed_discoverability: bool,
    changed_incoming: bool,
}

impl RadioVisibility {
    fn enable() -> io::Result<Self> {
        let params = BLUETOOTH_FIND_RADIO_PARAMS {
            dwSize: size_of::<BLUETOOTH_FIND_RADIO_PARAMS>() as u32,
        };
        let mut radio = null_mut();
        let search = unsafe { BluetoothFindFirstRadio(&params, &mut radio) };
        if search.is_null() {
            return Err(io::Error::last_os_error());
        }
        if radio.is_null() {
            unsafe {
                BluetoothFindRadioClose(search);
            }
            return Err(io::Error::new(
                io::ErrorKind::NotFound,
                "Windows found no Bluetooth radio",
            ));
        }

        let mut visibility = Self {
            search,
            radio,
            changed_discoverability: false,
            changed_incoming: false,
        };

        if unsafe { BluetoothIsDiscoverable(visibility.radio) } == 0 {
            if unsafe { BluetoothEnableDiscovery(visibility.radio, 1) } == 0 {
                return Err(io::Error::new(
                    io::ErrorKind::PermissionDenied,
                    "Windows could not make the Bluetooth radio discoverable",
                ));
            }
            visibility.changed_discoverability = true;
        }

        if unsafe { BluetoothIsConnectable(visibility.radio) } == 0 {
            if unsafe { BluetoothEnableIncomingConnections(visibility.radio, 1) } == 0 {
                return Err(io::Error::new(
                    io::ErrorKind::PermissionDenied,
                    "Windows could not enable incoming Bluetooth connections",
                ));
            }
            visibility.changed_incoming = true;
        }
        Ok(visibility)
    }
}

impl Drop for RadioVisibility {
    fn drop(&mut self) {
        unsafe {
            if self.changed_incoming && BluetoothEnableIncomingConnections(self.radio, 0) == 0 {
                eprintln!("Could not restore the Bluetooth incoming-connection setting.");
            }
            if self.changed_discoverability && BluetoothEnableDiscovery(self.radio, 0) == 0 {
                eprintln!("Could not restore the Bluetooth discoverability setting.");
            }
            CloseHandle(self.radio);
            BluetoothFindRadioClose(self.search);
        }
    }
}

struct ConsoleHandler;

impl ConsoleHandler {
    fn install() -> io::Result<Self> {
        STOP_REQUESTED.store(false, Ordering::Release);
        if unsafe { SetConsoleCtrlHandler(Some(console_ctrl_handler), 1) } == 0 {
            return Err(io::Error::last_os_error());
        }
        Ok(Self)
    }
}

impl Drop for ConsoleHandler {
    fn drop(&mut self) {
        unsafe {
            SetConsoleCtrlHandler(Some(console_ctrl_handler), 0);
        }
    }
}

unsafe extern "system" fn console_ctrl_handler(event: u32) -> BOOL {
    if matches!(
        event,
        CTRL_C_EVENT
            | CTRL_BREAK_EVENT
            | CTRL_CLOSE_EVENT
            | CTRL_LOGOFF_EVENT
            | CTRL_SHUTDOWN_EVENT
    ) {
        STOP_REQUESTED.store(true, Ordering::Release);
        1
    } else {
        0
    }
}

struct WinSock;

impl WinSock {
    fn initialize() -> io::Result<Self> {
        let mut data = WSADATA::default();
        let result = unsafe { WSAStartup(0x0202, &mut data) };
        if result != 0 {
            return Err(io::Error::from_raw_os_error(result));
        }
        Ok(Self)
    }
}

impl Drop for WinSock {
    fn drop(&mut self) {
        unsafe {
            WSACleanup();
        }
    }
}

struct SocketHandle(SOCKET);

impl Drop for SocketHandle {
    fn drop(&mut self) {
        unsafe {
            closesocket(self.0);
        }
    }
}

struct SppServer {
    socket: SocketHandle,
    _winsock: WinSock,
    address: SOCKADDR_BTH,
    registered: bool,
}

impl SppServer {
    fn bind() -> io::Result<Self> {
        let winsock = WinSock::initialize()?;
        let raw_socket = unsafe { socket(AF_BTH as i32, SOCK_STREAM, BTHPROTO_RFCOMM as i32) };
        if raw_socket == INVALID_SOCKET {
            return Err(last_socket_error());
        }
        let socket = SocketHandle(raw_socket);
        let mut address = SOCKADDR_BTH {
            addressFamily: AF_BTH,
            btAddr: 0,
            serviceClassId: SPP_SERVICE_CLASS,
            port: BT_PORT_ANY,
        };

        let bind_result = unsafe {
            bind(
                socket.0,
                (&mut address as *mut SOCKADDR_BTH).cast(),
                size_of::<SOCKADDR_BTH>() as i32,
            )
        };
        if bind_result == SOCKET_ERROR {
            return Err(last_socket_error());
        }

        let mut address_length = size_of::<SOCKADDR_BTH>() as i32;
        let get_name_result = unsafe {
            getsockname(
                socket.0,
                (&mut address as *mut SOCKADDR_BTH).cast(),
                &mut address_length,
            )
        };
        if get_name_result == SOCKET_ERROR {
            return Err(last_socket_error());
        }

        if unsafe { listen(socket.0, 1) } == SOCKET_ERROR {
            return Err(last_socket_error());
        }

        let mut nonblocking = 1u32;
        if unsafe { ioctlsocket(socket.0, FIONBIO, &mut nonblocking) } == SOCKET_ERROR {
            return Err(last_socket_error());
        }

        let mut server = Self {
            socket,
            _winsock: winsock,
            address,
            registered: false,
        };
        server.set_service(RNRSERVICE_REGISTER)?;
        server.registered = true;
        Ok(server)
    }

    fn accept(&mut self) -> io::Result<Option<TcpStream>> {
        let accepted = unsafe { accept(self.socket.0, null_mut(), null_mut()) };
        if accepted != INVALID_SOCKET {
            let stream = unsafe { TcpStream::from_raw_socket(accepted as RawSocket) };
            return Ok(Some(stream));
        }
        let error = unsafe { WSAGetLastError() };
        if error == WSAEWOULDBLOCK {
            Ok(None)
        } else {
            Err(io::Error::from_raw_os_error(error))
        }
    }

    fn set_service(&mut self, operation: i32) -> io::Result<()> {
        let mut class_id = SPP_SERVICE_CLASS;
        let mut service_name: Vec<u16> = SERVICE_NAME
            .encode_utf16()
            .chain(std::iter::once(0))
            .collect();
        let mut address = self.address;
        let mut cs_address = CSADDR_INFO {
            LocalAddr: SOCKET_ADDRESS {
                lpSockaddr: (&mut address as *mut SOCKADDR_BTH).cast(),
                iSockaddrLength: size_of::<SOCKADDR_BTH>() as i32,
            },
            RemoteAddr: SOCKET_ADDRESS {
                lpSockaddr: null_mut(),
                iSockaddrLength: 0,
            },
            iSocketType: SOCK_STREAM,
            iProtocol: BTHPROTO_RFCOMM as i32,
        };
        let mut query = WSAQUERYSETW::default();
        query.dwSize = size_of::<WSAQUERYSETW>() as u32;
        query.lpszServiceInstanceName = service_name.as_mut_ptr();
        query.lpServiceClassId = addr_of_mut!(class_id);
        query.dwNameSpace = NS_BTH;
        query.dwNumberOfCsAddrs = 1;
        query.lpcsaBuffer = &mut cs_address;

        if unsafe { WSASetServiceW(&query, operation, 0) } == SOCKET_ERROR {
            return Err(last_socket_error());
        }
        Ok(())
    }
}

impl Drop for SppServer {
    fn drop(&mut self) {
        if self.registered {
            if let Err(error) = self.set_service(RNRSERVICE_DELETE) {
                eprintln!("Could not remove the Bluetooth service registration: {error}");
            }
        }
    }
}

fn last_socket_error() -> io::Error {
    io::Error::from_raw_os_error(unsafe { WSAGetLastError() })
}
