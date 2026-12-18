//! Tiny persistent string store that replaces the webview's `localStorage` for launcher UI state
//! (linked Discord token, equipped cape, last selected instance, ...).
use std::collections::HashMap;
use std::path::{Path, PathBuf};

fn path(launcher_dir: &Path) -> PathBuf {
    launcher_dir.join("ui_store.json")
}

fn load(launcher_dir: &Path) -> HashMap<String, String> {
    std::fs::read_to_string(path(launcher_dir))
        .ok()
        .and_then(|t| serde_json::from_str(&t).ok())
        .unwrap_or_default()
}

pub fn get(launcher_dir: &Path, key: &str) -> Option<String> {
    load(launcher_dir).remove(key)
}

pub fn set(launcher_dir: &Path, key: &str, value: &str) -> Result<(), String> {
    let mut map = load(launcher_dir);
    map.insert(key.to_string(), value.to_string());
    let json = serde_json::to_string_pretty(&map).map_err(|e| e.to_string())?;
    std::fs::write(path(launcher_dir), json).map_err(|e| e.to_string())
}

pub fn remove(launcher_dir: &Path, key: &str) -> Result<(), String> {
    let mut map = load(launcher_dir);
    map.remove(key);
    let json = serde_json::to_string_pretty(&map).map_err(|e| e.to_string())?;
    std::fs::write(path(launcher_dir), json).map_err(|e| e.to_string())
}
