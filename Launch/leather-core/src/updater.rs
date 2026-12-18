//! Launcher self-update, compatible with the manifest + signatures the Tauri releases already
//! publish: `latest.json` lists a signed archive per platform; the signature is minisign over the
//! archive bytes and is checked against the same public key every installed launcher trusts.
use serde::Deserialize;
use std::collections::HashMap;
use std::path::PathBuf;

/// Base64 of the minisign public key file (same key as `plugins.updater.pubkey` in Tauri's config).
pub const PUBKEY: &str = "dW50cnVzdGVkIGNvbW1lbnQ6IG1pbmlzaWduIHB1YmxpYyBrZXk6IDZBNjYzNzE3QTNEMzI1QjgKUldTNEpkT2pGemRtYXBpTjkzVURYb0VPUi9TODh5WmtNeDI3Rk9MeGlobFg3YjUzNkFWMU11bkoK";
pub const MANIFEST_URL: &str = "https://github.com/Leather-Client/version/releases/latest/download/latest.json";

#[derive(Debug, Clone, Deserialize)]
struct Platform {
    url: String,
    signature: String,
}

#[derive(Debug, Clone, Deserialize)]
struct Manifest {
    version: String,
    #[serde(default)]
    notes: String,
    #[serde(default)]
    platforms: HashMap<String, Platform>,
}

#[derive(Debug, Clone)]
pub struct Update {
    pub version: String,
    pub notes: String,
    pub url: String,
    pub signature: String,
}

#[derive(Debug, Clone, Deserialize)]
pub struct SecurityNotice {
    #[serde(default)]
    pub active: bool,
    #[serde(default)]
    pub min_safe_version: String,
    #[serde(default)]
    pub severity: String,
    #[serde(default)]
    pub affected: String,
    #[serde(default)]
    pub advisory_id: String,
}

/// Checks `{api_base}/api/security-notice` for an emergency security advisory.
/// Returns `Some` only when `active` is true and `min_safe_version` is newer than `current`.
pub async fn fetch_security_notice(current: &str) -> Option<SecurityNotice> {
    let url = format!("{}/api/security-notice", crate::api_base());
    let client = reqwest::Client::builder()
        .timeout(std::time::Duration::from_secs(6))
        .build()
        .ok()?;
    let res = client
        .get(&url)
        .header("User-Agent", format!("LeatherClient/{current}"))
        .send()
        .await
        .ok()?;
    if !res.status().is_success() {
        return None;
    }
    let notice: SecurityNotice = res.json().await.ok()?;
    if !notice.active {
        return None;
    }
    if !notice.min_safe_version.is_empty() && !is_newer(&notice.min_safe_version, current) {
        return None;
    }
    Some(notice)
}

fn target() -> String {
    let os = match std::env::consts::OS {
        "macos" => "darwin",
        other => other,
    };
    format!("{os}-{}", std::env::consts::ARCH)
}

fn parse_version(v: &str) -> Vec<u64> {
    v.trim_start_matches('v').split(['.', '-', '+']).map(|p| p.parse().unwrap_or(0)).collect()
}

/// True when `latest` is a higher version than `current`.
pub fn is_newer(latest: &str, current: &str) -> bool {
    let (a, b) = (parse_version(latest), parse_version(current));
    let n = a.len().max(b.len());
    for i in 0..n {
        let (x, y) = (a.get(i).copied().unwrap_or(0), b.get(i).copied().unwrap_or(0));
        if x != y {
            return x > y;
        }
    }
    false
}

pub fn is_flatpak() -> bool {
    std::env::var_os("FLATPAK_ID").is_some()
}

/// Whether this install can update itself (Flatpak and package installs are updated by their manager).
pub fn self_update_supported() -> bool {
    if is_flatpak() {
        return false;
    }
    match std::env::consts::OS {
        "linux" => std::env::var_os("APPIMAGE").is_some(),
        "windows" => true,
        _ => false,
    }
}

pub async fn check(current: &str) -> Result<Option<Update>, String> {
    let res = reqwest::Client::new()
        .get(MANIFEST_URL)
        .header("User-Agent", "LeatherClient-Launcher")
        .send()
        .await
        .map_err(|e| e.to_string())?;
    if !res.status().is_success() {
        return Err(format!("Update server returned {}", res.status().as_u16()));
    }
    let manifest: Manifest = res.json().await.map_err(|e| format!("Invalid update manifest: {e}"))?;
    if !is_newer(&manifest.version, current) {
        return Ok(None);
    }
    let platform = manifest
        .platforms
        .get(&target())
        .ok_or_else(|| format!("No update is published for {}.", target()))?;
    Ok(Some(Update {
        version: manifest.version,
        notes: manifest.notes,
        url: platform.url.clone(),
        signature: platform.signature.clone(),
    }))
}

fn verify(bytes: &[u8], signature_b64: &str) -> Result<(), String> {
    use base64::Engine;
    let b64 = base64::engine::general_purpose::STANDARD;
    let decode = |s: &str| -> Result<String, String> {
        String::from_utf8(b64.decode(s.trim()).map_err(|e| e.to_string())?).map_err(|e| e.to_string())
    };
    let key = minisign_verify::PublicKey::decode(decode(PUBKEY)?.trim()).map_err(|e| format!("Bad public key: {e}"))?;
    let sig = minisign_verify::Signature::decode(decode(signature_b64)?.trim()).map_err(|e| format!("Bad signature: {e}"))?;
    key.verify(bytes, &sig, true).map_err(|e| format!("Update signature check failed: {e}"))
}

