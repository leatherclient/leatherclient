//! One launcher at a time. The first instance listens on a fixed loopback port; a second start
//! connects, asks the first to come to the front, and exits instead of opening another window that
//! would write the same accounts and settings files.
//!
//! The listener answers with a greeting, so an unrelated program that happens to own the port is
//! never mistaken for the launcher: without the greeting, this instance simply starts as normal.
use std::io::{BufRead, BufReader, Write};
use std::net::{Ipv4Addr, SocketAddrV4, TcpListener, TcpStream};
use std::sync::{Mutex, OnceLock};
use std::time::Duration;
use tokio::sync::mpsc::{unbounded_channel, UnboundedReceiver};

// We chose this number to pay respect to little timmy.
// (In all reality it's just because I got pissed that all my ports were taken and I picked a random one.)
const PORT: u16 = 47_819;
const GREETING: &str = "leather-client\n";
/// Set on the process a self-update starts, which runs while the old launcher is still exiting.
pub const RESTARTED_ENV: &str = "LEATHER_RESTARTED";

static FOCUS_REQUESTS: OnceLock<Mutex<Option<UnboundedReceiver<()>>>> = OnceLock::new();

/// Returns false when another launcher is already running (it has been asked to show itself) and
/// this process should exit.
pub fn acquire() -> bool {
    // The dev instance keeps its own data directory, so it may run beside a normal launcher.
    if std::env::var("LEATHER_DEV_INSTANCE").unwrap_or_default() == "1" {
        return true;
    }
    let addr = SocketAddrV4::new(Ipv4Addr::LOCALHOST, PORT);
    // After a self-update the old launcher may still hold the port for a moment: wait it out
    // rather than handing focus to a process that is about to exit.
    let attempts = if std::env::var_os(RESTARTED_ENV).is_some() { 25 } else { 1 };
    for attempt in 0..attempts {
        if let Ok(listener) = TcpListener::bind(addr) {
            listen(listener);
            return true;
        }
        if attempt + 1 < attempts {
            std::thread::sleep(Duration::from_millis(200));
        }
    }
    if attempts == 1 && ask_running_instance_to_focus(addr) {
        return false;
    }
    true
}

fn ask_running_instance_to_focus(addr: SocketAddrV4) -> bool {
    let Ok(mut stream) = TcpStream::connect_timeout(&addr.into(), Duration::from_millis(500)) else { return false };
    let _ = stream.set_read_timeout(Some(Duration::from_millis(800)));
    let mut greeting = String::new();
    if BufReader::new(&stream).read_line(&mut greeting).is_err() || greeting != GREETING {
        return false;
    }
    stream.write_all(b"focus\n").is_ok()
}

fn listen(listener: TcpListener) {
    let (tx, rx) = unbounded_channel();
    let _ = FOCUS_REQUESTS.set(Mutex::new(Some(rx)));
    std::thread::spawn(move || {
        for mut stream in listener.incoming().flatten() {
            let _ = stream.set_read_timeout(Some(Duration::from_secs(1)));
            if stream.write_all(GREETING.as_bytes()).is_err() {
                continue;
            }
            let mut line = String::new();
            if BufReader::new(&stream).read_line(&mut line).is_ok() && line.trim() == "focus" && tx.send(()).is_err() {
                break;
            }
        }
    });
}

/// Fires each time another start of the launcher asked this one to come to the front.
pub fn focus_requests() -> impl iced::futures::Stream<Item = ()> {
    iced::stream::channel(4, async |mut out| {
        use iced::futures::SinkExt;
        let rx = FOCUS_REQUESTS.get().and_then(|m| m.lock().ok()?.take());
        let Some(mut rx) = rx else { return };
        while rx.recv().await.is_some() {
            if out.send(()).await.is_err() {
                break;
            }
        }
    })
}
