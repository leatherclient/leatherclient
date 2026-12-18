// Token storage for Microsoft login tokens.
//
// Tokens are kept in plaintext in `user.tuff` (0600 on unix). Before anyone complains:
// Microsoft is stupid and caps Windows Credential Manager entries at 1280 characters
// (smaller than a Minecraft session token), every other launcher/client does this too,
// and we don't need a 3000000000000000000-line workaround to "encrypt" a token that
// any on-device malware running as your user would steal anyway.
//
// `retrieve`/`store`/`delete` are synchronous: file I/O plus, only during
// migration, blocking keyring calls.

use std::path::{Path, PathBuf};
use std::sync::OnceLock;

/// Keyring service used by native builds before the switch to plaintext.
/// Only read once, to migrate existing sign-ins.
const LEGACY_SERVICE: &str = "LeatherClient";

/// Prefix for token records inside `user.tuff`: `token.<uuid>=<json>`.
const TOKEN_PREFIX: &str = "token.";

/// Launcher state directory (`accounts.json`, instances, runtimes). Set once
/// during startup so the token records live next to `accounts.json`.
static LAUNCHER_DIR: OnceLock<PathBuf> = OnceLock::new();

/// Records the launcher state directory. Safe to call more than once; only the
/// first call takes effect.
pub fn init(dir: PathBuf) {
    let _ = LAUNCHER_DIR.set(dir);
}

/// True when running inside a Flatpak sandbox (i.e. the Flathub build).
/// `/.flatpak-info` is the authoritative marker; `FLATPAK_ID` covers the case
/// where that file is not visible for some reason.
fn in_flatpak() -> bool {
    std::env::var_os("FLATPAK_ID").is_some() || Path::new("/.flatpak-info").exists()
}

/// The plaintext store. `user.tuff` also carries first-launch state, so every
/// write here is read-modify-write and never drops unrelated lines.
fn token_file() -> Option<PathBuf> {
    LAUNCHER_DIR.get().map(|dir| dir.join("user.tuff"))
}

fn read_lines(path: &Path) -> Vec<String> {
    std::fs::read_to_string(path)
        .map(|raw| raw.lines().map(str::to_string).collect())
        .unwrap_or_default()
}

fn write_lines(path: &Path, lines: &[String]) -> Result<(), String> {
    if let Some(parent) = path.parent() {
        std::fs::create_dir_all(parent).map_err(|e| e.to_string())?;
    }
    let mut body = lines.join("\n");
    body.push('\n');
    std::fs::write(path, body).map_err(|e| e.to_string())?;

    // Owner read/write only. Best effort - the file is created by us, but be
    // tolerant if the filesystem does not honour the mode.
    #[cfg(unix)]
    {
        use std::os::unix::fs::PermissionsExt;
        let _ = std::fs::set_permissions(path, std::fs::Permissions::from_mode(0o600));
    }
    Ok(())
}

fn token_key(handle: &str) -> String {
    format!("{TOKEN_PREFIX}{handle}")
}

/// Reads `token.<handle>` from the file as raw JSON bytes.
fn read_token_file(path: &Path, handle: &str) -> Option<Vec<u8>> {
    let key = token_key(handle);
    read_lines(path).iter().find_map(|line| {
        let (name, value) = line.split_once('=')?;
        (name.trim() == key && !value.trim().is_empty()).then(|| value.trim().as_bytes().to_vec())
    })
}

/// Writes `token.<handle>` into the file, replacing any previous record and
/// leaving every other line (e.g. `setup_complete=true`) untouched.
fn write_token_file(path: &Path, handle: &str, secret_json: &[u8]) -> Result<(), String> {
    let key = token_key(handle);
    let value = std::str::from_utf8(secret_json)
        .map_err(|_| "Token payload is not valid UTF-8".to_string())?
        .trim()
        .replace('\n', " ");

    let mut lines: Vec<String> = read_lines(path)
        .into_iter()
        .filter(|line| !line.trim().is_empty())
        .filter(|line| {
            line.split_once('=')
                .map_or(true, |(name, _)| name.trim() != key)
        })
        .collect();
    lines.push(format!("{key}={value}"));
    write_lines(path, &lines)
}

fn remove_token_file(path: &Path, handle: &str) {
    let key = token_key(handle);
    if !read_lines(path).iter().any(|line| {
        line.split_once('=')
            .is_some_and(|(name, _)| name.trim() == key)
    }) {
        return;
    }
    let lines: Vec<String> = read_lines(path)
        .into_iter()
        .filter(|line| !line.trim().is_empty())
        .filter(|line| {
            line.split_once('=')
                .map_or(true, |(name, _)| name.trim() != key)
        })
        .collect();
    let _ = write_lines(path, &lines);
}


/// The Flatpak build's old `tokens.json`: a JSON object of `handle -> record`.
fn read_legacy_token_file(handle: &str) -> Option<Vec<u8>> {
    let path = LAUNCHER_DIR.get()?.join("tokens.json");
    let raw = std::fs::read_to_string(path).ok()?;
    let json: String = raw
        .lines()
        .filter(|line| !line.trim_start().starts_with("//"))
        .collect::<Vec<_>>()
        .join("\n");
    let parsed: serde_json::Value = serde_json::from_str(&json).ok()?;
    let value = parsed.get("tokens")?.get(handle)?;
    serde_json::to_vec(value).ok()
}

