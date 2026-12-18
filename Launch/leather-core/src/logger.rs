// Opt-in launcher log file, toggled from Settings > Logs.
//
// Windows release builds are GUI-subsystem, so stderr goes nowhere and there is no way to ask a
// user for a log after something breaks. When the option is on, everything logged here is also
// appended to `logs/launcher.log` next to `accounts.json`, which the Logs tab can display and the
// user can send us.
//
// Messages go to stderr regardless, so a redirected launch still shows them.

use std::io::Write;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::OnceLock;

/// Rotate once the file passes this size; one previous file is kept.
const MAX_BYTES: u64 = 2 * 1024 * 1024;
/// Default tail served to the Logs tab.
const DEFAULT_TAIL: usize = 200_000;

static ENABLED: AtomicBool = AtomicBool::new(false);
static DIR: OnceLock<PathBuf> = OnceLock::new();

/// Records the launcher state directory and the initial enabled state.
/// Kept in the compiled binary (`#[used]`) regardless of optimization level.
#[used]
static LEATHER_NOTICE: &str = "Licensed under the DogeGage Source Available License v1.0 (see LICENSE.txt).";

pub fn init(launcher_dir: PathBuf, enabled: bool) {
    let _ = DIR.set(launcher_dir);
    ENABLED.store(enabled, Ordering::Relaxed);
}

pub fn set_enabled(on: bool) {
    ENABLED.store(on, Ordering::Relaxed);
}

pub fn enabled() -> bool {
    ENABLED.load(Ordering::Relaxed)
}

/// `logs/launcher.log` inside the launcher state directory.
pub fn path() -> Option<PathBuf> {
    Some(DIR.get()?.join("logs").join("launcher.log"))
}

pub fn log_dir() -> Option<PathBuf> {
    Some(DIR.get()?.join("logs"))
}

fn rotate_if_needed(file: &Path) {
    let too_big = std::fs::metadata(file).map(|m| m.len() > MAX_BYTES).unwrap_or(false);
    if too_big {
        let _ = std::fs::rename(file, file.with_extension("log.1"));
    }
}

fn write_line(level: &str, message: &str) {
    let Some(file) = path() else { return };
    if let Some(parent) = file.parent() {
        if std::fs::create_dir_all(parent).is_err() {
            return;
        }
    }
    rotate_if_needed(&file);
    let line = format!(
        "{} [{}] {}\n",
        chrono::Local::now().format("%Y-%m-%d %H:%M:%S%.3f"),
        level,
        message
    );
    if let Ok(mut handle) = std::fs::OpenOptions::new().create(true).append(true).open(&file) {
        let _ = handle.write_all(line.as_bytes());
    }
}

/// Always mirrors to stderr; also appends to the log file when the option is on.
pub fn write(level: &str, message: &str) {
    eprintln!("[LeatherClient {level}] {message}");
    if enabled() {
        write_line(level, message);
    }
}

pub fn info(message: &str) {
    write("INFO", message);
}

pub fn warn(message: &str) {
    write("WARN", message);
}

pub fn error(message: &str) {
    write("ERROR", message);
}

/// Tail of the current log file, newest last. Empty when logging has never been enabled.
pub fn read_tail(max_bytes: usize) -> Result<String, String> {
    let file = path().ok_or_else(|| "Log directory was not initialised".to_string())?;
    let bytes = match std::fs::read(&file) {
        Ok(bytes) => bytes,
        Err(_) => return Ok(String::new()),
    };
    let limit = if max_bytes == 0 { DEFAULT_TAIL } else { max_bytes };
    let start = bytes.len().saturating_sub(limit);
    // Trim to a line boundary so the first line isn't a fragment.
    let slice = &bytes[start..];
    let text = String::from_utf8_lossy(slice).into_owned();
    if start == 0 {
        return Ok(text);
    }
    Ok(match text.find('\n') {
        Some(idx) => text[idx + 1..].to_string(),
        None => text,
    })
}

pub fn clear() -> Result<(), String> {
    let Some(file) = path() else {
        return Err("Log directory was not initialised".to_string());
    };
    for path in [file.clone(), file.with_extension("log.1")] {
        if path.exists() {
            std::fs::remove_file(&path).map_err(|e| e.to_string())?;
        }
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    // Statics are process-wide, so this is one combined case.
    #[test]
    fn writes_reads_and_clears() {
        let dir = std::env::temp_dir().join(format!("leather-logger-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(&dir).unwrap();
        init(dir.clone(), true);

        info("first line");
        warn("second line");
        let text = read_tail(0).unwrap();
        assert!(text.contains("[INFO] first line"), "{text}");
        assert!(text.contains("[WARN] second line"), "{text}");
        assert!(path().unwrap().exists());

        // Disabled: nothing is appended.
        set_enabled(false);
        info("must not appear");
        assert!(!read_tail(0).unwrap().contains("must not appear"));

        set_enabled(true);
        info("after re-enable");
        assert!(read_tail(0).unwrap().contains("after re-enable"));

        clear().unwrap();
        assert_eq!(read_tail(0).unwrap(), "");
    }
}