/// Downloads the update, verifies its signature, and installs it. On success the caller should exit
/// so the new version can take over (the installer / replaced AppImage is already relaunching it).
pub async fn install(update: &Update) -> Result<(), String> {
    let bytes = reqwest::Client::new()
        .get(&update.url)
        .header("User-Agent", "LeatherClient-Launcher")
        .send()
        .await
        .map_err(|e| e.to_string())?
        .error_for_status()
        .map_err(|e| e.to_string())?
        .bytes()
        .await
        .map_err(|e| e.to_string())?;
    verify(&bytes, &update.signature)?;
    tokio::task::spawn_blocking(move || apply(&bytes)).await.map_err(|e| e.to_string())?
}

#[cfg(target_os = "linux")]
fn apply(bytes: &[u8]) -> Result<(), String> {
    use std::io::Read;
    use std::os::unix::fs::PermissionsExt;
    let mut archive = tar::Archive::new(flate2::read::GzDecoder::new(bytes));
    let mut image = None;
    for entry in archive.entries().map_err(|e| e.to_string())? {
        let mut entry = entry.map_err(|e| e.to_string())?;
        let name = entry.path().map_err(|e| e.to_string())?.to_string_lossy().to_string();
        if name.ends_with(".AppImage") || image.is_none() {
            let mut buf = Vec::new();
            entry.read_to_end(&mut buf).map_err(|e| e.to_string())?;
            image = Some(buf);
        }
    }
    let image = image.ok_or("The update archive was empty.")?;

    if let Some(appimage_env) = std::env::var_os("APPIMAGE") {
        let target = PathBuf::from(appimage_env);
        let staged = target.with_extension("update");
        std::fs::write(&staged, image).map_err(|e| format!("Could not write the update: {e}"))?;
        std::fs::set_permissions(&staged, std::fs::Permissions::from_mode(0o755)).map_err(|e| e.to_string())?;
        std::fs::rename(&staged, &target).map_err(|e| format!("Could not replace the AppImage: {e}"))?;
        std::process::Command::new(&target)
            .env("LEATHER_RESTARTED", "1")
            .spawn()
            .map_err(|e| format!("Updated, but could not restart: {e}"))?;
        return Ok(());
    }

    // Non-AppImage Linux install (.deb / .rpm / local binary): save the verified AppImage
    // into Downloads so the user has the latest signed build without touching system paths.
    let dl_dir = dirs::download_dir()
        .or_else(dirs::home_dir)
        .unwrap_or_else(std::env::temp_dir);
    let _ = std::fs::create_dir_all(&dl_dir);
    let dest = dl_dir.join("LeatherClient-latest.AppImage");
    std::fs::write(&dest, image).map_err(|e| format!("Could not save AppImage: {e}"))?;
    std::fs::set_permissions(&dest, std::fs::Permissions::from_mode(0o755)).map_err(|e| e.to_string())?;
    let _ = open::that(&dl_dir);
    Ok(())
}

#[cfg(target_os = "windows")]
fn apply(bytes: &[u8]) -> Result<(), String> {
    use std::io::{Cursor, Read};
    let mut zip = zip::ZipArchive::new(Cursor::new(bytes)).map_err(|e| e.to_string())?;
    let dir = std::env::temp_dir().join("leather-update");
    std::fs::create_dir_all(&dir).map_err(|e| e.to_string())?;
    let mut installer: Option<PathBuf> = None;
    for i in 0..zip.len() {
        let mut f = zip.by_index(i).map_err(|e| e.to_string())?;
        let name = f.name().map_err(|e| e.to_string())?.to_string();
        if name.ends_with(".exe") || name.ends_with(".msi") {
            let mut buf = Vec::new();
            f.read_to_end(&mut buf).map_err(|e| e.to_string())?;
            let path = dir.join(std::path::Path::new(&name).file_name().ok_or("Bad installer name")?);
            std::fs::write(&path, buf).map_err(|e| e.to_string())?;
            installer = Some(path);
        }
    }
    let installer = installer.ok_or("The update archive did not contain an installer.")?;
    // Same switches the Tauri updater used for the NSIS installer: passive UI, relaunch afterwards.
    std::process::Command::new(&installer).args(["/P", "/R", "/UPDATE"]).spawn().map_err(|e| e.to_string())?;
    Ok(())
}

#[cfg(not(any(target_os = "linux", target_os = "windows")))]
fn apply(_bytes: &[u8]) -> Result<(), String> {
    Err("Automatic updates are not available on this platform yet.".to_string())
}

#[cfg(test)]
mod tests {
    use super::is_newer;

    #[test]
    fn compares_versions_numerically() {
        assert!(is_newer("1.1.6", "1.1.5"));
        assert!(is_newer("1.10.0", "1.9.9"));
        assert!(is_newer("v2.0", "1.9.9"));
        assert!(!is_newer("1.1.5", "1.1.5"));
        assert!(!is_newer("1.1.4", "1.1.5"));
    }
}