fn read_legacy_keyring(service: &str, handle: &str) -> Option<Vec<u8>> {
    if in_flatpak() {
        // The sandbox has no access to the Secret Service by design.
        return None;
    }
    let entry = keyring::Entry::new(service, handle).ok()?;
    let password = entry.get_password().ok()?;
    use base64::engine::general_purpose::STANDARD as B64;
    use base64::Engine;
    B64.decode(password).ok()
}

fn delete_legacy_keyring(service: &str, handle: &str) {
    if in_flatpak() {
        return;
    }
    if let Ok(entry) = keyring::Entry::new(service, handle) {
        let _ = entry.delete_password();
    }
}

fn delete_legacy_token_file(handle: &str) {
    let Some(dir) = LAUNCHER_DIR.get() else { return };
    let path = dir.join("tokens.json");
    let Ok(raw) = std::fs::read_to_string(&path) else {
        return;
    };
    let json: String = raw
        .lines()
        .filter(|line| !line.trim_start().starts_with("//"))
        .collect::<Vec<_>>()
        .join("\n");
    let Ok(mut parsed) = serde_json::from_str::<serde_json::Value>(&json) else {
        return;
    };
    let Some(tokens) = parsed.get_mut("tokens").and_then(|t| t.as_object_mut()) else {
        return;
    };
    if tokens.remove(handle).is_none() {
        return;
    }
    if let Ok(body) = serde_json::to_string_pretty(&parsed) {
        let _ = std::fs::write(&path, format!("{body}\n"));
    }
}


pub fn retrieve(handle: &str) -> Option<Vec<u8>> {
    let path = token_file()?;

    if let Some(secret) = read_token_file(&path, handle) {
        return Some(secret);
    }

    // Older builds kept the record elsewhere: first the Flatpak file, then the
    // native keyring. Move whichever is found into `user.tuff`.
    let legacy = read_legacy_token_file(handle)
        .or_else(|| read_legacy_keyring(LEGACY_SERVICE, handle))?;

    if write_token_file(&path, handle, &legacy).is_ok() {
        delete_legacy_token_file(handle);
        delete_legacy_keyring(LEGACY_SERVICE, handle);
    }
    Some(legacy)
}

pub fn store(handle: &str, secret: &[u8]) -> Result<(), String> {
    let path = token_file().ok_or_else(|| "Token storage directory was not initialised".to_string())?;
    write_token_file(&path, handle, secret)?;

    // Drop the old copies so a stale keyring entry can never win later.
    delete_legacy_token_file(handle);
    delete_legacy_keyring(LEGACY_SERVICE, handle);
    Ok(())
}

pub fn delete(handle: &str) {
    if let Some(path) = token_file() {
        remove_token_file(&path, handle);
    }
    delete_legacy_token_file(handle);
    delete_legacy_keyring(LEGACY_SERVICE, handle);
}

/// Older builds split the Microsoft session into three records under fixed
/// service names. Only the native keyring can still hold those, so this is the
/// read path used once when migrating an existing sign-in.
pub fn retrieve_with(service: &str, handle: &str) -> Option<Vec<u8>> {
    read_legacy_keyring(service, handle)
}

pub fn delete_with(service: &str, handle: &str) {
    delete_legacy_keyring(service, handle)
}

#[cfg(test)]
mod tests {
    use super::*;

    // `LAUNCHER_DIR` is a OnceLock, so every case shares one directory.
    #[test]
    fn user_tuff_store_and_legacy_migration() {
        let dir = std::env::temp_dir().join(format!("leather-client-store-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(&dir).unwrap();
        init(dir.clone());

        let path = token_file().unwrap();
        std::fs::write(&path, "setup_complete=true\n").unwrap();

        // 1. Legacy Flatpak file is migrated into user.tuff.
        std::fs::write(
            dir.join("tokens.json"),
            "// warning\n{\"tokens\":{\"uuid-2\":{\"access_token\":\"a\",\"refresh_token\":\"r\",\"expires_at\":7}}}\n",
        )
        .unwrap();
        // serde_json re-orders object keys, so compare parsed values.
        let migrated: serde_json::Value =
            serde_json::from_slice(&retrieve("uuid-2").unwrap()).unwrap();
        assert_eq!(
            migrated,
            serde_json::json!({"access_token":"a","refresh_token":"r","expires_at":7})
        );
        let raw = std::fs::read_to_string(&path).unwrap();
        assert!(raw.contains("token.uuid-2="), "migration missing: {raw}");
        assert!(raw.contains("setup_complete=true"), "lost marker: {raw}");

        // 2. Write / overwrite / read / delete, without dropping other lines.
        let secret = br#"{"access_token":"at","refresh_token":"rt","expires_at":42}"#;
        store("uuid-1", secret).unwrap();
        assert_eq!(retrieve("uuid-1").unwrap(), secret);

        store("uuid-1", br#"{"access_token":"at2","refresh_token":"rt2","expires_at":43}"#).unwrap();
        let raw = std::fs::read_to_string(&path).unwrap();
        assert_eq!(raw.matches("token.uuid-1=").count(), 1, "duplicate: {raw}");
        assert!(raw.contains("setup_complete=true"));

        delete("uuid-1");
        let raw = std::fs::read_to_string(&path).unwrap();
        assert!(raw.contains("setup_complete=true"));
        assert!(!raw.contains("token.uuid-1"));
        assert!(retrieve("uuid-1").is_none());
    }
}
