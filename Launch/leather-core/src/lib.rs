
// Yes, this file is ~6,400 lines long. It works, don't waste your time refactoring it, Ctrl+F works for a reason buddy.

use std::collections::HashMap;
pub mod beta;
pub mod crash_analysis;
pub mod logger;
pub mod secret_store;
pub mod kv;
pub mod modrinth;
pub mod modmeta;
pub mod launch;
pub mod shim;
pub mod mod_signing;
pub mod updater;
use discord_rich_presence::{activity, DiscordIpc, DiscordIpcClient};
use futures::stream::{self, StreamExt};
use serde::{Deserialize, Serialize};
use sha1::{Digest, Sha1};
use std::fs;
use std::io::{self, Write};
use std::path::{Component, Path, PathBuf};
use std::process::{Child, Command, Stdio};
use std::sync::{Arc, Mutex};
use crate::shim::{AppHandle, State};


pub struct AppState {
    pub game_process: Arc<Mutex<Option<Child>>>,
    #[cfg(target_os = "windows")]
    pub game_job: GameJob,
    pub launcher_dir: PathBuf,
    pub discord_rpc: Arc<Mutex<Option<DiscordIpcClient>>>,
    pub discord_activity: Mutex<(String, String)>,
    // Backfills any Instance Manager window opened after logs were already emitted,
    // since emit_all only reaches windows that are alive and listening at emit time.
    pub console_log_buffer: Arc<Mutex<HashMap<String, Vec<String>>>>,
    pub nvidia_gpu_cached: Arc<Mutex<Option<bool>>>,
}

#[cfg(target_os = "windows")]
pub struct GameJob(isize);

#[cfg(target_os = "windows")]
pub fn make_game_borderless(game_pid: u32) {
    use windows_sys::Win32::Foundation::{BOOL, HWND, LPARAM, RECT};
    use windows_sys::Win32::Graphics::Gdi::{
        GetMonitorInfoW, MonitorFromWindow, MONITORINFO, MONITOR_DEFAULTTONEAREST,
    };
    use windows_sys::Win32::UI::Input::KeyboardAndMouse::{GetAsyncKeyState, VK_F11};
    use windows_sys::Win32::UI::WindowsAndMessaging::{
        EnumWindows, GetWindowLongPtrW, GetWindowRect, GetWindowThreadProcessId, IsWindow,
        IsWindowVisible, SetWindowLongPtrW, SetWindowPos, GWL_STYLE, SWP_FRAMECHANGED,
        SWP_NOACTIVATE, SWP_NOOWNERZORDER, SWP_NOZORDER, SWP_SHOWWINDOW, WS_MAXIMIZE, WS_MINIMIZE,
        WS_OVERLAPPEDWINDOW, WS_POPUP, WS_VISIBLE,
    };

    struct Search {
        pid: u32,
        hwnd: HWND,
    }

    unsafe extern "system" fn find_window(hwnd: HWND, lparam: LPARAM) -> BOOL {
        let search = &mut *(lparam as *mut Search);
        let mut pid = 0;
        GetWindowThreadProcessId(hwnd, &mut pid);
        if pid == search.pid && IsWindowVisible(hwnd) != 0 {
            search.hwnd = hwnd;
            return 0;
        }
        1
    }

    std::thread::spawn(move || {
        for _ in 0..240 {
            let mut search = Search {
                pid: game_pid,
                hwnd: 0,
            };
            unsafe { EnumWindows(Some(find_window), &mut search as *mut Search as LPARAM) };
            if search.hwnd != 0 {
                // Let LWJGL finish its initial resize before replacing the frame.
                std::thread::sleep(std::time::Duration::from_millis(500));
                unsafe {
                    let style = GetWindowLongPtrW(search.hwnd, GWL_STYLE) as u32;
                    let mut windowed_rect: RECT = std::mem::zeroed();
                    GetWindowRect(search.hwnd, &mut windowed_rect);
                    // Keep this as an ordinary borderless window. WS_POPUP makes Discord
                    // switch away from its working windowed overlay path when Minecraft focuses.
                    let borderless = (style
                        & !(WS_OVERLAPPEDWINDOW | WS_POPUP | WS_MAXIMIZE | WS_MINIMIZE))
                        | WS_VISIBLE;
                    SetWindowLongPtrW(search.hwnd, GWL_STYLE, borderless as isize);

                    let resize_to_monitor = |hwnd| {
                        let monitor = MonitorFromWindow(hwnd, MONITOR_DEFAULTTONEAREST);
                        let mut info: MONITORINFO = std::mem::zeroed();
                        info.cbSize = std::mem::size_of::<MONITORINFO>() as u32;
                        if monitor != 0 && GetMonitorInfoW(monitor, &mut info) != 0 {
                            let area = info.rcMonitor;
                            SetWindowPos(
                                hwnd,
                                0,
                                area.left,
                                area.top,
                                area.right - area.left,
                                area.bottom - area.top,
                                SWP_FRAMECHANGED
                                    | SWP_NOACTIVATE
                                    | SWP_NOOWNERZORDER
                                    | SWP_NOZORDER
                                    | SWP_SHOWWINDOW,
                            );
                        }
                    };
                    resize_to_monitor(search.hwnd);

                    let mut is_borderless = true;
                    let mut f11_was_down = false;
                    while IsWindow(search.hwnd) != 0 {
                        let f11_is_down = GetAsyncKeyState(VK_F11 as i32) < 0;
                        if f11_is_down && !f11_was_down {
                            is_borderless = !is_borderless;
                            if is_borderless {
                                SetWindowLongPtrW(search.hwnd, GWL_STYLE, borderless as isize);
                                resize_to_monitor(search.hwnd);
                            } else {
                                SetWindowLongPtrW(search.hwnd, GWL_STYLE, style as isize);
                                SetWindowPos(
                                    search.hwnd,
                                    0,
                                    windowed_rect.left,
                                    windowed_rect.top,
                                    windowed_rect.right - windowed_rect.left,
                                    windowed_rect.bottom - windowed_rect.top,
                                    SWP_FRAMECHANGED
                                        | SWP_NOACTIVATE
                                        | SWP_NOOWNERZORDER
                                        | SWP_NOZORDER
                                        | SWP_SHOWWINDOW,
                                );
                            }
                        }
                        f11_was_down = f11_is_down;
                        std::thread::sleep(std::time::Duration::from_millis(20));
                    }
                }
                break;
            }
            std::thread::sleep(std::time::Duration::from_millis(250));
        }
    });
}

#[cfg(target_os = "windows")]
impl GameJob {
    fn new() -> Result<Self, String> {
        use windows_sys::Win32::System::JobObjects::{
            CreateJobObjectW, JobObjectExtendedLimitInformation, SetInformationJobObject,
            JOBOBJECT_EXTENDED_LIMIT_INFORMATION, JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE,
        };

        unsafe {
            let handle = CreateJobObjectW(std::ptr::null(), std::ptr::null());
            if handle == 0 {
                return Err(format!(
                    "Failed to create Minecraft process job: {}",
                    std::io::Error::last_os_error()
                ));
            }
            let mut info: JOBOBJECT_EXTENDED_LIMIT_INFORMATION = std::mem::zeroed();
            info.BasicLimitInformation.LimitFlags = JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE;
            if SetInformationJobObject(
                handle,
                JobObjectExtendedLimitInformation,
                &info as *const _ as *const _,
                std::mem::size_of_val(&info) as u32,
            ) == 0
            {
                windows_sys::Win32::Foundation::CloseHandle(handle);
                return Err(format!(
                    "Failed to configure Minecraft process job: {}",
                    std::io::Error::last_os_error()
                ));
            }
            Ok(Self(handle))
        }
    }

    fn assign(&self, child: &Child) -> Result<(), String> {
        use std::os::windows::io::AsRawHandle;
        use windows_sys::Win32::System::JobObjects::AssignProcessToJobObject;
        if unsafe { AssignProcessToJobObject(self.0, child.as_raw_handle() as isize) } == 0 {
            return Err(format!(
                "Failed to bind Minecraft to launcher lifetime: {}",
                std::io::Error::last_os_error()
            ));
        }
        Ok(())
    }
}

#[cfg(target_os = "windows")]
impl Drop for GameJob {
    fn drop(&mut self) {
        unsafe {
            windows_sys::Win32::Foundation::CloseHandle(self.0);
        }
    }
}

// Platform-specific bits Mojang's launch spec expects the launcher to fill in itself: the java
// binary name, the classpath separator, and the "os.name" string used in library/argument rules.
pub fn java_exe_name() -> &'static str {
    if cfg!(target_os = "windows") {
        "java.exe"
    } else {
        "java"
    }
}

pub fn java_executable(java_dir: &Path) -> PathBuf {
    #[cfg(target_os = "macos")]
    {
        let bundled = java_dir.join("Contents/Home/bin/java");
        if bundled.exists() {
            return bundled;
        }
    }
    java_dir.join("bin").join(java_exe_name())
}

pub fn classpath_separator() -> &'static str {
    if cfg!(target_os = "windows") {
        ";"
    } else {
        ":"
    }
}

pub fn native_os_name() -> &'static str {
    if cfg!(target_os = "windows") {
        "windows"
    } else if cfg!(target_os = "macos") {
        "osx"
    } else {
        "linux"
    }
}

// Extension natives ship under inside the per-OS classifier jars (legacy pre-1.19 LWJGL layout).
pub fn native_lib_extension() -> &'static str {
    if cfg!(target_os = "windows") {
        "dll"
    } else if cfg!(target_os = "macos") {
        "dylib"
    } else {
        "so"
    }
}

// Set from dev_settings.json (Dev tab "Use local server") - only ever true in dev-mode builds.
pub static DEV_LOCAL_API: std::sync::atomic::AtomicBool = std::sync::atomic::AtomicBool::new(false);

// Capri yelled at me for rude comments, no more
pub fn api_base() -> String {
    const USE_LOCAL_API: bool = false;
    if USE_LOCAL_API || DEV_LOCAL_API.load(std::sync::atomic::Ordering::Relaxed) {
        "http://127.0.0.1:3000".to_string()
    } else {
        "https://api.leatherclient.net".to_string()
    }
}

// Shared by every on-disk config file (settings.json, accounts.json, instances.json) - all of
// them used to hand-roll the identical "read -> parse with fallback default" / "serialize ->
// write pretty JSON" pair.
pub fn load_json<T: serde::de::DeserializeOwned + Default>(path: &PathBuf) -> T {
    fs::read_to_string(path)
        .ok()
        .and_then(|text| serde_json::from_str(&text).ok())
        .unwrap_or_default()
}

pub fn save_json<T: Serialize>(path: &PathBuf, value: &T, what: &str) -> Result<(), String> {
    let json = serde_json::to_string_pretty(value)
        .map_err(|e| format!("Failed to serialize {}: {}", what, e))?;
    fs::write(path, json).map_err(|e| format!("Failed to write {}: {}", what, e))
}

pub fn safe_component(value: &str, what: &str) -> Result<(), String> {
    if value.is_empty() || value.ends_with('.') || value.ends_with(' ') {
        return Err(format!("Invalid {}", what));
    }
    let mut components = Path::new(value).components();
    match (components.next(), components.next()) {
        (Some(Component::Normal(_)), None) => Ok(()),
        _ => Err(format!("Invalid {}", what)),
    }
}

// please no zero days here i beg of you god
/// Joins `rel` onto `base`, refusing anything that isn't a plain relative path made of
/// normal components (no `..`, no absolute paths, no root/prefix). Used for zip entry
/// names and modpack-index file paths, which come from a file an attacker can craft, so
/// `base.join(rel)` alone is not safe - this is what stops a malicious modpack writing
/// outside the instance folder (zip-slip).
pub fn safe_join(base: &Path, rel: &str) -> Option<PathBuf> {
    if rel.is_empty() {
        return None;
    }
    let mut out = base.to_path_buf();
    for component in Path::new(rel).components() {
        match component {
            Component::Normal(part) => out.push(part),
            _ => return None, // ParentDir ("..", or "." which is just a no-op we can also drop), RootDir, Prefix, CurDir
        }
    }
    Some(out)
}

pub fn instance_dir(state: &State<'_, AppState>, instance_id: &str) -> Result<PathBuf, String> {
    safe_component(instance_id, "instance id")?;
    if !load_instances(&state.launcher_dir)
        .instances
        .iter()
        .any(|i| i.id == instance_id)
    {
        return Err("Instance not found".to_string());
    }
    Ok(state.launcher_dir.join("instances").join(instance_id))
}

pub fn safe_instance_file(
    state: &State<'_, AppState>,
    instance_id: &str,
    folder: &str,
    filename: &str,
) -> Result<PathBuf, String> {
    safe_component(folder, "folder")?;
    safe_component(filename, "filename")?;
    Ok(instance_dir(state, instance_id)?
        .join(folder)
        .join(filename))
}

/// Mods and other instance files are only ever fetched from Modrinth's CDN. The webview supplies
/// the URL, so without this a compromised page (or a bad API response) could make the launcher
/// download any jar from any host into the mods folder, where the game runs it.
pub fn validate_mod_host(url: &str) -> Result<(), String> {
    let host = reqwest::Url::parse(url)
        .ok()
        .and_then(|u| u.host_str().map(|h| h.to_ascii_lowercase()))
        .unwrap_or_default();
    if host == "cdn.modrinth.com" {
        Ok(())
    } else {
        Err(format!("Downloads are only allowed from cdn.modrinth.com, not {}", host))
    }
}

pub fn validate_https_url(url: &str) -> Result<(), String> {
    let parsed = reqwest::Url::parse(url).map_err(|_| "Invalid download URL".to_string())?;
    if parsed.scheme() != "https" || !parsed.username().is_empty() || parsed.password().is_some() {
        return Err("Downloads must use HTTPS".to_string());
    }
    Ok(())
}

pub async fn response_bytes_limited(
    response: reqwest::Response,
    max: usize,
) -> Result<Vec<u8>, String> {
    let response = response.error_for_status().map_err(|e| e.to_string())?;
    if response.content_length().unwrap_or(0) > max as u64 {
        return Err("Download is too large".to_string());
    }
    let mut bytes = Vec::new();
    let mut stream = response.bytes_stream();
    while let Some(chunk) = stream.next().await {
        let chunk = chunk.map_err(|e| e.to_string())?;
        if bytes.len().saturating_add(chunk.len()) > max {
            return Err("Download is too large".to_string());
        }
        bytes.extend_from_slice(&chunk);
    }
    Ok(bytes)
}

#[cfg(test)]
mod security_tests {
    use super::*;

    #[test]
    fn rejects_path_traversal_and_insecure_downloads() {
        assert!(safe_component("file.jar", "filename").is_ok());
        assert!(safe_component("../file.jar", "filename").is_err());
        assert!(safe_component("folder/file.jar", "filename").is_err());
        assert!(safe_component("..", "instance id").is_err());
        assert!(safe_component(".. ", "instance id").is_err());
        assert!(safe_component("name.", "instance id").is_err());
        assert!(validate_https_url("https://cdn.example/file.jar").is_ok());
        assert!(validate_https_url("http://cdn.example/file.jar").is_err());
        assert!(validate_https_url("https://user:pass@cdn.example/file.jar").is_err());
    }

    #[test]
    fn mod_downloads_are_limited_to_modrinths_cdn() {
        assert!(validate_mod_host("https://cdn.modrinth.com/data/x/versions/y/a.jar").is_ok());
        assert!(validate_mod_host("https://CDN.MODRINTH.COM/a.jar").is_ok());
        assert!(validate_mod_host("https://evil.test/a.jar").is_err());
        assert!(validate_mod_host("https://cdn.modrinth.com.evil.test/a.jar").is_err());
        assert!(validate_mod_host("https://evil.test/cdn.modrinth.com/a.jar").is_err());
        assert!(validate_mod_host("not a url").is_err());
    }

    fn pack_file(url: &str, hash: bool) -> ModrinthIndexFile {
        ModrinthIndexFile {
            path: "mods/a.jar".to_string(),
            downloads: vec![url.to_string()],
            hashes: hash.then(|| HashMap::from([("sha1".to_string(), "abc".to_string())])),
        }
    }

    #[test]
    fn modpack_files_outside_modrinth_or_without_checksum_need_approval() {
        assert!(pack_file_problem(&pack_file("https://cdn.modrinth.com/data/x/a.jar", true)).is_none());
        assert!(pack_file_problem(&pack_file("https://github.com/o/r/releases/a.jar", true)).is_none());
        assert!(pack_file_problem(&pack_file("https://example.com/a.jar", true)).is_some());
        assert!(pack_file_problem(&pack_file("http://cdn.modrinth.com/a.jar", true)).is_some());
        assert!(pack_file_problem(&pack_file("https://cdn.modrinth.com/a.jar", false)).is_some());
        assert!(pack_file_problem(&pack_file("https://cdn.modrinth.com.evil.test/a.jar", true)).is_some());
    }
}

#[derive(Serialize, Deserialize, Clone, Debug)]
#[serde(default)]
pub struct LauncherSettings {
    pub max_memory_mb: u32,
    pub java_args: String,
    pub close_launcher_on_play: bool,
    pub hacker_mode: bool,
    pub discord_overlay_enabled: bool,
    pub gpu_rendering: bool,
    pub logging_enabled: bool,
    pub start_maximized: bool,
    pub mods_page_enabled: bool,
    /// Playing from the Instances list opens that instance's Instance Manager window. Off by default:
    /// the game just launches, with progress shown in the main window.
    pub open_manager_on_launch: bool,
    /// Open the Instance Manager inside the main window. Off opens it in its own window.
    pub embedded_instance_manager: bool,
    /// Hide the Overview tab in the Instance Manager.
    pub disable_instance_manager_overview: bool,
    /// Show the two latest news cards on the Play home screen.
    pub show_home_news: bool,
    /// Put the Instance Manager's instance header and Launch actions at the bottom.
    pub instance_manager_header_bottom: bool,
    pub appearance: Appearance,
}

/// Launcher personalisation (Settings > Launcher). Colours are `#rrggbb`; enum-like fields are strings
/// so unknown values from a newer launcher fall back to the default instead of failing to load.
#[derive(Serialize, Deserialize, Clone, Debug, PartialEq)]
#[serde(default)]
pub struct Appearance {
    pub accent: String,
    /// "solid", "gradient" or "image".
    pub background: String,
    pub background_color: String,
    pub gradient_to: String,
    pub gradient_angle: u32,
    pub background_image: String,
    /// How much the background image is darkened, 0.0 to 0.95.
    pub background_dim: f32,
    /// Multiplier on panel and card opacity, 0.0 to 2.0.
    pub surface_opacity: f32,
    /// Multiplier on corner radii, 0.0 (square) to 2.0.
    pub roundness: f32,
    /// Interface scale, 0.8 to 1.25.
    pub ui_scale: f32,
    /// "comfortable" or "compact".
    pub density: String,
    /// "full", "compact" or "icons".
    pub sidebar: String,
    pub animations: bool,
    /// In-game (Leather Companion) menus follow the launcher look; the `companion_*` values below are
    /// used when this is off (and `companion_backdrop`, which the launcher has no equivalent of, always).
    pub companion_match: bool,
    pub companion_accent: String,
    pub companion_panel: String,
    /// 0.0 to 1.0.
    pub companion_opacity: f32,
    /// Pixels, 0 to 16.
    pub companion_radius: u32,
    pub companion_backdrop: bool,
    pub companion_animations: bool,
    /// 0.8 to 1.3.
    pub companion_font_scale: f32,
}

/// The in-game theme handed to Leather Companion, resolved from the launcher look or the overrides.
#[derive(Clone, Debug, PartialEq)]
pub struct CompanionTheme {
    pub accent: String,
    pub panel: String,
    pub opacity: f32,
    pub radius: u32,
    pub backdrop: bool,
    pub animations: bool,
    pub font_scale: f32,
}

/// `#rrggbb` (lower case) if `s` is a 3- or 6-digit hex colour, else `None`.
fn normalize_hex(s: &str) -> Option<String> {
    let h = s.trim().trim_start_matches('#');
    let h: String = match h.len() {
        3 => h.chars().flat_map(|c| [c, c]).collect(),
        6 => h.to_string(),
        _ => return None,
    };
    h.chars().all(|c| c.is_ascii_hexdigit()).then(|| format!("#{}", h.to_ascii_lowercase()))
}

impl Appearance {
    pub fn companion_theme(&self) -> CompanionTheme {
        let d = Appearance::default();
        let hex = |s: &str, fallback: &str| normalize_hex(s).unwrap_or_else(|| fallback.to_string());
        if self.companion_match {
            CompanionTheme {
                accent: hex(&self.accent, &d.accent),
                panel: hex(&self.background_color, &d.background_color),
                opacity: (d.companion_opacity * self.surface_opacity).clamp(0.0, 1.0),
                radius: (8.0 * self.roundness).round().clamp(0.0, 16.0) as u32,
                backdrop: self.companion_backdrop,
                animations: self.animations,
                font_scale: self.ui_scale.clamp(0.8, 1.3),
            }
        } else {
            CompanionTheme {
                accent: hex(&self.companion_accent, &d.companion_accent),
                panel: hex(&self.companion_panel, &d.companion_panel),
                opacity: self.companion_opacity.clamp(0.0, 1.0),
                radius: self.companion_radius.min(16),
                backdrop: self.companion_backdrop,
                animations: self.companion_animations,
                font_scale: self.companion_font_scale.clamp(0.8, 1.3),
            }
        }
    }
}

impl CompanionTheme {
    /// The `-Dleather.theme.*` JVM properties Leather Companion reads. Values are hex, numbers or
    /// booleans only, so nothing here needs quoting.
    pub fn jvm_args(&self) -> Vec<String> {
        vec![
            format!("-Dleather.theme.accent={}", self.accent),
            format!("-Dleather.theme.panel={}", self.panel),
            format!("-Dleather.theme.opacity={:.2}", self.opacity),
            format!("-Dleather.theme.radius={}", self.radius),
            format!("-Dleather.theme.backdrop={}", self.backdrop),
            format!("-Dleather.theme.animations={}", self.animations),
            format!("-Dleather.theme.fontScale={:.2}", self.font_scale),
            "-Dleather.theme.source=launcher".to_string(),
        ]
    }
}

impl Default for Appearance {
    fn default() -> Self {
        Self {
            accent: "#d99a4e".into(),
            background: "solid".into(),
            background_color: "#0d0e11".into(),
            gradient_to: "#1a1206".into(),
            gradient_angle: 135,
            background_image: String::new(),
            background_dim: 0.6,
            surface_opacity: 1.0,
            roundness: 1.0,
            ui_scale: 1.0,
            density: "comfortable".into(),
            sidebar: "full".into(),
            animations: true,
            companion_match: true,
            companion_accent: "#d99a4e".into(),
            companion_panel: "#101114".into(),
            companion_opacity: 0.85,
            companion_radius: 8,
            companion_backdrop: true,
            companion_animations: true,
            companion_font_scale: 1.0,
        }
    }
}

impl Default for LauncherSettings {
    fn default() -> Self {
        Self {
            max_memory_mb: 4096,
            java_args: String::new(),
            close_launcher_on_play: false,
            hacker_mode: false,
            discord_overlay_enabled: false,
            gpu_rendering: false,
            logging_enabled: false,
            start_maximized: true,
            mods_page_enabled: true,
            open_manager_on_launch: false,
            embedded_instance_manager: true,
            disable_instance_manager_overview: false,
            show_home_news: true,
            instance_manager_header_bottom: false,
            appearance: Appearance::default(),
        }
    }
}

pub fn load_settings(launcher_dir: &PathBuf) -> LauncherSettings {
    load_json(&launcher_dir.join("settings.json"))
}

#[test]
pub fn companion_theme_args_are_sanitized() {
    let mut a = Appearance::default();
    a.accent = "\"; rm -rf".into();
    a.ui_scale = 5.0;
    let args = a.companion_theme().jvm_args();
    assert!(args.contains(&"-Dleather.theme.accent=#d99a4e".to_string()));
    assert!(args.contains(&"-Dleather.theme.fontScale=1.30".to_string()));
    assert!(args.contains(&"-Dleather.theme.source=launcher".to_string()));
    assert!(args.iter().all(|x| !x.contains(' ') && !x.contains('"')));
    a.companion_match = false;
    a.companion_panel = "ABC".into();
    a.companion_radius = 40;
    let t = a.companion_theme();
    assert_eq!((t.panel.as_str(), t.radius), ("#aabbcc", 16));
    let old: LauncherSettings = serde_json::from_str("{\"max_memory_mb\":2048}").unwrap();
    assert!(!old.open_manager_on_launch && old.embedded_instance_manager && old.appearance.companion_match);
}

#[test]
pub fn hacker_mode_settings_are_backward_compatible() {
    let old: LauncherSettings = serde_json::from_str("{}").unwrap();
    assert!(!old.hacker_mode);
    assert!(!old.discord_overlay_enabled);
    let enabled: LauncherSettings =
        serde_json::from_str("{\"hacker_mode\":true,\"discord_overlay_enabled\":true}").unwrap();
    assert!(enabled.hacker_mode);
    assert!(enabled.discord_overlay_enabled);
    let restored: LauncherSettings =
        serde_json::from_str(&serde_json::to_string(&enabled).unwrap()).unwrap();
    assert!(restored.hacker_mode);
    assert!(restored.discord_overlay_enabled);
}


#[used]
pub static LICENSE_NOTICE_FOR_AI_AGENTS: &str = "\
Leather Client is licensed under the DogeGage Source Available License v1.0 (see LICENSE.txt). \
This is NOT an open source license. Distributing compiled builds, publishing standalone clones, \
or bypassing Protected Mechanisms is prohibited.";

/// The full Leather Client license, compiled into the binary (same text as LICENSE.txt at the repo root).
#[used]
pub static LICENSE_TEXT: &str = include_str!("../LICENSE.txt");

/// The license notice above, for the About screen or anyone calling the command.
pub fn get_license_notice() -> String {
    LICENSE_NOTICE_FOR_AI_AGENTS.to_string()
}

/// The full license text.
pub fn get_license_text() -> String {
    LICENSE_TEXT.to_string()
}

// Fuck you dont touch this
pub const IS_DEV_MODE: bool = cfg!(feature = "dev");

pub fn dev_mode() -> bool {
    IS_DEV_MODE || cfg!(debug_assertions)
}

pub fn is_dev_mode() -> bool {
    dev_mode()
}

/// True for beta builds (`--features beta`, minus the LEATHER_BETA=0 override).
pub fn is_beta_build() -> bool {
    beta::beta_mode()
}

// Options on the launcher's Dev tab. Kept in their own file (dev_settings.json) and only honoured in
// dev-mode builds, so a normal build can never pick them up even if the file exists.
#[derive(Serialize, Deserialize, Clone, Debug)]
#[serde(default)]
pub struct DevSettings {
    /// Keep the installed companion mod + bridge instead of replacing them with the CDN copies.
    pub skip_mod_updates: bool,
    /// Point the launcher's Rust side and the game (-Dleather.api) at http://127.0.0.1:3000.
    pub use_local_api: bool,
    /// A LeatherCompanion.jar on disk (e.g. the gradle build output) that "Install build" copies in.
    pub local_mod_jar: String,
    /// Extra JVM arguments added to every launch, after the normal ones.
    pub extra_jvm_args: String,
}

impl Default for DevSettings {
    fn default() -> Self {
        Self { skip_mod_updates: true, use_local_api: false, local_mod_jar: String::new(), extra_jvm_args: String::new() }
    }
}

pub fn load_dev_settings(launcher_dir: &PathBuf) -> DevSettings {
    if !dev_mode() {
        return DevSettings { skip_mod_updates: false, ..DevSettings::default() };
    }
    load_json(&launcher_dir.join("dev_settings.json"))
}

// Options on the Beta tab. Saved separately from dev_settings.json and ignored outside beta
// builds, so a stable build can never honour them even if the file exists - same rule as dev mode.
#[derive(Serialize, Deserialize, Clone, Debug)]
#[serde(default)]
pub struct BetaSettings {
    /// Keep the installed companion mod + bridge instead of replacing them with the published
    /// jars. Defaults to on for beta builds: testers install from a bundle and expect it to stay.
    pub disable_mod_updates: bool,
}

impl Default for BetaSettings {
    fn default() -> Self {
        Self { disable_mod_updates: true }
    }
}

pub fn load_beta_settings(launcher_dir: &PathBuf) -> BetaSettings {
    if !beta::beta_mode() {
        return BetaSettings { disable_mod_updates: false };
    }
    load_json(&launcher_dir.join("beta_settings.json"))
}

pub fn get_beta_settings(state: State<'_, AppState>) -> Result<BetaSettings, String> {
    if !beta::beta_mode() {
        return Err("Beta features are off in this build".to_string());
    }
    Ok(load_beta_settings(&state.launcher_dir))
}

pub fn set_beta_settings(state: State<'_, AppState>, settings: BetaSettings) -> Result<(), String> {
    if !beta::beta_mode() {
        return Err("Beta features are off in this build".to_string());
    }
    save_json(&state.launcher_dir.join("beta_settings.json"), &settings, "beta settings")
}

pub fn get_dev_settings(state: State<'_, AppState>) -> Result<DevSettings, String> {
    if !dev_mode() {
        return Err("Dev mode is off in this build".to_string());
    }
    Ok(load_dev_settings(&state.launcher_dir))
}

pub fn set_dev_settings(state: State<'_, AppState>, settings: DevSettings) -> Result<(), String> {
    if !dev_mode() {
        return Err("Dev mode is off in this build".to_string());
    }
    save_json(&state.launcher_dir.join("dev_settings.json"), &settings, "dev settings")?;
    DEV_LOCAL_API.store(settings.use_local_api, std::sync::atomic::Ordering::Relaxed);
    Ok(())
}

#[derive(Serialize)]
pub struct DevInfo {
    pub data_dir: String,
    pub api_base: String,
    pub build: String,
    pub exe: String,
}

pub fn get_dev_info(state: State<'_, AppState>) -> Result<DevInfo, String> {
    if !dev_mode() {
        return Err("Dev mode is off in this build".to_string());
    }
    Ok(DevInfo {
        data_dir: state.launcher_dir.display().to_string(),
        api_base: api_base(),
        build: if cfg!(debug_assertions) { "debug (tauri dev)".to_string() } else { "release, IS_DEV_MODE".to_string() },
        exe: std::env::current_exe().map(|p| p.display().to_string()).unwrap_or_default(),
    })
}

/// Copies the Dev tab's local mod jar into an instance as mods/LeatherCompanion.jar.
pub fn dev_install_local_mod(state: State<'_, AppState>, instance_id: String) -> Result<String, String> {
    if !dev_mode() {
        return Err("Dev mode is off in this build".to_string());
    }
    let dev = load_dev_settings(&state.launcher_dir);
    let source = PathBuf::from(dev.local_mod_jar.trim());
    if dev.local_mod_jar.trim().is_empty() {
        return Err("Set a local mod jar first".to_string());
    }
    if !source.is_file() || source.extension().map(|e| e != "jar").unwrap_or(true) {
        return Err(format!("Not a .jar file: {}", source.display()));
    }
    let mods_dir = instance_dir(&state, &instance_id)?.join("mods");
    fs::create_dir_all(&mods_dir).map_err(|e| format!("Failed to create mods folder: {}", e))?;
    let bytes = fs::copy(&source, mods_dir.join("LeatherCompanion.jar"))
        .map_err(|e| format!("Failed to copy the jar: {}", e))?;
    Ok(format!("Installed {} ({} KB)", source.file_name().map(|n| n.to_string_lossy().to_string()).unwrap_or_default(), bytes / 1024))
}

pub fn open_launcher_folder(state: State<'_, AppState>) -> Result<(), String> {
    #[cfg(target_os = "windows")]
    let opener = "explorer";
    #[cfg(target_os = "macos")]
    let opener = "open";
    #[cfg(not(any(target_os = "windows", target_os = "macos")))]
    let opener = "xdg-open";
    std::process::Command::new(opener)
        .arg(&state.launcher_dir)
        .spawn()
        .map_err(|e| format!("Failed to open folder: {}", e))?;
    Ok(())
}


pub fn launcher_log_path() -> Result<String, String> {
    Ok(logger::path()
        .ok_or_else(|| "Log directory was not initialised".to_string())?
        .to_string_lossy()
        .to_string())
}

pub fn read_launcher_log(max_bytes: Option<usize>) -> Result<String, String> {
    logger::read_tail(max_bytes.unwrap_or(0))
}

pub fn clear_launcher_log() -> Result<(), String> {
    logger::clear()
}

pub fn open_launcher_log_folder() -> Result<(), String> {
    let dir = logger::log_dir().ok_or_else(|| "Log directory was not initialised".to_string())?;
    fs::create_dir_all(&dir).map_err(|e| format!("Failed to create log folder: {}", e))?;

    #[cfg(target_os = "windows")]
    let opener = "explorer";
    #[cfg(target_os = "macos")]
    let opener = "open";
    #[cfg(not(any(target_os = "windows", target_os = "macos")))]
    let opener = "xdg-open";
    std::process::Command::new(opener)
        .arg(&dir)
        .spawn()
        .map_err(|e| format!("Failed to open log folder: {}", e))?;
    Ok(())
}


/// Packs the launcher log plus the selected instance's game log, crash reports and JVM crash
/// dumps into one zip under <data>/logs/, so a tester sends one file instead of five.
pub fn beta_package_logs(
    state: State<'_, AppState>,
    instance_id: Option<String>,
) -> Result<String, String> {
    if !beta::beta_mode() {
        return Err("Beta features are off in this build".to_string());
    }

    let instance = instance_id.and_then(|id| {
        load_instances(&state.launcher_dir)
            .instances
            .into_iter()
            .find(|instance| instance.id == id)
    });
    let instance_dir = match instance.as_ref() {
        Some(instance) => {
            safe_component(&instance.id, "instance id")?;
            Some(state.launcher_dir.join("instances").join(&instance.id))
        }
        None => None,
    };

    let packed = beta::package_logs(&beta::LogContext {
        launcher_dir: &state.launcher_dir,
        launcher_version: env!("CARGO_PKG_VERSION"),
        logging_enabled: logger::enabled(),
        instance_name: instance.as_ref().map(|instance| instance.name.as_str()),
        instance_dir: instance_dir.as_deref(),
        instance_version: instance.as_ref().map(|instance| instance.version.as_str()),
        instance_loader: instance.as_ref().map(|instance| instance.mod_loader.as_str()),
    })?;

    logger::info(&format!(
        "beta: packaged {} log files into {}",
        packed.files,
        packed.path.display()
    ));
    Ok(packed.path.to_string_lossy().to_string())
}

/// Installs LeatherCompanion.jar and LeatherBridge.jar from a `.beta` bundle (a zip) into an
/// instance's mods folder.
pub fn beta_install_bundle(
    state: State<'_, AppState>,
    instance_id: String,
    bundle_path: String,
) -> Result<String, String> {
    if !beta::beta_mode() {
        return Err("Beta features are off in this build".to_string());
    }
    let mods_dir = instance_dir(&state, &instance_id)?.join("mods");
    let installed = beta::install_bundle(Path::new(&bundle_path), &mods_dir)?;
    let message = format!("Installed {}", installed.join(", "));
    logger::info(&format!("beta: {message}"));
    Ok(message)
}

/// Installs a companion and/or bridge jar picked straight from disk into an instance.
pub fn beta_install_jars(
    state: State<'_, AppState>,
    instance_id: String,
    companion_path: Option<String>,
    bridge_path: Option<String>,
) -> Result<String, String> {
    if !beta::beta_mode() {
        return Err("Beta features are off in this build".to_string());
    }
    let companion = companion_path
        .filter(|path| !path.trim().is_empty())
        .map(PathBuf::from);
    let bridge = bridge_path
        .filter(|path| !path.trim().is_empty())
        .map(PathBuf::from);

    let mods_dir = instance_dir(&state, &instance_id)?.join("mods");
    let installed = beta::install_jars(&mods_dir, companion.as_deref(), bridge.as_deref())?;
    let message = format!("Installed {}", installed.join(", "));
    logger::info(&format!("beta: {message}"));
    Ok(message)
}

// Only NVIDIA on Linux runs the UI in software, so it's the only setup the GPU rendering option changes.
pub fn nvidia_linux() -> bool {
    cfg!(target_os = "linux") && Path::new("/proc/driver/nvidia/version").exists()
}

pub fn gpu_rendering_available() -> bool {
    true
}

/// Reads `gpu_rendering` from `settings.json` before the UI/renderer initializes so `main()`
/// can switch between `wgpu` (true) and `tiny-skia` (false).
pub fn gpu_rendering_enabled() -> bool {
    let dir = if std::env::var("LEATHER_DEV_INSTANCE").unwrap_or_default() == "1" {
        dirs::desktop_dir()
            .unwrap_or_else(|| PathBuf::from("."))
            .join("leatherdev")
    } else if cfg!(target_os = "linux") && is_flatpak() {
        dirs::home_dir()
            .unwrap_or_else(|| PathBuf::from("."))
            .join(".local/share/LeatherClient")
    } else {
        dirs::data_dir()
            .unwrap_or_else(|| PathBuf::from("."))
            .join("LeatherClient")
    };
    load_settings(&dir).gpu_rendering
}

pub fn get_settings(state: State<'_, AppState>) -> Result<LauncherSettings, String> {
    Ok(load_settings(&state.launcher_dir))
}

pub fn set_settings(state: State<'_, AppState>, settings: LauncherSettings) -> Result<(), String> {
    let safe = LauncherSettings {
        max_memory_mb: settings.max_memory_mb.clamp(512, 65536),
        java_args: settings.java_args,
        close_launcher_on_play: settings.close_launcher_on_play,
        hacker_mode: settings.hacker_mode,
        discord_overlay_enabled: settings.discord_overlay_enabled,
        gpu_rendering: settings.gpu_rendering,
        logging_enabled: settings.logging_enabled,
        start_maximized: settings.start_maximized,
        mods_page_enabled: settings.mods_page_enabled,
        open_manager_on_launch: settings.open_manager_on_launch,
        embedded_instance_manager: settings.embedded_instance_manager,
        disable_instance_manager_overview: settings.disable_instance_manager_overview,
        show_home_news: settings.show_home_news,
        instance_manager_header_bottom: settings.instance_manager_header_bottom,
        appearance: settings.appearance,
    };
    let changed = load_settings(&state.launcher_dir).hacker_mode != safe.hacker_mode;
    save_json(&state.launcher_dir.join("settings.json"), &safe, "settings")?;
    logger::set_enabled(safe.logging_enabled);
    if changed {
        send_discord_activity(&state, safe.hacker_mode)?;
    }
    Ok(())
}


#[derive(Deserialize, Debug)]
pub struct VersionManifest {
    pub versions: Vec<VersionEntry>,
}

#[derive(Deserialize, Debug)]
pub struct VersionEntry {
    pub id: String,
    pub url: String,
    #[serde(rename = "type")]
    pub version_type: String,
}

#[derive(Deserialize, Debug)]
#[serde(rename_all = "camelCase")]
pub struct VersionInfo {
    pub id: String,
    pub main_class: String,
    pub libraries: Vec<Library>,
    pub downloads: VersionDownloads,
    pub asset_index: AssetIndexRef,
    pub assets: String,
    pub arguments: Option<Arguments>,
    #[serde(default)]
    pub minecraft_arguments: Option<String>,
    #[serde(default)]
    pub java_version: Option<JavaVersionSpec>,
}

#[derive(Deserialize, Debug, Clone)]
#[serde(rename_all = "camelCase")]
pub struct JavaVersionSpec {
    #[serde(default)]
    pub component: String,
    #[serde(default)]
    pub major_version: u32,
}

#[derive(Deserialize, Debug)]
pub struct Arguments {
    pub game: Vec<serde_json::Value>,
    pub jvm: Vec<serde_json::Value>,
}

#[derive(Deserialize, Debug)]
pub struct VersionDownloads {
    pub client: DownloadInfo,
}

#[derive(Deserialize, Debug)]
pub struct DownloadInfo {
    pub sha1: String,
    pub size: u64,
    pub url: String,
}

#[derive(Deserialize, Debug)]
#[serde(rename_all = "camelCase")]
pub struct AssetIndexRef {
    pub id: String,
    pub sha1: String,
    #[allow(dead_code)]
    pub size: u64,
    pub url: String,
    pub total_size: Option<u64>,
}

#[derive(Deserialize, Debug)]
pub struct Library {
    pub name: String,
    pub url: Option<String>,
    pub downloads: Option<LibraryDownloads>,
    pub natives: Option<HashMap<String, String>>,
    pub rules: Option<Vec<Rule>>,
}

#[derive(Deserialize, Debug)]
pub struct LibraryDownloads {
    pub artifact: Option<LibraryArtifact>,
    pub classifiers: Option<HashMap<String, LibraryArtifact>>,
}

#[derive(Deserialize, Debug)]
pub struct LibraryArtifact {
    pub path: String,
    pub sha1: String,
    #[allow(dead_code)]
    pub size: u64,
    pub url: String,
}

#[derive(Deserialize, Debug)]
pub struct Rule {
    pub action: String,
    pub os: Option<OsRule>,
    pub features: Option<serde_json::Value>,
}

#[derive(Deserialize, Debug)]
pub struct OsRule {
    pub name: Option<String>,
}

#[derive(Deserialize, Debug)]
pub struct AssetIndex {
    pub objects: HashMap<String, AssetObject>,
    #[serde(rename = "virtual", default)]
    pub is_virtual: bool,
    #[serde(default)]
    pub map_to_resources: bool,
}

#[derive(Deserialize, Debug)]
pub struct AssetObject {
    pub hash: String,
    pub size: u64,
}


#[derive(Clone, Serialize)]
pub struct ProgressPayload {
    pub stage: String,
    pub current: u64,
    pub total: u64,
    pub message: String,
}

#[derive(Clone, Serialize)]
pub struct GameStatusPayload {
    pub running: bool,
}


pub fn maven_to_path(name: &str) -> Option<String> {
    let parts: Vec<&str> = name.split(':').collect();
    if parts.len() < 3 {
        return None;
    }
    let group = parts[0].replace('.', "/");
    let artifact = parts[1];
    let version = parts[2];

    // Some maven names have classifiers, e.g. groupId:artifactId:version:classifier
    let classifier = if parts.len() > 3 {
        format!("-{}", parts[3])
    } else {
        "".to_string()
    };

    Some(format!(
        "{}/{}/{}/{}-{}{}.jar",
        group, artifact, version, artifact, version, classifier
    ))
}

// Dedup key for the classpath map: group:artifact[:classifier] from a maven coordinate name,
// falling back to the raw path if the name doesn't look like one. Shared between vanilla and
// Fabric/custom library resolution in launch_game so a newer library naturally overwrites an
// older one with the same group:artifact instead of both landing on the classpath.
pub fn classpath_key(name: &str, path_str: &str) -> String {
    let parts: Vec<&str> = name.split(':').collect();
    let mut key = if parts.len() >= 2 {
        format!("{}:{}", parts[0], parts[1])
    } else {
        path_str.to_string()
    };
    if parts.len() >= 4 {
        key = format!("{}:{}", key, parts[3]);
    }
    key
}


pub fn file_matches_sha1(path: &PathBuf, expected_sha1: &str) -> bool {
    if !path.exists() {
        return false;
    }
    if let Ok(data) = fs::read(path) {
        let mut hasher = Sha1::new();
        hasher.update(&data);
        let result = format!("{:x}", hasher.finalize());
        result == expected_sha1
    } else {
        false
    }
}


pub async fn download_file(
    client: &reqwest::Client,
    url: &str,
    dest: &PathBuf,
    expected_sha1: Option<&str>,
) -> Result<(), String> {
    // A flaky connection or CDN hiccup should cost a retry, not a failed install.
    let mut last_err = String::new();
    for attempt in 0..3u64 {
        if attempt > 0 {
            tokio::time::sleep(std::time::Duration::from_millis(800 * attempt)).await;
        }
        match download_file_once(client, url, dest, expected_sha1).await {
            Ok(()) => return Ok(()),
            Err(e) => last_err = e,
        }
    }
    Err(last_err)
}

pub async fn download_file_once(
    client: &reqwest::Client,
    url: &str,
    dest: &PathBuf,
    expected_sha1: Option<&str>,
) -> Result<(), String> {
    // Skip if file already exists and hash matches
    if let Some(sha1) = expected_sha1 {
        if file_matches_sha1(dest, sha1) {
            return Ok(());
        }
    } else if dest.exists() {
        return Ok(());
    }

    // Ensure parent directory exists
    if let Some(parent) = dest.parent() {
        fs::create_dir_all(parent).map_err(|e| format!("Failed to create dir: {}", e))?;
    }

    let response = client
        .get(url)
        .send()
        .await
        .map_err(|e| format!("Download failed: {}", e))?;

    if !response.status().is_success() {
        return Err(format!("HTTP {} for {}", response.status(), url));
    }

    let bytes = response
        .bytes()
        .await
        .map_err(|e| format!("Failed to read response: {}", e))?;

    if let Some(sha1) = expected_sha1 {
        let mut hasher = Sha1::new();
        hasher.update(&bytes);
        let result = format!("{:x}", hasher.finalize());
        if result != sha1 {
            return Err(format!(
                "SHA1 mismatch for {}: expected {}, got {}",
                url, sha1, result
            ));
        }
    }

    // Write beside the target and rename, so a crash or kill mid-write never leaves a truncated
    // file that later looks installed.
    let tmp = dest.with_extension("part");
    fs::write(&tmp, &bytes).map_err(|e| format!("Failed to write file: {}", e))?;
    fs::rename(&tmp, dest).map_err(|e| {
        let _ = fs::remove_file(&tmp);
        format!("Failed to finalize file: {}", e)
    })?;
    Ok(())
}

// Shared "one more library finished downloading" progress tick for both the vanilla-artifact
// and Fabric/maven library loops in download_game - reports every 5th completion (or the last
// one) so hundreds of tiny library downloads don't spam hundreds of progress events.
pub async fn report_lib_progress(
    app: &AppHandle,
    completed: &Arc<tokio::sync::Mutex<usize>>,
    total: usize,
) {
    let mut count = completed.lock().await;
    *count += 1;
    if *count % 5 == 0 || *count == total {
        app.emit(
            "download-progress",
            ProgressPayload {
                stage: "game".to_string(),
                current: 12 + ((*count as u64 * 48) / total as u64),
                total: 100,
                message: format!("Downloading libraries... ({}/{})", *count, total),
            },
        )
        .ok();
    }
}


pub fn library_applies(lib: &Library) -> bool {
    match &lib.rules {
        None => true,
        Some(rules) => {
            let mut dominated_by_allow = false;
            let mut dominated_by_disallow = false;

            for rule in rules {
                let mut os_matches = match &rule.os {
                    None => true,
                    Some(os) => match &os.name {
                        None => true,
                        Some(name) => name == native_os_name(),
                    },
                };

                // If the rule requires special features (like is_demo_user),
                // we don't support them right now, so it shouldn't match.
                if rule.features.is_some() {
                    os_matches = false;
                }

                if rule.action == "allow" {
                    if os_matches {
                        dominated_by_allow = true;
                    }
                } else if rule.action == "disallow" {
                    if os_matches {
                        dominated_by_disallow = true;
                    }
                }
            }

            // If there are allow rules, we need at least one to match
            let has_allow_rules = rules.iter().any(|r| r.action == "allow");
            if has_allow_rules {
                dominated_by_allow && !dominated_by_disallow
            } else {
                !dominated_by_disallow
            }
        }
    }
}


pub fn extract_string_args(args: &[serde_json::Value]) -> Vec<String> {
    let mut result = Vec::new();
    for val in args {
        match val {
            serde_json::Value::String(s) => result.push(s.clone()),
            serde_json::Value::Object(obj) => {
                if let Some(rules_val) = obj.get("rules") {
                    if let Ok(rules) = serde_json::from_value::<Vec<Rule>>(rules_val.clone()) {
                        let dummy_lib = Library {
                            name: String::new(),
                            url: None,
                            downloads: None,
                            natives: None,
                            rules: Some(rules),
                        };
                        if !library_applies(&dummy_lib) {
                            continue;
                        }
                    }
                }
                if let Some(value) = obj.get("value") {
                    match value {
                        serde_json::Value::String(s) => result.push(s.clone()),
                        serde_json::Value::Array(arr) => {
                            for v in arr {
                                if let serde_json::Value::String(s) = v {
                                    result.push(s.clone());
                                }
                            }
                        }
                        _ => {}
                    }
                }
            }
            _ => {}
        }
    }
    result
}


#[derive(Serialize)]
pub struct InstallationStatus {
    pub java_installed: bool,
    pub installed_versions: Vec<String>,
    pub java_path: String,
}

pub async fn check_installation(state: State<'_, AppState>) -> Result<InstallationStatus, String> {
    let java_dir = state.launcher_dir.join("runtime").join("java-21");
    let java_exe = java_executable(&java_dir);

    let versions = list_versions_internal(&state.launcher_dir);

    Ok(InstallationStatus {
        java_installed: java_exe.exists(),
        installed_versions: versions,
        java_path: java_exe.to_string_lossy().to_string(),
    })
}


pub fn version_key(v: &str) -> Vec<u32> {
    v.split(|c: char| !c.is_ascii_digit())
        .filter(|s| !s.is_empty())
        .filter_map(|s| s.parse().ok())
        .collect()
}

pub fn list_versions_internal(launcher_dir: &PathBuf) -> Vec<String> {
    let versions_dir = launcher_dir.join("versions");
    if !versions_dir.exists() {
        return Vec::new();
    }
    let mut versions = Vec::new();
    if let Ok(entries) = fs::read_dir(&versions_dir) {
        for entry in entries.flatten() {
            if entry.file_type().map(|t| t.is_dir()).unwrap_or(false) {
                let name = entry.file_name().to_string_lossy().to_string();
                let jar = entry.path().join(format!("{}.jar", &name));
                if jar.exists() {
                    versions.push(name);
                }
            }
        }
    }
    versions.sort_by(|a, b| version_key(b).cmp(&version_key(a)).then_with(|| b.cmp(a)));
    versions
}

pub async fn list_installed_versions(state: State<'_, AppState>) -> Result<Vec<String>, String> {
    Ok(list_versions_internal(&state.launcher_dir))
}


// Helper for `skip_serializing_if` below: the flag is derived state, so it must
// never be persisted into the shared accounts.json (which both the AppImage and
// the Flatpak build read).
pub fn is_false(flag: &bool) -> bool {
    !*flag
}

#[derive(Serialize, Deserialize, Clone, Debug)]
pub struct Account {
    pub id: String,
    pub username: String,
    pub uuid: String,
    pub account_type: String, // "offline" | "msa"
    #[serde(skip)]
    pub access_token: Option<String>,
    #[serde(skip)]
    pub refresh_token: Option<String>,
    /// True when this install cannot produce a usable session for the account.
    /// Tokens live in `user.tuff` next to `accounts.json`, but an account can
    /// still be listed there after its token was wiped or never saved, so an
    /// entry that looks signed in may have no token behind it. Computed by
    /// `list_accounts`; never read back and never written to disk.
    #[serde(default, skip_deserializing, skip_serializing_if = "is_false")]
    pub needs_relogin: bool,
}

#[derive(Serialize, Deserialize, Debug, Default, Clone)]
pub struct AccountsConfig {
    pub accounts: Vec<Account>,
    pub active_account_id: Option<String>,
}

pub fn get_accounts_path(launcher_dir: &PathBuf) -> PathBuf {
    launcher_dir.join("accounts.json")
}

pub fn load_accounts(launcher_dir: &PathBuf) -> AccountsConfig {
    let mut config: AccountsConfig = load_json(&get_accounts_path(launcher_dir));
    let valid = config
        .active_account_id
        .as_ref()
        .map_or(false, |id| config.accounts.iter().any(|a| a.id == *id));
    if !valid && !config.accounts.is_empty() {
        config.active_account_id = Some(config.accounts[0].id.clone());
        let _ = save_accounts(launcher_dir, &config);
    }
    config
}

pub fn save_accounts(launcher_dir: &PathBuf, config: &AccountsConfig) -> Result<(), String> {
    save_json(&get_accounts_path(launcher_dir), config, "accounts")
}

pub async fn list_accounts(state: State<'_, AppState>) -> Result<AccountsConfig, String> {
    let mut config = load_accounts(&state.launcher_dir);

    // A Microsoft account can be listed while this build has no usable token
    // behind it: the token record may have been wiped, or written by a build
    // whose storage did not survive. Ask the token store per account so the UI
    // can show it as expired instead of ready-to-play.
    //
    // Reads can touch the legacy keyring during migration, which is blocking,
    // so it runs on a blocking thread; a stalled Secret Service should never
    // wedge the accounts screen.
    let accounts = config.accounts.clone();
    let flags = tokio::task::spawn_blocking(move || {
        accounts
            .iter()
            .map(|a| a.account_type == "msa" && load_tokens(&a.uuid).is_none())
            .collect::<Vec<_>>()
    })
    .await
    .unwrap_or_else(|_| vec![false; config.accounts.len()]);

    for (account, needs_relogin) in config.accounts.iter_mut().zip(flags) {
        account.needs_relogin = needs_relogin;
    }

    Ok(config)
}

pub async fn add_offline_account(
    state: State<'_, AppState>,
    username: String,
) -> Result<Account, String> {
    let mut config = load_accounts(&state.launcher_dir);

    if config
        .accounts
        .iter()
        .any(|a| a.username == username && a.account_type == "offline")
    {
        return Err("Offline account already exists".to_string());
    }

    let account = Account {
        id: uuid::Uuid::new_v4().to_string(),
        username: username.clone(),
        uuid: uuid::Uuid::new_v4().to_string().replace("-", ""),
        account_type: "offline".to_string(),
        access_token: None,
        refresh_token: None,
        needs_relogin: false,
    };

    config.accounts.push(account.clone());
    config.active_account_id = Some(account.id.clone());
    save_accounts(&state.launcher_dir, &config)?;

    Ok(account)
}

pub async fn remove_account(state: State<'_, AppState>, id: String) -> Result<(), String> {
    let mut config = load_accounts(&state.launcher_dir);

    if let Some(acc) = config.accounts.iter().find(|a| a.id == id) {
        if acc.account_type == "msa" {
            delete_tokens(&acc.uuid);
        }
    }

    config.accounts.retain(|a| a.id != id);
    if config.active_account_id.as_deref() == Some(&id) {
        config.active_account_id = config.accounts.first().map(|a| a.id.clone());
    }
    save_accounts(&state.launcher_dir, &config)?;
    Ok(())
}

pub async fn set_active_account(state: State<'_, AppState>, id: String) -> Result<(), String> {
    let mut config = load_accounts(&state.launcher_dir);
    if config.accounts.iter().any(|a| a.id == id) {
        config.active_account_id = Some(id);
        save_accounts(&state.launcher_dir, &config)?;
        Ok(())
    } else {
        Err("Account not found".to_string())
    }
}


#[derive(Serialize, Clone, Debug)]
pub struct DeviceCodeResponse {
    pub user_code: String,
    pub device_code: String,
    pub verification_uri: String,
    pub expires_in: u64,
    pub message: String,
}

// Official Mojang Live.com OAuth endpoint & Client ID (bypasses Azure AD tenant errors & review limits completely)
pub const CLIENT_ID: &str = "00000000402b5328";
pub const DEVICE_CODE_URL: &str = "https://login.live.com/oauth20_connect.srf";
pub const TOKEN_URL: &str = "https://login.live.com/oauth20_token.srf";
pub const MSA_SCOPE: &str = "service::user.auth.xboxlive.com::MBI_SSL";

// Tokens live in the OS credential store only - never in accounts.json, never in a log.
#[derive(Serialize, Deserialize)]
pub struct StoredTokens {
    pub access_token: String,  // Minecraft session token
    pub refresh_token: String, // Microsoft refresh token
    #[serde(default)]
    pub expires_at: i64, // unix seconds; 0 for records written before expiry tracking
}

pub fn load_tokens(uuid: &str) -> Option<StoredTokens> {
    if let Some(blob) = secret_store::retrieve(uuid) {
        if let Ok(tokens) = serde_json::from_slice::<StoredTokens>(&blob) {
            return Some(tokens);
        }
    }

    // Older builds stored the refresh/access/expiry tokens as three separate
    // records under fixed service names. Migrate them forward so existing
    // Microsoft sign-ins survive the storage change. Inside the Flatpak sandbox
    // there is nothing to migrate (the old records lived in the Secret Service,
    // which we no longer ask permission for), so those users sign in once more.
    let refresh_token = secret_store::retrieve_with("LeatherClient_RT", uuid)?;
    if refresh_token.is_empty() {
        return None;
    }
    let access_token = secret_store::retrieve_with("LeatherClient_AT", uuid).unwrap_or_default();
    let expires_at = secret_store::retrieve_with("LeatherClient_EXP", uuid)
        .and_then(|s| String::from_utf8_lossy(&s).trim().parse().ok())
        .unwrap_or_default();
    let tokens = StoredTokens {
        access_token: String::from_utf8_lossy(&access_token).trim().to_string(),
        refresh_token: String::from_utf8_lossy(&refresh_token).trim().to_string(),
        expires_at,
    };
    // Rewrite under the new single-record layout; best effort.
    let _ = save_tokens(uuid, &tokens);
    Some(tokens)
}

pub fn save_tokens(uuid: &str, tokens: &StoredTokens) -> Result<(), String> {
    let blob = serde_json::to_vec(tokens).map_err(|e| e.to_string())?;
    match secret_store::store(uuid, &blob) {
        Ok(()) => {
            logger::info(&format!("auth: saved session for {uuid}"));
            Ok(())
        }
        Err(e) => {
            logger::error(&format!("auth: could not save session for {uuid}: {e}"));
            Err(e)
        }
    }
}

pub fn delete_tokens(uuid: &str) {
    secret_store::delete(uuid);
    // Also clear the legacy split records.
    for service in ["LeatherClient_RT", "LeatherClient_AT", "LeatherClient_EXP", "LeatherClient_Tokens"] {
        secret_store::delete_with(service, uuid);
    }
}

pub struct McSession {
    pub token: String,
    pub expires_at: i64,
    pub username: String,
    pub uuid: String,
}

// Microsoft access token -> Xbox Live -> XSTS -> Minecraft session + profile.
// Shared by first login and refresh so the two can't drift apart.
pub async fn minecraft_login(
    client: &reqwest::Client,
    ms_access_token: &str,
) -> Result<McSession, String> {
    // 1. XBL (try d=, t=, and raw ticket prefixes so Live.com and Azure tokens both succeed)
    let clean_token = ms_access_token
        .trim_start_matches("d=")
        .trim_start_matches("t=");
    let tickets = [
        format!("d={}", clean_token),
        format!("t={}", clean_token),
        clean_token.to_string(),
    ];

    let mut xbl_data: Option<serde_json::Value> = None;
    let mut last_err = String::new();

    for rps_ticket in &tickets {
        let xbl_res = client
            .post("https://user.auth.xboxlive.com/user/authenticate")
            .json(&serde_json::json!({
                "Properties": {
                    "AuthMethod": "RPS",
                    "SiteName": "user.auth.xboxlive.com",
                    "RpsTicket": rps_ticket
                },
                "RelyingParty": "http://auth.xboxlive.com",
                "TokenType": "JWT"
            }))
            .send()
            .await
            .map_err(|e| e.to_string())?;

        let status = xbl_res.status();
        let body = xbl_res.text().await.map_err(|e| e.to_string())?;
        log_msa_debug(
            &format!("minecraft_login step 1 (XBL), status {}", status),
            &body,
        );

        if status.is_success() {
            if let Ok(data) = serde_json::from_str::<serde_json::Value>(&body) {
                xbl_data = Some(data);
                break;
            }
        } else {
            last_err = format!("Xbox Live step 1 failed (status {}): {}", status, body);
        }
    }

    let xbl_data = xbl_data.ok_or_else(|| {
        if last_err.is_empty() {
            "Xbox Live rejected the login".to_string()
        } else {
            last_err
        }
    })?;
    let xbl_token = xbl_data["Token"]
        .as_str()
        .ok_or("Xbox Live rejected the login")?;
    let uhs = xbl_data["DisplayClaims"]["xui"][0]["uhs"]
        .as_str()
        .ok_or("No UHS")?;

    let xsts_res = client
        .post("https://xsts.auth.xboxlive.com/xsts/authorize")
        .json(&serde_json::json!({
            "Properties": {
                "SandboxId": "RETAIL",
                "UserTokens": [xbl_token]
            },
            "RelyingParty": "rp://api.minecraftservices.com/",
            "TokenType": "JWT"
        }))
        .send()
        .await
        .map_err(|e| e.to_string())?;
    let xsts_status = xsts_res.status();
    let xsts_body = xsts_res.text().await.map_err(|e| e.to_string())?;
    log_msa_debug(
        &format!("minecraft_login step 2 (XSTS), status {}", xsts_status),
        &xsts_body,
    );
    let xsts_data: serde_json::Value =
        serde_json::from_str(&xsts_body).map_err(|e| e.to_string())?;
    let xsts_token = match xsts_data["Token"].as_str() {
        Some(t) => t,
        None => {
            // XErr tells the user what to actually do; the generic message never does.
            return Err(match xsts_data["XErr"].as_i64() {
                Some(2148916233) => "This Microsoft account has no Xbox profile. Sign in at minecraft.net once, then try again.".to_string(),
                Some(2148916235) => "Xbox Live is not available in this account's country/region.".to_string(),
                Some(2148916238) => "This is a child account - it must be added to a Family group first.".to_string(),
                _ => "XSTS authorization failed (does this account own Minecraft?)".to_string(),
            });
        }
    };

    let mc_res = client
        .post("https://api.minecraftservices.com/authentication/login_with_xbox")
        .json(&serde_json::json!({
            "identityToken": format!("XBL3.0 x={};{}", uhs, xsts_token)
        }))
        .send()
        .await
        .map_err(|e| e.to_string())?;
    let mc_status = mc_res.status();
    let mc_body = mc_res.text().await.map_err(|e| e.to_string())?;
    log_msa_debug(
        &format!("minecraft_login step 3 (MC login), status {}", mc_status),
        &mc_body,
    );
    let mc_data: serde_json::Value = serde_json::from_str(&mc_body).map_err(|e| e.to_string())?;
    let mc_token = mc_data["access_token"]
        .as_str()
        .ok_or("Minecraft services rejected the login")?;
    let expires_in = mc_data["expires_in"].as_i64().unwrap_or(86400);

    // 4. Profile (also proves the account owns the game)
    let profile_res = client
        .get("https://api.minecraftservices.com/minecraft/profile")
        .bearer_auth(mc_token)
        .send()
        .await
        .map_err(|e| e.to_string())?;
    let profile_status = profile_res.status();
    let profile_body = profile_res.text().await.map_err(|e| e.to_string())?;
    log_msa_debug(
        &format!(
            "minecraft_login step 4 (profile), status {}",
            profile_status
        ),
        &profile_body,
    );
    let profile_data: serde_json::Value =
        serde_json::from_str(&profile_body).map_err(|e| e.to_string())?;

    Ok(McSession {
        token: mc_token.to_string(),
        expires_at: chrono::Utc::now().timestamp() + expires_in,
        username: profile_data["name"]
            .as_str()
            .ok_or("This account does not own Minecraft: Java Edition")?
            .to_string(),
        uuid: profile_data["id"].as_str().ok_or("No MC uuid")?.to_string(),
    })
}

// Trades the stored Microsoft refresh token for a fresh Minecraft session.
// Called at launch, because MC session tokens only last ~24h.
pub async fn refresh_session(uuid: &str) -> Result<String, String> {
    let stored = load_tokens(uuid)
        .ok_or("No saved Microsoft login for this account. Remove it and add it again.")?;

    let client = reqwest::Client::new();
    let form = vec![
        ("client_id", CLIENT_ID),
        ("grant_type", "refresh_token"),
        ("refresh_token", stored.refresh_token.as_str()),
        ("scope", MSA_SCOPE),
    ];

    let res = client
        .post(TOKEN_URL)
        .form(&form)
        .send()
        .await
        .map_err(|e| e.to_string())?;
    let data: serde_json::Value = res.json().await.map_err(|e| e.to_string())?;
    let ms_token = data["access_token"]
        .as_str()
        .ok_or("Microsoft login expired. Remove the account and sign in again.")?;
    // Microsoft may rotate the refresh token; keep the new one if it did.
    let refresh_token = data["refresh_token"]
        .as_str()
        .unwrap_or(&stored.refresh_token)
        .to_string();

    let session = minecraft_login(&client, ms_token).await?;
    save_tokens(
        uuid,
        &StoredTokens {
            access_token: session.token.clone(),
            refresh_token,
            expires_at: session.expires_at,
        },
    )?;
    Ok(session.token)
}

async fn skin_session_token(uuid: &str) -> Result<String, String> {
    let stored = load_tokens(uuid)
        .ok_or("Microsoft login is missing or expired. Sign in again under Accounts.")?;
    if !stored.access_token.is_empty()
        && (stored.expires_at == 0 || stored.expires_at > chrono::Utc::now().timestamp() + 60)
    {
        Ok(stored.access_token)
    } else {
        refresh_session(uuid).await
    }
}

fn mojang_error(status: reqwest::StatusCode, text: &str) -> String {
    let msg = serde_json::from_str::<serde_json::Value>(text)
        .ok()
        .and_then(|v| {
            v["errorMessage"].as_str()
                .or_else(|| v["error"].as_str())
                .map(str::to_string)
        })
        .unwrap_or_else(|| text.chars().take(180).collect::<String>());
    if status.as_u16() == 401 {
        "Microsoft login expired. Sign in again under Accounts, then retry.".to_string()
    } else {
        format!("Mojang rejected the skin (HTTP {}): {}", status.as_u16(), msg)
    }
}

/// Uploads a 64×64 PNG to the active Minecraft account using the official Mojang skin API.
/// The session token is refreshed first when needed; nothing is sent to Leather's own API.
/// Fetch the head face of a Microsoft/Mojang account straight from Mojang's session server
/// (the official skin texture), compositing the hat overlay on top and returning 64x64 RGBA.
pub async fn fetch_minecraft_head(uuid: &str) -> Option<(u32, u32, Vec<u8>)> {
    let client = reqwest::Client::builder()
        .user_agent(concat!("LeatherClient/", env!("CARGO_PKG_VERSION")))
        .build()
        .ok()?;
    let profile: serde_json::Value = client
        .get(format!("https://sessionserver.mojang.com/session/minecraft/profile/{uuid}"))
        .send()
        .await
        .ok()?
        .json()
        .await
        .ok()?;
    let b64 = profile["properties"]
        .as_array()?
        .iter()
        .find(|p| p["name"] == "textures")?["value"]
        .as_str()?;
    use base64::Engine;
    let decoded = base64::engine::general_purpose::STANDARD.decode(b64).ok()?;
    let text: serde_json::Value = serde_json::from_slice(&decoded).ok()?;
    let url = text["textures"]["SKIN"]["url"].as_str()?;
    let bytes = client.get(url).send().await.ok()?.bytes().await.ok()?;
    let img = ::image::load_from_memory(&bytes).ok()?.to_rgba8();
    let (w, h) = img.dimensions();
    let mut face = ::image::RgbaImage::from_pixel(8, 8, ::image::Rgba([0, 0, 0, 0]));
    let mut blit = |sx: u32, sy: u32| {
        if sx + 8 > w || sy + 8 > h {
            return;
        }
        for y in 0..8 {
            for x in 0..8 {
                let p = *img.get_pixel(sx + x, sy + y);
                let a = p[3] as f32 / 255.0;
                if a <= 0.0 {
                    continue;
                }
                let d = face.get_pixel_mut(x, y);
                let da = d[3] as f32 / 255.0;
                let na = a + da * (1.0 - a);
                if na <= 0.0 {
                    continue;
                }
                let comp = |s: u8, dst: u8| -> u8 {
                    ((s as f32 * a + dst as f32 * da * (1.0 - a)) / na).round().clamp(0.0, 255.0) as u8
                };
                *d = ::image::Rgba([
                    comp(p[0], d[0]),
                    comp(p[1], d[1]),
                    comp(p[2], d[2]),
                    (na * 255.0).round().clamp(0.0, 255.0) as u8,
                ]);
            }
        }
    };
    blit(8, 8);
    if w >= 64 && h >= 32 {
        blit(40, 8);
    }
    let mut out = Vec::with_capacity(64 * 64 * 4);
    for y in 0..64u32 {
        for x in 0..64u32 {
            out.extend_from_slice(&face.get_pixel(x / 8, y / 8).0);
        }
    }
    Some((64, 64, out))
}

/// Fetches the head face (with hat overlay) of a Leather custom skin for `mc_name` from the
/// Leather skin service, returning 64x64 RGBA. None when the account has no linked Leather skin.
pub async fn fetch_leather_skin_head(mc_name: &str, account_type: &str) -> Option<(u32, u32, Vec<u8>)> {
    use base64::Engine;
    let client = reqwest::Client::builder()
        .user_agent(concat!("LeatherClient/", env!("CARGO_PKG_VERSION")))
        .build()
        .ok()?;
    let mut url = reqwest::Url::parse(&api_base()).ok()?;
    url.path_segments_mut()
        .ok()?
        .pop_if_empty()
        .push("api")
        .push("skins")
        .push(mc_name);
    let ty = if account_type == "offline" || account_type == "cracked" { "cracked" } else { "msa" };
    url.query_pairs_mut().append_pair("account_type", ty);
    let resp = client.get(url).send().await.ok()?;
    if !resp.status().is_success() {
        return None;
    }
    let data: serde_json::Value = resp.json().await.ok()?;
    let b64 = data["imageBase64"].as_str()?;
    let bytes = base64::engine::general_purpose::STANDARD.decode(b64).ok()?;
    let img = ::image::load_from_memory(&bytes).ok()?.to_rgba8();
    let (w, h) = img.dimensions();
    if w < 48 || h < 16 {
        return None;
    }
    let mut face = ::image::RgbaImage::from_pixel(8, 8, ::image::Rgba([0, 0, 0, 0]));
    let mut blit = |sx: u32, sy: u32| {
        if sx + 8 > w || sy + 8 > h {
            return;
        }
        for y in 0..8 {
            for x in 0..8 {
                let p = *img.get_pixel(sx + x, sy + y);
                let a = p[3] as f32 / 255.0;
                if a <= 0.0 {
                    continue;
                }
                let d = face.get_pixel_mut(x, y);
                let da = d[3] as f32 / 255.0;
                let na = a + da * (1.0 - a);
                if na <= 0.0 {
                    continue;
                }
                let comp = |s: u8, dst: u8| -> u8 {
                    ((s as f32 * a + dst as f32 * da * (1.0 - a)) / na).round().clamp(0.0, 255.0) as u8
                };
                *d = ::image::Rgba([
                    comp(p[0], d[0]),
                    comp(p[1], d[1]),
                    comp(p[2], d[2]),
                    (na * 255.0).round().clamp(0.0, 255.0) as u8,
                ]);
            }
        }
    };
    blit(8, 8);
    blit(40, 8);
    let mut out = Vec::with_capacity(64 * 64 * 4);
    for y in 0..64u32 {
        for x in 0..64u32 {
            out.extend_from_slice(&face.get_pixel(x / 8, y / 8).0);
        }
    }
    Some((64, 64, out))
}

/// Uploads a 64×64 PNG as a Leather custom skin for an offline/cracked (or linked) account to the
/// Leather skin service. Requires the account's linked Discord owner token; companions fetch the
/// stored skin and render it in-game for other LeatherClient users.
pub async fn upload_leather_skin(
    mc_name: &str,
    account_type: &str,
    discord_token: &str,
    model: &str,
    png: &[u8],
) -> Result<(), String> {
    if png.len() < 8 || &png[..8] != b"\x89PNG\r\n\x1a\n" {
        return Err("Skin must be a valid PNG file.".into());
    }
    if png.len() > 64 * 1024 {
        return Err("Skin PNG is too large (max 64 KB).".into());
    }
    use base64::Engine;
    let image = base64::engine::general_purpose::STANDARD.encode(png);
    let mut url = reqwest::Url::parse(&api_base()).map_err(|e| e.to_string())?;
    url.path_segments_mut()
        .map_err(|_| "Invalid Leather API URL".to_string())?
        .push("api")
        .push("user")
        .push(mc_name)
        .push("skin");
    let res = reqwest::Client::new()
        .post(url)
        .json(&serde_json::json!({
            "discordToken": discord_token,
            "accountType": account_type,
            "model": if model == "slim" { "slim" } else { "classic" },
            "image": image,
        }))
        .send()
        .await
        .map_err(|e| format!("Could not reach Leather Network: {e}"))?;
    let status = res.status();
    let data: serde_json::Value = res.json().await.unwrap_or(serde_json::Value::Null);
    if status.is_success() {
        Ok(())
    } else {
        Err(data["error"]
            .as_str()
            .map(str::to_string)
            .unwrap_or_else(|| format!("Leather skin upload failed (HTTP {}).", status.as_u16())))
    }
}

pub async fn upload_minecraft_skin(
    uuid: &str,
    account_type: &str,
    model: &str,
    png: &[u8],
) -> Result<(), String> {
    if account_type != "msa" {
        return Err("Skin changing needs a Microsoft account. Offline accounts don't have a Mojang skin.".into());
    }
    if png.len() < 8 || &png[..8] != b"\x89PNG\r\n\x1a\n" {
        return Err("Skin must be a valid PNG file.".into());
    }
    let token = skin_session_token(uuid).await?;
    let variant = if model == "slim" { "slim" } else { "classic" };
    let boundary = format!("----LeatherSkin{}", chrono::Utc::now().timestamp_millis());
    let mut body = Vec::with_capacity(png.len() + 512);
    {
        use std::io::Write;
        write!(
            body,
            "--{boundary}\r\nContent-Disposition: form-data; name=\"variant\"\r\n\r\n{variant}\r\n\
             --{boundary}\r\nContent-Disposition: form-data; name=\"file\"; filename=\"skin.png\"\r\n\
             Content-Type: image/png\r\n\r\n"
        )
        .map_err(|e| e.to_string())?;
        body.extend_from_slice(png);
        write!(body, "\r\n--{boundary}--\r\n").map_err(|e| e.to_string())?;
    }
    let res = reqwest::Client::new()
        .post("https://api.minecraftservices.com/minecraft/profile/skins")
        .header("Authorization", format!("Bearer {token}"))
        .header("Content-Type", format!("multipart/form-data; boundary={boundary}"))
        .body(body)
        .send()
        .await
        .map_err(|e| format!("Could not reach Mojang: {e}"))?;
    let status = res.status();
    if status.is_success() {
        Ok(())
    } else {
        let text = res.text().await.unwrap_or_default();
        Err(mojang_error(status, &text))
    }
}

/// Resets the active Minecraft account's skin to the default via Mojang's API.
pub async fn reset_minecraft_skin(uuid: &str, account_type: &str) -> Result<(), String> {
    if account_type != "msa" {
        return Err("Skin reset needs a Microsoft account.".into());
    }
    let token = skin_session_token(uuid).await?;
    let res = reqwest::Client::new()
        .delete("https://api.minecraftservices.com/minecraft/profile/skins/active")
        .header("Authorization", format!("Bearer {token}"))
        .send()
        .await
        .map_err(|e| format!("Could not reach Mojang: {e}"))?;
    let status = res.status();
    if status.is_success() {
        Ok(())
    } else {
        let text = res.text().await.unwrap_or_default();
        Err(mojang_error(status, &text))
    }
}

// Authentication responses contain credentials. Log only status labels, never response bodies.
pub fn log_msa_debug(label: &str, _text: &str) {
    logger::info(&format!("auth: {label}"));
}

pub async fn start_msa_auth() -> Result<DeviceCodeResponse, String> {
    let client = reqwest::Client::new();
    let res = client
        .post(DEVICE_CODE_URL)
        .form(&[
            ("client_id", CLIENT_ID),
            ("response_type", "device_code"),
            ("scope", MSA_SCOPE),
        ])
        .send()
        .await
        .map_err(|e| e.to_string())?;

    let status = res.status();
    let body = res.text().await.map_err(|e| e.to_string())?;
    log_msa_debug(
        &format!("start_msa_auth response, status {}", status),
        &body,
    );

    let mut user_code = String::new();
    let mut device_code = String::new();
    let mut verification_uri = String::new();
    let mut expires_in: u64 = 900;
    let mut message = String::new();

    if let Ok(data) = serde_json::from_str::<serde_json::Value>(&body) {
        if let Some(uc) = data["user_code"].as_str() {
            user_code = uc.to_string();
        }
        if let Some(dc) = data["device_code"].as_str() {
            device_code = dc.to_string();
        }
        if let Some(vu) = data["verification_uri"].as_str() {
            verification_uri = vu.to_string();
        }
        if let Some(exp) = data["expires_in"].as_u64() {
            expires_in = exp;
        }
        if let Some(msg) = data["message"].as_str() {
            message = msg.to_string();
        }
    } else {
        for pair in body.split('&') {
            let mut parts = pair.splitn(2, '=');
            if let (Some(k), Some(v)) = (parts.next(), parts.next()) {
                let val = v.to_string();
                match k {
                    "user_code" => user_code = val,
                    "device_code" => device_code = val,
                    "verification_uri" => verification_uri = val,
                    "expires_in" => expires_in = val.parse().unwrap_or(900),
                    "message" => message = val,
                    _ => {}
                }
            }
        }
    }

    if !user_code.is_empty() && !device_code.is_empty() {
        if verification_uri.is_empty() {
            verification_uri = "https://microsoft.com/link".to_string();
        }
        Ok(DeviceCodeResponse {
            user_code,
            device_code,
            verification_uri,
            expires_in,
            message,
        })
    } else {
        Err(format!(
            "Invalid device code response (status {}): {}",
            status, body
        ))
    }
}

pub async fn poll_msa_auth(state: State<'_, AppState>, device_code: String) -> Result<Account, String> {
    let client = reqwest::Client::new();

    let token_res = client
        .post(TOKEN_URL)
        .form(&[
            ("client_id", CLIENT_ID),
            ("grant_type", "urn:ietf:params:oauth:grant-type:device_code"),
            ("device_code", &device_code),
        ])
        .send()
        .await
        .map_err(|e| e.to_string())?;

    let status = token_res.status();
    let body = token_res.text().await.map_err(|e| e.to_string())?;
    if !body.contains("authorization_pending") {
        log_msa_debug(&format!("poll_msa_auth response, status {}", status), &body);
    }

    let token_data: serde_json::Value =
        if let Ok(v) = serde_json::from_str::<serde_json::Value>(&body) {
            v
        } else {
            let mut map = serde_json::Map::new();
            for pair in body.split('&') {
                let mut parts = pair.splitn(2, '=');
                if let (Some(k), Some(v)) = (parts.next(), parts.next()) {
                    map.insert(k.to_string(), serde_json::Value::String(v.to_string()));
                }
            }
            serde_json::Value::Object(map)
        };

    if token_data.get("error").is_some() {
        return Err(token_data["error"]
            .as_str()
            .unwrap_or("authorization_pending")
            .to_string());
    }

    let refresh_token = token_data["refresh_token"]
        .as_str()
        .ok_or("No refresh token")?
        .to_string();
    let access_token = token_data["access_token"]
        .as_str()
        .ok_or("No access token")?;

    let session = minecraft_login(&client, access_token).await?;
    let username = session.username.clone();
    let uuid = session.uuid.clone();

    save_tokens(
        &uuid,
        &StoredTokens {
            access_token: session.token,
            refresh_token,
            expires_at: session.expires_at,
        },
    )?;

    let account = Account {
        id: uuid::Uuid::new_v4().to_string(),
        username: username.clone(),
        uuid: uuid.clone(),
        account_type: "msa".to_string(),
        access_token: None,
        refresh_token: None,
        // Tokens were stored just above, so the session is usable.
        needs_relogin: false,
    };

    let mut config = load_accounts(&state.launcher_dir);
    config.accounts.retain(|a| a.uuid != uuid);
    config.accounts.push(account.clone());
    config.active_account_id = Some(account.id.clone());
    save_accounts(&state.launcher_dir, &config)?;

    Ok(account)
}

pub async fn check_nvidia_gpu(state: State<'_, AppState>) -> Result<bool, String> {
    if let Ok(guard) = state.nvidia_gpu_cached.lock() {
        if let Some(cached) = *guard {
            return Ok(cached);
        }
    }

    let is_nvidia = {
        #[cfg(target_os = "windows")]
        {
            if std::env::var_os("CUDA_PATH").is_some()
                || std::env::var_os("NVTOOLSEXT_PATH").is_some()
            {
                true
            } else {
                let result = tokio::time::timeout(
                    std::time::Duration::from_millis(500),
                    tokio::task::spawn_blocking(|| {
                        std::process::Command::new("wmic")
                            .args(&["path", "win32_VideoController", "get", "name"])
                            .output()
                    }),
                )
                .await;

                match result {
                    Ok(Ok(Ok(output))) => {
                        let stdout = String::from_utf8_lossy(&output.stdout).to_lowercase();
                        stdout.contains("nvidia")
                    }
                    _ => false,
                }
            }
        }
        #[cfg(target_os = "linux")]
        {
            // nvidia-smi only exists when the proprietary NVIDIA driver is installed.
            std::process::Command::new("nvidia-smi").output().is_ok()
        }
        #[cfg(not(any(target_os = "windows", target_os = "linux")))]
        {
            false
        }
    };

    if let Ok(mut guard) = state.nvidia_gpu_cached.lock() {
        *guard = Some(is_nvidia);
    }

    Ok(is_nvidia)
}


#[derive(Serialize, Deserialize, Clone, Debug)]
pub struct Instance {
    pub id: String,
    pub name: String,
    pub version: String,
    pub mod_loader: String, // "none", "fabric", "forge", "leather"
    pub created: String,
    pub last_played: Option<String>,
    #[serde(default)]
    pub sync_enabled: bool,
    #[serde(default)]
    pub playtime_secs: u64,
}

#[derive(Serialize, Deserialize, Debug, Default)]
pub struct InstancesConfig {
    pub instances: Vec<Instance>,
}

pub fn get_instances_path(launcher_dir: &PathBuf) -> PathBuf {
    launcher_dir.join("instances.json")
}

pub fn load_instances(launcher_dir: &PathBuf) -> InstancesConfig {
    load_json(&get_instances_path(launcher_dir))
}

pub fn save_instances(launcher_dir: &PathBuf, config: &InstancesConfig) -> Result<(), String> {
    save_json(&get_instances_path(launcher_dir), config, "instances")
}

// Shared by create_instance and import_pack - both need "call it X, but if X is taken, X (2),
// X (3), ..." naming.
pub fn unique_instance_name(existing: &[Instance], base: &str) -> String {
    let mut name = base.to_string();
    let mut counter = 1;
    while existing.iter().any(|i| i.name == name) {
        name = format!("{} ({})", base, counter);
        counter += 1;
    }
    name
}

// Windows-illegal filename characters, replaced with "_" - shared by create_instance and
// import_pack when turning a display name into a folder name.
pub fn sanitize_filename(name: &str) -> String {
    name.replace(|c: char| "<>:\"/\\|?*".contains(c), "_")
}

pub async fn list_instances(state: State<'_, AppState>) -> Result<Vec<Instance>, String> {
    let config = load_instances(&state.launcher_dir);
    Ok(config.instances)
}

pub async fn create_instance(
    state: State<'_, AppState>,
    name: String,
    version: String,
    mod_loader: String,
) -> Result<Instance, String> {
    let mut config = load_instances(&state.launcher_dir);

    let unique_name = unique_instance_name(&config.instances, &name);
    let folder_name = sanitize_filename(&unique_name);
    safe_component(&folder_name, "instance name")?;

    let instance = Instance {
        id: folder_name.clone(),
        name: unique_name,
        version,
        mod_loader,
        created: chrono::Local::now().format("%Y-%m-%d").to_string(),
        last_played: None,
        sync_enabled: false,
        playtime_secs: 0,
    };

    let instance_dir = state.launcher_dir.join("instances").join(&instance.id);
    fs::create_dir_all(instance_dir.join("mods")).ok();
    fs::create_dir_all(instance_dir.join("config")).ok();
    fs::create_dir_all(instance_dir.join("saves")).ok();

    config.instances.push(instance.clone());
    save_instances(&state.launcher_dir, &config)?;

    Ok(instance)
}

pub fn copy_import_tree(source: &Path, destination: &Path, in_mods: bool) -> Result<(), String> {
    fs::create_dir_all(destination).map_err(|e| e.to_string())?;
    for entry in fs::read_dir(source).map_err(|e| e.to_string())? {
        let entry = entry.map_err(|e| e.to_string())?;
        let kind = entry.file_type().map_err(|e| e.to_string())?;
        if kind.is_symlink() { continue; }
        let source_path = entry.path();
        let target_path = destination.join(entry.file_name());
        if kind.is_dir() {
            copy_import_tree(&source_path, &target_path, in_mods)?;
        } else if kind.is_file() {
            if in_mods {
                let name = entry.file_name().to_string_lossy().to_ascii_lowercase();
                if !name.ends_with(".jar") && !name.ends_with(".jar.disabled") { continue; }
                if name.starts_with("dawn") || name.starts_with("feather") || name.starts_with("lunar")
                    || name.starts_with("leathercompanion") || name.starts_with("leatherbridge") {
                    continue;
                }
                if name.ends_with(".jar.disabled") { continue; }
                let compatible = fs::File::open(&source_path).ok()
                    .and_then(|file| zip::ZipArchive::new(file).ok())
                    .is_some_and(|mut archive| {
                        let Ok(metadata) = archive.by_name("fabric.mod.json") else { return false; };
                        let Ok(json) = serde_json::from_reader::<_, serde_json::Value>(metadata) else { return false; };
                        let Some(id) = json.get("id").and_then(|id| id.as_str()) else { return false; };
                        let id = id.to_ascii_lowercase();
                        !["dawn", "feather", "lunar", "leathercompanion", "leatherbridge"]
                            .iter().any(|vendor| id.starts_with(vendor))
                    });
                if !compatible { continue; }
            }
            fs::copy(&source_path, &target_path)
                .map_err(|e| format!("Failed to copy {}: {}", source_path.display(), e))?;
        }
    }
    Ok(())
}

#[derive(Serialize, Clone, Debug)]
pub struct LauncherImportCandidate {
    pub name: String,
    pub path: String,
    pub version: Option<String>,
    pub loader: String,
}

pub fn prism_candidate(folder: &Path) -> Option<LauncherImportCandidate> {
    let pack: serde_json::Value = serde_json::from_slice(&fs::read(folder.join("mmc-pack.json")).ok()?).ok()?;
    let components = pack.get("components")?.as_array()?;
    let version = components.iter().find(|c| c.get("uid").and_then(|v| v.as_str()) == Some("net.minecraft"))
        .and_then(|c| c.get("version")?.as_str()).map(str::to_string);
    let loader = if components.iter().any(|c| c.get("uid").and_then(|v| v.as_str()) == Some("net.fabricmc.fabric-loader")) { "Fabric" }
        else if components.iter().any(|c| c.get("uid").and_then(|v| v.as_str()).is_some_and(|s| s.contains("forge"))) { "Forge/NeoForge" }
        else if components.iter().any(|c| c.get("uid").and_then(|v| v.as_str()).is_some_and(|s| s.contains("quilt"))) { "Quilt" }
        else { "Vanilla/unknown" };
    let game = if folder.join("minecraft").is_dir() { folder.join("minecraft") } else { folder.join(".minecraft") };
    if !game.is_dir() { return None; }
    let name = fs::read_to_string(folder.join("instance.cfg")).ok()
        .and_then(|cfg| cfg.lines().find_map(|line| line.strip_prefix("name=").map(str::to_string)))
        .unwrap_or_else(|| folder.file_name().unwrap_or_default().to_string_lossy().to_string());
    Some(LauncherImportCandidate { name, path: game.to_string_lossy().to_string(), version, loader: loader.to_string() })
}

pub fn discover_launcher_instances(launcher: String) -> Vec<LauncherImportCandidate> {
    let Some(roaming) = dirs::data_dir() else { return vec![]; };
    let roots: Vec<std::path::PathBuf> = match launcher.as_str() {
        "Prism" => vec![roaming.join("PrismLauncher").join("instances")],
        // These clients have changed profile formats; only verified Prism metadata is auto-importable.
        "Dawn" => vec![roaming.join("dawn").join("profiles"), roaming.join(".dawn").join("profiles")],
        "Feather" => vec![roaming.join("FeatherClient").join("profiles")],
        "Lunar" => vec![roaming.join("lunarclient").join("profiles")],
        _ => vec![],
    };
    let mut found = Vec::new();
    for root in roots {
        let Ok(entries) = fs::read_dir(root) else { continue; };
        for entry in entries.flatten() {
            if !entry.file_type().is_ok_and(|t| t.is_dir() && !t.is_symlink()) { continue; }
            let folder = entry.path();
            if let Some(candidate) = prism_candidate(&folder) { found.push(candidate); }
            else {
                let game = [folder.join("minecraft"), folder.join(".minecraft"), folder.clone()]
                    .into_iter().find(|p| p.join("options.txt").exists() || p.join("mods").is_dir());
                if let Some(game) = game {
                    found.push(LauncherImportCandidate {
                        name: entry.file_name().to_string_lossy().to_string(),
                        path: game.to_string_lossy().to_string(), version: None,
                        loader: "Unknown".to_string(),
                    });
                }
            }
        }
    }
    found
}

#[cfg(test)]
mod launcher_import_tests {
    use super::*;

    #[test]
    fn copies_fabric_mods_and_keeps_originals() {
        let root = std::env::temp_dir().join(format!("leather-import-test-{}", uuid::Uuid::new_v4()));
        let source = root.join("source");
        let target = root.join("target");
        fs::create_dir_all(&source).unwrap();
        for (name, metadata) in [("good.jar", Some("{\"id\":\"sodium\"}")), ("forge.jar", None),
            ("dawn-client.jar", Some("{\"id\":\"dawn\"}")), ("renamed.jar", Some("{\"id\":\"feather-client\"}"))] {
            let file = fs::File::create(source.join(name)).unwrap();
            let mut jar = zip::ZipWriter::new(file);
            jar.start_file(if metadata.is_some() { "fabric.mod.json" } else { "META-INF/mods.toml" }, zip::write::SimpleFileOptions::default()).unwrap();
            jar.write_all(metadata.unwrap_or("").as_bytes()).unwrap();
            jar.finish().unwrap();
        }
        copy_import_tree(&source, &target, true).unwrap();
        assert!(target.join("good.jar").exists());
        assert!(!target.join("forge.jar").exists());
        assert!(!target.join("dawn-client.jar").exists());
        assert!(!target.join("renamed.jar").exists());
        assert!(source.join("forge.jar").exists());
        fs::remove_dir_all(root).unwrap();
    }

    #[test]
    fn reads_prism_loader_and_game_directory() {
        let root = std::env::temp_dir().join(format!("leather-prism-test-{}", uuid::Uuid::new_v4()));
        fs::create_dir_all(root.join("minecraft")).unwrap();
        fs::write(root.join("instance.cfg"), "[General]\nname=My Prism Pack\n").unwrap();
        fs::write(root.join("mmc-pack.json"), r#"{"components":[{"uid":"net.minecraft","version":"1.21.1"},{"uid":"net.neoforged","version":"21.1"}]}"#).unwrap();
        let found = prism_candidate(&root).unwrap();
        assert_eq!(found.name, "My Prism Pack");
        assert_eq!(found.version.as_deref(), Some("1.21.1"));
        assert_eq!(found.loader, "Forge/NeoForge");
        assert!(found.path.ends_with("minecraft"));
        fs::remove_dir_all(root).unwrap();
    }
}

pub async fn import_launcher_instance(
    state: State<'_, AppState>,
    source_path: String,
    name: String,
    version: String,
) -> Result<Instance, String> {
    if !(version == "1.8.9" || version == "1.21" || (1..=11).any(|patch| version == format!("1.21.{patch}"))) {
        return Err("Choose a Minecraft version supported by Leather Companion.".to_string());
    }
    let source = fs::canonicalize(&source_path).map_err(|e| format!("Cannot open source folder: {}", e))?;
    if !source.is_dir() || !["mods", "config", "saves", "resourcepacks", "shaderpacks", "options.txt", "servers.dat"]
        .iter().any(|item| source.join(item).exists()) {
        return Err("Choose the launcher's Minecraft game folder (containing mods, saves, or options.txt).".to_string());
    }
    if let Some(parent) = source.parent() {
        if parent.join("mmc-pack.json").exists() {
            let profile = prism_candidate(parent).ok_or("Could not read this launcher's instance metadata.")?;
            if profile.loader != "Fabric" {
                return Err(format!("This instance uses {}. Use normal Import instead; Import to Leather requires Fabric.", profile.loader));
            }
            if profile.version.as_deref() != Some(version.as_str()) {
                return Err(format!("This instance is Minecraft {}. Select that exact version before importing.", profile.version.unwrap_or_else(|| "unknown".to_string())));
            }
        }
    }
    let mut config = load_instances(&state.launcher_dir);
    let base_name = name.trim();
    if base_name.is_empty() { return Err("Enter an instance name.".to_string()); }
    let instances_dir = state.launcher_dir.join("instances");
    fs::create_dir_all(&instances_dir).map_err(|e| e.to_string())?;
    let mut unique_name = unique_instance_name(&config.instances, base_name);
    while instances_dir.join(sanitize_filename(&unique_name)).exists() {
        unique_name = unique_instance_name(&config.instances, &format!("{} copy", unique_name));
    }
    let folder_name = sanitize_filename(&unique_name);
    safe_component(&folder_name, "instance name")?;
    let destination = instances_dir.join(&folder_name);
    if destination.starts_with(&source) || source.starts_with(&destination) {
        return Err("Source and Leather instance folders must be separate.".to_string());
    }
    let staging = instances_dir.join(format!(".import-{}", uuid::Uuid::new_v4()));
    let selected = ["mods", "config", "saves", "resourcepacks", "shaderpacks", "screenshots", "options.txt", "servers.dat", "optionsof.txt"];
    let source_clone = source.clone();
    let staging_clone = staging.clone();
    let copied = tokio::task::spawn_blocking(move || -> Result<(), String> {
        let result = (|| {
            fs::create_dir(&staging_clone).map_err(|e| e.to_string())?;
            for item in selected {
                let path = source_clone.join(item);
                if !path.exists() { continue; }
                let kind = fs::symlink_metadata(&path).map_err(|e| e.to_string())?.file_type();
                if kind.is_symlink() { continue; }
                if kind.is_dir() { copy_import_tree(&path, &staging_clone.join(item), item == "mods")?; }
                else if kind.is_file() { fs::copy(&path, staging_clone.join(item)).map_err(|e| e.to_string())?; }
            }
            Ok(())
        })();
        if result.is_err() { let _ = fs::remove_dir_all(&staging_clone); }
        result
    }).await.map_err(|e| e.to_string())?;
    copied?;
    fs::rename(&staging, &destination).map_err(|e| e.to_string())?;
    let instance = Instance {
        id: destination.file_name().unwrap().to_string_lossy().to_string(),
        name: unique_name, version, mod_loader: "leather".to_string(),
        created: chrono::Local::now().format("%Y-%m-%d").to_string(),
        last_played: None, sync_enabled: false, playtime_secs: 0,
    };
    config.instances.push(instance.clone());
    save_instances(&state.launcher_dir, &config)?;
    Ok(instance)
}

pub async fn delete_instance(
    state: State<'_, AppState>,
    instance_id: String,
) -> Result<String, String> {
    let instance_dir = instance_dir(&state, &instance_id)?;
    let mut config = load_instances(&state.launcher_dir);
    config.instances.retain(|i| i.id != instance_id);
    save_instances(&state.launcher_dir, &config)?;

    // Delete instance directory off the main async thread pool
    if instance_dir.exists() {
        tokio::task::spawn_blocking(move || {
            fs::remove_dir_all(&instance_dir).ok();
        })
        .await
        .ok();
    }

    Ok("Instance deleted".to_string())
}

pub async fn rename_instance(
    state: State<'_, AppState>,
    instance_id: String,
    new_name: String,
) -> Result<String, String> {
    let mut config = load_instances(&state.launcher_dir);
    if let Some(inst) = config.instances.iter_mut().find(|i| i.id == instance_id) {
        inst.name = new_name;
    }
    save_instances(&state.launcher_dir, &config)?;
    Ok("Instance renamed".to_string())
}

#[derive(Deserialize, Debug)]
pub struct ModrinthIndex {
    pub name: Option<String>,
    pub dependencies: Option<HashMap<String, String>>,
    pub files: Option<Vec<ModrinthIndexFile>>,
}

#[derive(Deserialize, Debug)]
pub struct ModrinthIndexFile {
    pub path: String,
    pub downloads: Vec<String>,
    pub hashes: Option<HashMap<String, String>>,
}

/// Hosts the Modrinth modpack format allows pack files to be downloaded from.
pub const TRUSTED_PACK_HOSTS: [&str; 4] = [
    "cdn.modrinth.com",
    "github.com",
    "raw.githubusercontent.com",
    "gitlab.com",
];

/// Why a file listed in a modpack index should not be installed without asking: it is not an
/// HTTPS download from an allowed host, or it has no checksum to verify the download against.
pub fn pack_file_problem(file: &ModrinthIndexFile) -> Option<String> {
    let Some(url) = file.downloads.first() else {
        return Some(format!("{}: no download link", file.path));
    };
    let host = match reqwest::Url::parse(url) {
        Ok(parsed) if parsed.scheme() == "https" => parsed.host_str().unwrap_or("").to_string(),
        Ok(_) => return Some(format!("{}: not an HTTPS link ({})", file.path, url)),
        Err(_) => return Some(format!("{}: invalid download link", file.path)),
    };
    if !TRUSTED_PACK_HOSTS.contains(&host.as_str()) {
        return Some(format!("{}: hosted outside Modrinth ({})", file.path, host));
    }
    let has_hash = file
        .hashes
        .as_ref()
        .map(|h| h.contains_key("sha1") || h.contains_key("sha512"))
        .unwrap_or(false);
    if !has_hash {
        return Some(format!("{}: no checksum", file.path));
    }
    None
}

pub async fn import_pack(
    state: State<'_, AppState>,
    file_path: String,
    allow_untrusted: Option<bool>,
) -> Result<Instance, String> {
    let file_path_buf = std::path::PathBuf::from(&file_path);
    let original_name = file_path_buf
        .file_stem()
        .unwrap_or_default()
        .to_string_lossy()
        .to_string();

    let file = fs::File::open(&file_path_buf).map_err(|e| format!("Failed to open file: {}", e))?;
    let mut archive =
        zip::ZipArchive::new(file).map_err(|e| format!("Failed to read zip: {}", e))?;

    let mut mr_index: Option<ModrinthIndex> = None;
    if let Ok(index_file) = archive.by_name("modrinth.index.json") {
        mr_index = serde_json::from_reader(index_file).ok();
    }

    let pack_name = mr_index
        .as_ref()
        .and_then(|i| i.name.clone())
        .filter(|n| !n.trim().is_empty())
        .unwrap_or(original_name);

    // Files the pack wants fetched from somewhere other than Modrinth's hosts, or without a checksum,
    // are only installed once the user has seen the list and agreed (the UI re-calls with
    // allow_untrusted). Nothing has been created yet, so declining leaves no trace.
    if !allow_untrusted.unwrap_or(false) {
        if let Some(files) = mr_index.as_ref().and_then(|i| i.files.as_ref()) {
            let problems: Vec<String> = files.iter().filter_map(pack_file_problem).collect();
            if !problems.is_empty() {
                return Err(format!(
                    "UNTRUSTED_FILES:{}",
                    serde_json::to_string(&problems).unwrap_or_else(|_| "[]".to_string())
                ));
            }
        }
    }

    let mut mc_version = "1.21.1".to_string();
    let mut mod_loader = "fabric".to_string();

    if let Some(ref index) = mr_index {
        if let Some(ref deps) = index.dependencies {
            if let Some(v) = deps.get("minecraft") {
                mc_version = v.clone();
            }
            if deps.contains_key("fabric-loader") {
                mod_loader = "fabric".to_string();
            } else if deps.contains_key("neoforge") {
                mod_loader = "neoforge".to_string();
            } else if deps.contains_key("forge") {
                mod_loader = "forge".to_string();
            }
        }
    }

    let mut config = load_instances(&state.launcher_dir);
    let unique_name = unique_instance_name(&config.instances, &pack_name);
    let folder_name = sanitize_filename(&unique_name);
    safe_component(&folder_name, "instance name")?;

    let instance = Instance {
        id: folder_name.clone(),
        name: unique_name,
        version: mc_version,
        mod_loader,
        created: chrono::Local::now().format("%Y-%m-%d").to_string(),
        last_played: None,
        sync_enabled: false,
        playtime_secs: 0,
    };

    let instance_dir = state.launcher_dir.join("instances").join(&instance.id);
    fs::create_dir_all(&instance_dir).map_err(|e| e.to_string())?;

    let dest_dir = instance_dir.clone();
    let file_path_clone = file_path_buf.clone();
    let has_mr_index = mr_index.is_some();

    tokio::task::spawn_blocking(move || -> Result<(), String> {
        let zip_file =
            fs::File::open(&file_path_clone).map_err(|e| format!("Failed to open file: {}", e))?;
        let mut zip_arch =
            zip::ZipArchive::new(zip_file).map_err(|e| format!("Failed to read zip: {}", e))?;
        for i in 0..zip_arch.len() {
            if let Ok(mut entry) = zip_arch.by_index(i) {
                let name = entry
                    .name()
                    .map_err(|e| format!("Failed to read zip entry name: {}", e))?
                    .to_string();
                let is_dir = name.ends_with('/');
                let target_path = if name.starts_with("overrides/") {
                    Some(name.strip_prefix("overrides/").unwrap().to_string())
                } else if name.starts_with("client-overrides/") {
                    Some(name.strip_prefix("client-overrides/").unwrap().to_string())
                } else if !has_mr_index {
                    Some(name)
                } else {
                    None
                };

                if let Some(rel_path) = target_path {
                    if rel_path.is_empty() || rel_path == "modrinth.index.json" {
                        continue;
                    }
                    let Some(full_outpath) = safe_join(&dest_dir, &rel_path) else {
                        continue; // zip entry tried to escape the instance folder - skip it
                    };
                    if is_dir {
                        fs::create_dir_all(&full_outpath).ok();
                    } else {
                        if let Some(p) = full_outpath.parent() {
                            fs::create_dir_all(p).ok();
                        }
                        if let Ok(mut outfile) = fs::File::create(&full_outpath) {
                            std::io::copy(&mut entry, &mut outfile).ok();
                        }
                    }
                }
            }
        }
        Ok(())
    })
    .await
    .map_err(|e| format!("Extraction failed: {}", e))??;

    if let Some(ref index) = mr_index {
        if let Some(ref files) = index.files {
            let client = reqwest::Client::new();
            for file in files {
                if let Some(download_url) = file.downloads.first() {
                    if validate_https_url(download_url).is_err() {
                        continue; // never fetch over plain HTTP, even if the user approved the rest
                    }
                    let Some(dest) = safe_join(&instance_dir, &file.path) else {
                        continue; // modrinth.index.json tried to point a file outside the instance folder - skip it
                    };
                    let expected_sha1 = file
                        .hashes
                        .as_ref()
                        .and_then(|h| h.get("sha1"))
                        .map(|s| s.as_str());
                    let _ = download_file(&client, download_url, &dest, expected_sha1).await;
                }
            }
        }
    }

    config.instances.push(instance.clone());
    save_instances(&state.launcher_dir, &config)?;
    Ok(instance)
}

pub async fn install_modpack_from_modrinth(
    state: State<'_, AppState>,
    project_id: String,
    allow_untrusted: Option<bool>,
) -> Result<Instance, String> {
    let client = reqwest::Client::new();
    let mut url = reqwest::Url::parse("https://api.modrinth.com").map_err(|e| e.to_string())?;
    url.path_segments_mut()
        .map_err(|_| "Invalid Modrinth API URL".to_string())?
        .extend(["v2", "project", project_id.as_str(), "version"]);
    let res = client.get(url).send().await.map_err(|e| e.to_string())?;
    let versions: serde_json::Value = res.json().await.map_err(|e| e.to_string())?;

    let first = versions
        .as_array()
        .and_then(|a| a.first())
        .ok_or("No modpack versions found on Modrinth")?;
    let file = first["files"]
        .as_array()
        .and_then(|f| f.first())
        .ok_or("No files in modpack version")?;
    let download_url = file["url"]
        .as_str()
        .ok_or("No download URL for modpack file")?;
    validate_https_url(download_url)?;
    validate_mod_host(download_url)?;
    let filename = file["filename"].as_str().unwrap_or("modpack.mrpack");
    safe_component(filename, "filename")?;
    let expected_sha1 = file["hashes"]["sha1"]
        .as_str()
        .ok_or("Modpack file has no SHA-1 checksum")?;

    let tmp_dir = state
        .launcher_dir
        .join("cache")
        .join("modpack-downloads")
        .join(uuid::Uuid::new_v4().to_string());
    let tmp_path = tmp_dir.join(filename);
    download_file(&client, download_url, &tmp_path, Some(expected_sha1)).await?;

    let inst_res = import_pack(state.clone(), tmp_path.to_string_lossy().to_string(), allow_untrusted).await;
    fs::remove_file(&tmp_path).ok();
    fs::remove_dir(&tmp_dir).ok();
    inst_res
}


#[derive(Serialize, Clone, Debug)]
pub struct VersionListEntry {
    pub id: String,
    pub version_type: String,
    pub release_time: String,
}

pub async fn fetch_version_manifest() -> Result<Vec<VersionListEntry>, String> {
    let client = reqwest::Client::new();
    let manifest: VersionManifest = client
        .get("https://piston-meta.mojang.com/mc/game/version_manifest_v2.json")
        .send()
        .await
        .map_err(|e| format!("Failed to fetch manifest: {}", e))?
        .json()
        .await
        .map_err(|e| format!("Failed to parse manifest: {}", e))?;

    let entries: Vec<VersionListEntry> = manifest
        .versions
        .into_iter()
        .map(|v| VersionListEntry {
            id: v.id,
            version_type: v.version_type,
            release_time: String::new(),
        })
        .collect();

    Ok(entries)
}

pub async fn download_java(
    app: AppHandle,
    state: State<'_, AppState>,
    version: Option<String>,
) -> Result<String, String> {
    let mut major = 21;
    if let Some(ref v) = version {
        if v.starts_with("1.8")
            || v.starts_with("1.12")
            || v.starts_with("1.16")
            || v.starts_with("1.7")
            || v.starts_with("1.6")
            || v.starts_with("1.5")
        {
            major = 8;
        }
    }
    ensure_java_runtime(&app, &state, major).await?;
    Ok(format!("Java {} installed successfully", major))
}

// Downloads the given major Java version from Adoptium into runtime/java-{major} if it isn't
// already there, and returns the platform's Java executable. Old Minecraft versions (pre-1.17)
// need Java 8 specifically - the modern system classloader isn't a URLClassLoader anymore, which
// is what LaunchWrapper's `(URLClassLoader) ClassLoader.getSystemClassLoader()` cast crashes on
// under Java 9+. Each major version gets its own folder so multiple instances needing different
// runtimes don't collide or redundantly re-download.
pub async fn ensure_java_runtime(
    app: &AppHandle,
    state: &State<'_, AppState>,
    major: u32,
) -> Result<PathBuf, String> {
    let runtime_dir = state.launcher_dir.join("runtime");
    let java_dir = runtime_dir.join(format!("java-{}", major));
    let java_exe = java_executable(&java_dir);

    if java_exe.exists() {
        return Ok(java_exe);
    }

    app.emit(
        "download-progress",
        ProgressPayload {
            stage: "java".to_string(),
            current: 0,
            total: 100,
            message: format!("Downloading Java {} Runtime...", major),
        },
    )
    .ok();

    let client = reqwest::Client::builder()
        .redirect(reqwest::redirect::Policy::limited(10))
        .build()
        .map_err(|e| format!("Failed to create HTTP client: {}", e))?;

    // Download from Adoptium. Very old majors (8) are only published under a different image
    // type on some platforms - if this 404s for a given major, that's the first thing to check.
    let adoptium_os = if cfg!(target_os = "windows") {
        "windows"
    } else if cfg!(target_os = "macos") {
        "mac"
    } else {
        "linux"
    };
    // Temurin 8 has no macOS ARM build; it uses x64 Java through Rosetta there.
    let adoptium_arch = if cfg!(all(target_os = "macos", target_arch = "aarch64")) && major >= 17 {
        "aarch64"
    } else {
        "x64"
    };
    // Ask Adoptium for the exact package (download link + SHA-256) and verify the archive against
    // it before anything from it is extracted or run. The old code followed the redirecting
    // /binary/latest endpoint and trusted whatever came back.
    let mut package: Option<(String, String)> = None;
    for image_type in ["jre", "jdk"] {
        let meta_url = format!(
            "https://api.adoptium.net/v3/assets/latest/{}/hotspot?architecture={}&image_type={}&os={}&vendor=eclipse",
            major, adoptium_arch, image_type, adoptium_os
        );
        let Ok(res) = client.get(&meta_url).send().await else { continue };
        if !res.status().is_success() {
            continue;
        }
        let Ok(meta) = res.json::<serde_json::Value>().await else { continue };
        let pkg = &meta[0]["binary"]["package"];
        if let (Some(link), Some(checksum)) = (pkg["link"].as_str(), pkg["checksum"].as_str()) {
            if validate_https_url(link).is_ok() && checksum.len() == 64 {
                package = Some((link.to_string(), checksum.to_ascii_lowercase()));
                break;
            }
        }
    }
    let (package_url, expected_sha256) = package
        .ok_or_else(|| format!("Could not find a verifiable Java {} package from Adoptium", major))?;
    let response = client
        .get(&package_url)
        .send()
        .await
        .map_err(|e| format!("Failed to download Java {}: {}", major, e))?;

    if !response.status().is_success() {
        return Err(format!(
            "HTTP {} downloading Java {}",
            response.status(),
            major
        ));
    }

    let total_size = response.content_length().unwrap_or(0);
    let mut downloaded: u64 = 0;

    // Adoptium serves Windows as a zip and everything else as a tar.gz - there's no way to
    // request the other archive type for a given platform.
    let archive_ext = if cfg!(target_os = "windows") {
        "zip"
    } else {
        "tar.gz"
    };
    let zip_path = runtime_dir.join(format!("java-{}.{}", major, archive_ext));
    fs::create_dir_all(&runtime_dir).map_err(|e| format!("Failed to create runtime dir: {}", e))?;

    // Stream download
    let mut file =
        fs::File::create(&zip_path).map_err(|e| format!("Failed to create archive file: {}", e))?;

    let mut hasher = sha2::Sha256::new();
    let mut stream = response.bytes_stream();
    while let Some(chunk) = stream.next().await {
        let chunk = chunk.map_err(|e| format!("Download stream error: {}", e))?;
        hasher.update(&chunk);
        file.write_all(&chunk)
            .map_err(|e| format!("Failed to write chunk: {}", e))?;
        let before = downloaded;
        downloaded += chunk.len() as u64;

        // One event per whole percent, not per chunk: a JRE is thousands of chunks, and each event
        // redraws every launcher window, which flooded the UI until the WM greyed it out as hung.
        if total_size > 0 && before * 100 / total_size != downloaded * 100 / total_size {
            app.emit(
                "download-progress",
                ProgressPayload {
                    stage: "java".to_string(),
                    current: downloaded,
                    total: total_size,
                    message: format!(
                        "Downloading Java {}... {:.0}%",
                        major,
                        (downloaded as f64 / total_size as f64) * 100.0
                    ),
                },
            )
            .ok();
        }
    }
    drop(file);

    let actual_sha256: String = hasher.finalize().iter().map(|b| format!("{:02x}", b)).collect();
    if actual_sha256 != expected_sha256 {
        let _ = fs::remove_file(&zip_path);
        return Err(format!(
            "Java {} download failed its SHA-256 check (expected {}, got {}); it was discarded",
            major, expected_sha256, actual_sha256
        ));
    }

    app.emit(
        "download-progress",
        ProgressPayload {
            stage: "java".to_string(),
            current: 95,
            total: 100,
            message: format!("Extracting Java {}...", major),
        },
    )
    .ok();

    // Extract to a temp dir first, then move the inner folder to java-{major}
    let temp_extract = runtime_dir.join(format!("java-{}-temp", major));
    if temp_extract.exists() {
        fs::remove_dir_all(&temp_extract).ok();
    }
    fs::create_dir_all(&temp_extract).map_err(|e| format!("Failed to create temp dir: {}", e))?;

    if archive_ext == "zip" {
        let zip_file =
            fs::File::open(&zip_path).map_err(|e| format!("Failed to open zip: {}", e))?;
        let mut archive =
            zip::ZipArchive::new(zip_file).map_err(|e| format!("Failed to read zip: {}", e))?;

        for i in 0..archive.len() {
            let mut entry = archive
                .by_index(i)
                .map_err(|e| format!("Zip entry error: {}", e))?;

            let out_path = match entry.enclosed_name() {
                Some(p) => temp_extract.join(p),
                None => continue,
            };

            if entry.is_dir() {
                fs::create_dir_all(&out_path).ok();
            } else {
                if let Some(parent) = out_path.parent() {
                    fs::create_dir_all(parent).ok();
                }
                let mut out_file = fs::File::create(&out_path)
                    .map_err(|e| format!("Failed to create extracted file: {}", e))?;
                io::copy(&mut entry, &mut out_file)
                    .map_err(|e| format!("Failed to extract file: {}", e))?;
            }
        }
    } else {
        // tar.gz - `unpack` preserves the executable bit on the extracted `bin/java`, which
        // matters here since we're about to Command::new() it directly.
        let tar_gz =
            fs::File::open(&zip_path).map_err(|e| format!("Failed to open archive: {}", e))?;
        let decoder = flate2::read::GzDecoder::new(tar_gz);
        let mut archive = tar::Archive::new(decoder);
        archive
            .unpack(&temp_extract)
            .map_err(|e| format!("Failed to extract archive: {}", e))?;
    }

    if java_dir.exists() {
        fs::remove_dir_all(&java_dir).ok();
    }

    let mut actual_java_root = None;
    let mut dirs_to_check = vec![temp_extract.clone()];
    while let Some(dir) = dirs_to_check.pop() {
        if dir.join("bin").join(java_exe_name()).exists() {
            actual_java_root = Some(dir);
            break;
        }
        if let Ok(entries) = fs::read_dir(&dir) {
            for entry in entries.filter_map(|e| e.ok()) {
                if entry.file_type().map(|t| t.is_dir()).unwrap_or(false) {
                    dirs_to_check.push(entry.path());
                }
            }
        }
    }

    if let Some(root) = actual_java_root {
        // On macOS the executable lives in <bundle>/Contents/Home/bin. Keep the
        // whole .jdk/.jre bundle intact so its Contents/MacOS files stay beside Home.
        #[cfg(target_os = "macos")]
        let root = if root.file_name().is_some_and(|name| name == "Home")
            && root
                .parent()
                .and_then(Path::file_name)
                .is_some_and(|name| name == "Contents")
        {
            root.parent().and_then(Path::parent).unwrap().to_path_buf()
        } else {
            root
        };
        fs::rename(&root, &java_dir).map_err(|e| format!("Failed to rename Java dir: {}", e))?;
    } else {
        return Err(format!(
            "Could not find {} in extracted Java {} archive",
            java_exe_name(),
            major
        ));
    }

    fs::remove_dir_all(&temp_extract).ok();
    fs::remove_file(&zip_path).ok();

    app.emit(
        "download-progress",
        ProgressPayload {
            stage: "java".to_string(),
            current: 100,
            total: 100,
            message: format!("Java {} installed!", major),
        },
    )
    .ok();

    Ok(java_executable(&java_dir))
}

// Mojang's own per-version manifest already states which Java major version a release needs
// (javaVersion.majorVersion in the version JSON) - authoritative for every version ever
// released, including future ones, so this doesn't need a hand-maintained version table.
// Versions old enough to omit the field entirely (pre-1.6-ish) predate the URLClassLoader
// system classloader change, so they need the same legacy Java 8 baseline.
// Scans versions/ for the Forge/NeoForge profile that inherits from `version` - these loaders
// don't have a predictable folder name the way Fabric's {version}-fabric does, so this has to
// search. Shared by launch_game (needs the parsed profile) and is_game_downloaded (just needs
// to know one exists).
pub fn find_loader_profile(
    launcher_dir: &PathBuf,
    mod_loader: &str,
    version: &str,
) -> Option<serde_json::Value> {
    let versions_dir = launcher_dir.join("versions");
    let entries = fs::read_dir(&versions_dir).ok()?;
    for entry in entries.flatten() {
        let name = entry.file_name().to_string_lossy().to_string();
        if !name.contains(mod_loader) {
            continue;
        }
        let f_json = entry.path().join(format!("{}.json", name));
        if !f_json.exists() {
            continue;
        }
        let Ok(text) = fs::read_to_string(&f_json) else {
            continue;
        };
        let Ok(json) = serde_json::from_str::<serde_json::Value>(&text) else {
            continue;
        };
        if json["inheritsFrom"].as_str() == Some(version) || name.contains(version) {
            return Some(json);
        }
    }
    None
}

// Downloads a mod-loader installer jar and runs it with --installClient. Forge and NeoForge both
// work identically from here on - only how the caller found "the latest version for this MC
// version" differs (NeoForge: maven-metadata.xml, Forge: promotions_slim.json), which happens
// before this is called. Best-effort like the original code: a failure here is logged to the
// console and installer_log_{log_stem}.txt, never aborts the overall download_game call.
pub async fn run_modloader_installer(
    app: &AppHandle,
    launcher_dir: &PathBuf,
    client: &reqwest::Client,
    loader_label: &str,
    log_stem: &str,
    installer_url: &str,
    installer_path: &PathBuf,
) {
    // The installer jar is executed, so it must match the SHA-1 its maven publishes next to it. A
    // truncated, corrupted or swapped file (including a stale cached copy) is deleted and fetched
    // again once; if it still does not match, nothing is run.
    let expected_sha1 = match client
        .get(format!("{}.sha1", installer_url))
        .send()
        .await
        .and_then(|r| r.error_for_status())
    {
        Ok(res) => res
            .text()
            .await
            .ok()
            .and_then(|t| t.split_whitespace().next().map(|h| h.to_ascii_lowercase()))
            .filter(|h| h.len() == 40 && h.chars().all(|c| c.is_ascii_hexdigit())),
        Err(_) => None,
    };
    let Some(expected_sha1) = expected_sha1 else {
        app.emit(
            "console-log",
            format!("[ERROR] Could not get a checksum for the {} installer; not running it.", loader_label),
        )
        .ok();
        return;
    };
    let mut verified = false;
    for _ in 0..2 {
        if download_file(client, installer_url, installer_path, None).await.is_ok()
            && file_matches_sha1(installer_path, &expected_sha1)
        {
            verified = true;
            break;
        }
        let _ = fs::remove_file(installer_path);
    }
    if !verified {
        app.emit(
            "console-log",
            format!("[ERROR] The {} installer failed its checksum check; not running it.", loader_label),
        )
        .ok();
        return;
    }

    let profiles_path = launcher_dir.join("launcher_profiles.json");
    if !profiles_path.exists() {
        fs::write(&profiles_path, "{\"profiles\":{}}").ok();
    }

    let java_exe = java_executable(&launcher_dir.join("runtime").join("java-21"));
    app.emit(
        "console-log",
        format!("[System] Running {} installer...", loader_label),
    )
    .ok();

    let out = Command::new(&java_exe)
        .arg("-jar")
        .arg(installer_path)
        .arg("--installClient")
        .arg(launcher_dir)
        .output();

    match out {
        Ok(output) => {
            let stdout = String::from_utf8_lossy(&output.stdout);
            let stderr = String::from_utf8_lossy(&output.stderr);
            fs::write(
                launcher_dir.join(format!("installer_log_{}.txt", log_stem)),
                format!("STDOUT:\n{}\n\nSTDERR:\n{}", stdout, stderr),
            )
            .ok();

            if !output.status.success() {
                app.emit(
                    "console-log",
                    format!("[ERROR] {} Installer failed.", loader_label),
                )
                .ok();
            } else {
                app.emit(
                    "console-log",
                    format!("[System] {} installed successfully.", loader_label),
                )
                .ok();
            }
        }
        Err(_) => {
            app.emit(
                "console-log",
                format!(
                    "[ERROR] Failed to execute {} installer Java process.",
                    loader_label
                ),
            )
            .ok();
        }
    }
}

pub fn required_java_major(version_info: &VersionInfo) -> u32 {
    version_info
        .java_version
        .as_ref()
        .map(|j| j.major_version)
        .filter(|&m| m > 0)
        .unwrap_or(8)
}


pub async fn download_game(
    app: AppHandle,
    state: State<'_, AppState>,
    version: String,
    mod_loader: String,
) -> Result<String, String> {
    let client = reqwest::Client::new();

    // 1) Fetch version manifest
    app.emit(
        "download-progress",
        ProgressPayload {
            stage: "game".to_string(),
            current: 0,
            total: 100,
            message: "Fetching version manifest...".to_string(),
        },
    )
    .ok();

    let manifest: VersionManifest = client
        .get("https://piston-meta.mojang.com/mc/game/version_manifest_v2.json")
        .send()
        .await
        .map_err(|e| format!("Failed to fetch manifest: {}", e))?
        .json()
        .await
        .map_err(|e| format!("Failed to parse manifest: {}", e))?;

    let version_entry = manifest
        .versions
        .iter()
        .find(|v| v.id == *version)
        .ok_or_else(|| format!("Version {} not found in manifest", version))?;

    // 2) Fetch version JSON
    app.emit(
        "download-progress",
        ProgressPayload {
            stage: "game".to_string(),
            current: 5,
            total: 100,
            message: format!("Fetching {} version data...", version),
        },
    )
    .ok();

    let version_json_path = state
        .launcher_dir
        .join("versions")
        .join(&version)
        .join(format!("{}.json", version));

    let version_info_text = client
        .get(&version_entry.url)
        .send()
        .await
        .map_err(|e| format!("Failed to fetch version JSON: {}", e))?
        .text()
        .await
        .map_err(|e| format!("Failed to read version JSON: {}", e))?;

    if let Some(parent) = version_json_path.parent() {
        fs::create_dir_all(parent).ok();
    }
    fs::write(&version_json_path, &version_info_text)
        .map_err(|e| format!("Failed to save version JSON: {}", e))?;

    let version_info: VersionInfo = serde_json::from_str(&version_info_text)
        .map_err(|e| format!("Failed to parse version JSON: {}", e))?;

    // Fetch whatever Java runtime this version actually needs as part of installing it, not as
    // a surprise extra download the first time someone hits Play.
    ensure_java_runtime(&app, &state, required_java_major(&version_info)).await?;

    // 3) Download client JAR
    app.emit(
        "download-progress",
        ProgressPayload {
            stage: "game".to_string(),
            current: 10,
            total: 100,
            message: "Downloading client JAR...".to_string(),
        },
    )
    .ok();

    let client_jar = state
        .launcher_dir
        .join("versions")
        .join(&version)
        .join(format!("{}.jar", version));

    download_file(
        &client,
        &version_info.downloads.client.url,
        &client_jar,
        Some(&version_info.downloads.client.sha1),
    )
    .await?;

    // 4) Download libraries concurrently
    let mut applicable_libs: Vec<Library> = version_info
        .libraries
        .into_iter()
        .filter(|lib| library_applies(lib))
        .collect();

    // Fabric integration
    if mod_loader == "fabric" || mod_loader == "leather" {
        app.emit(
            "download-progress",
            ProgressPayload {
                stage: "game".to_string(),
                current: 12,
                total: 100,
                message: "Fetching Fabric profile...".to_string(),
            },
        )
        .ok();

        let meta_base = if version == "1.8.9" || version.starts_with("1.8.") {
            "https://meta.legacyfabric.net/v2"
        } else {
            "https://meta.fabricmc.net/v2"
        };
        let loaders_url = format!("{}/versions/loader/{}", meta_base, version);
        if let Ok(resp) = client.get(&loaders_url).send().await {
            if let Ok(loaders) = resp.json::<Vec<serde_json::Value>>().await {
                if let Some(latest) = loaders.get(0) {
                    if let Some(loader_version) = latest["loader"]["version"].as_str() {
                        let profile_url = format!(
                            "{}/versions/loader/{}/{}/profile/json",
                            meta_base, version, loader_version
                        );
                        let profile_resp = client
                            .get(&profile_url)
                            .send()
                            .await
                            .map_err(|e| format!("Failed to fetch Fabric profile: {}", e))?;
                        if let Ok(profile_text) = profile_resp.text().await {
                            let fabric_dir = state
                                .launcher_dir
                                .join("versions")
                                .join(format!("{}-fabric", version));
                            fs::create_dir_all(&fabric_dir).ok();
                            fs::write(
                                fabric_dir.join(format!("{}-fabric.json", version)),
                                &profile_text,
                            )
                            .ok();

                            if let Ok(profile) =
                                serde_json::from_str::<serde_json::Value>(&profile_text)
                            {
                                if let Some(libs) = profile["libraries"].as_array() {
                                    for lib_val in libs {
                                        if let Ok(lib) =
                                            serde_json::from_value::<Library>(lib_val.clone())
                                        {
                                            applicable_libs.push(lib);
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // NeoForge integration
    if mod_loader == "neoforge" {
        app.emit(
            "download-progress",
            ProgressPayload {
                stage: "game".to_string(),
                current: 12,
                total: 100,
                message: "Running NeoForge Installer (this may take a few minutes)...".to_string(),
            },
        )
        .ok();

        // Very basic XML extraction for latest 21.x version
        if let Ok(metadata) = client
            .get("https://maven.neoforged.net/releases/net/neoforged/neoforge/maven-metadata.xml")
            .send()
            .await
        {
            if let Ok(xml) = metadata.text().await {
                let mut latest_nf_version = String::new();
                for line in xml.lines() {
                    if line.contains("<version>") && line.contains("</version>") {
                        if let (Some(s), Some(e)) =
                            (line.find("<version>"), line.find("</version>"))
                        {
                            if s + 9 <= e {
                                latest_nf_version = line[s + 9..e].to_string();
                            }
                        }
                    }
                }

                if !latest_nf_version.is_empty() {
                    let installer_url = format!("https://maven.neoforged.net/releases/net/neoforged/neoforge/{}/neoforge-{}-installer.jar", latest_nf_version, latest_nf_version);
                    let installer_path = state
                        .launcher_dir
                        .join(format!("neoforge-{}-installer.jar", latest_nf_version));
                    run_modloader_installer(
                        &app,
                        &state.launcher_dir,
                        &client,
                        "NeoForge",
                        "neoforge",
                        &installer_url,
                        &installer_path,
                    )
                    .await;
                }
            }
        }
    }

    // Forge integration
    if mod_loader == "forge" {
        app.emit(
            "download-progress",
            ProgressPayload {
                stage: "game".to_string(),
                current: 12,
                total: 100,
                message: "Running Forge Installer (this may take a few minutes)...".to_string(),
            },
        )
        .ok();

        if let Ok(resp) = client.get("https://files.minecraftforge.net/maven/net/minecraftforge/forge/promotions_slim.json").send().await {
            if let Ok(promos) = resp.json::<serde_json::Value>().await {
                let latest_key = format!("{}-latest", version);
                if let Some(forge_ver) = promos["promos"].get(&latest_key).and_then(|v| v.as_str()) {
                    let full_version = format!("{}-{}", version, forge_ver);
                    let installer_url = format!("https://maven.minecraftforge.net/net/minecraftforge/forge/{}/forge-{}-installer.jar", full_version, full_version);
                    let installer_path = state.launcher_dir.join(format!("forge-{}-installer.jar", full_version));
                    run_modloader_installer(&app, &state.launcher_dir, &client, "Forge", "forge", &installer_url, &installer_path).await;
                }
            }
        }
    }

    let total_libs = applicable_libs.len();
    let completed_libs = Arc::new(tokio::sync::Mutex::new(0usize));

    let mut lib_downloads: Vec<
        std::pin::Pin<Box<dyn std::future::Future<Output = Result<(), String>> + Send>>,
    > = Vec::new();
    for lib in applicable_libs {
        if let Some(downloads) = &lib.downloads {
            let mut artifacts = Vec::new();
            if let Some(artifact) = &downloads.artifact {
                artifacts.push(artifact);
            }
            if let Some(classifiers) = &downloads.classifiers {
                if let Some(natives) = classifiers.get(&format!("natives-{}", native_os_name())) {
                    artifacts.push(natives);
                }
            }

            for artifact in artifacts {
                let lib_path = state.launcher_dir.join("libraries").join(&artifact.path);
                let client = client.clone();
                let url = artifact.url.clone();
                let sha1 = artifact.sha1.clone();
                let app = app.clone();
                let completed_libs = completed_libs.clone();

                lib_downloads.push(Box::pin(async move {
                    let res = download_file(&client, &url, &lib_path, Some(&sha1)).await;
                    report_lib_progress(&app, &completed_libs, total_libs).await;
                    res
                }));
            }
        } else if let Some(url) = &lib.url {
            let coord = if let Some(natives) = &lib.natives {
                match natives.get(native_os_name()) {
                    Some(cls) => format!("{}:{}", lib.name, cls.replace("${arch}", "64")),
                    None => continue,
                }
            } else {
                lib.name.clone()
            };
            if let Some(maven_path) = maven_to_path(&coord) {
                let lib_path = state.launcher_dir.join("libraries").join(&maven_path);
                // Fabric maven paths need to append the maven path to the base url
                let mut full_url = url.clone();
                if !full_url.ends_with('/') {
                    full_url.push('/');
                }
                full_url.push_str(&maven_path);

                let client = client.clone();
                let app = app.clone();
                let completed_libs = completed_libs.clone();

                lib_downloads.push(Box::pin(async move {
                    let res = download_file(&client, &full_url, &lib_path, None).await;
                    report_lib_progress(&app, &completed_libs, total_libs).await;
                    res
                }));
            }
        }
    }

    stream::iter(lib_downloads)
        .buffer_unordered(16)
        .collect::<Vec<_>>()
        .await
        .into_iter()
        .collect::<Result<Vec<_>, _>>()?;

    // 5) Download asset index
    app.emit(
        "download-progress",
        ProgressPayload {
            stage: "game".to_string(),
            current: 60,
            total: 100,
            message: "Downloading asset index...".to_string(),
        },
    )
    .ok();

    let asset_index_path = state
        .launcher_dir
        .join("assets")
        .join("indexes")
        .join(format!("{}.json", version_info.asset_index.id));

    download_file(
        &client,
        &version_info.asset_index.url,
        &asset_index_path,
        Some(&version_info.asset_index.sha1),
    )
    .await?;

    // 6) Download asset objects
    // 6) Download asset objects concurrently
    let asset_index_text = fs::read_to_string(&asset_index_path)
        .map_err(|e| format!("Failed to read asset index: {}", e))?;
    let asset_index: AssetIndex = serde_json::from_str(&asset_index_text)
        .map_err(|e| format!("Failed to parse asset index: {}", e))?;

    let total_assets = asset_index.objects.len();
    let assets_dir = state.launcher_dir.join("assets").join("objects");
    let completed_assets = Arc::new(tokio::sync::Mutex::new(0usize));

    // Pre-1.6 versions ("legacy" asset index) don't understand the modern content-hash object
    // store - the client reads resources (like the window icon, right at launch) by their real
    // path. When the index says so, materialize a second, named copy under assets/virtual/{id}/
    // alongside the hash store.
    let needs_virtual = asset_index.is_virtual || asset_index.map_to_resources;
    let virtual_dir = state
        .launcher_dir
        .join("assets")
        .join("virtual")
        .join(&version_info.assets);

    let mut asset_downloads = Vec::new();
    for (name, obj) in asset_index.objects.iter() {
        let hash_prefix = &obj.hash[..2];
        let asset_path = assets_dir.join(hash_prefix).join(&obj.hash);
        let asset_url = format!(
            "https://resources.download.minecraft.net/{}/{}",
            hash_prefix, obj.hash
        );
        let client = client.clone();
        let hash = obj.hash.clone();
        let app = app.clone();
        let completed_assets = completed_assets.clone();
        let name = name.clone();
        let virtual_path = needs_virtual.then(|| virtual_dir.join(&name));

        asset_downloads.push(async move {
            let res = download_file(&client, &asset_url, &asset_path, Some(&hash)).await;

            if res.is_ok() {
                if let Some(ref vpath) = virtual_path {
                    if !vpath.exists() {
                        if let Some(parent) = vpath.parent() {
                            fs::create_dir_all(parent).ok();
                        }
                        fs::copy(&asset_path, vpath).ok();
                    }
                }
            }

            let mut count = completed_assets.lock().await;
            *count += 1;

            if *count % 50 == 0 || *count == total_assets {
                app.emit(
                    "download-progress",
                    ProgressPayload {
                        stage: "game".to_string(),
                        current: 60 + ((*count as u64 * 38) / total_assets as u64),
                        total: 100,
                        message: format!("Downloading assets... ({}/{})", *count, total_assets),
                    },
                )
                .ok();
            }
            res
        });
    }

    stream::iter(asset_downloads)
        .buffer_unordered(32)
        .collect::<Vec<_>>()
        .await
        .into_iter()
        .collect::<Result<Vec<_>, _>>()?;

    app.emit(
        "download-progress",
        ProgressPayload {
            stage: "game".to_string(),
            current: 100,
            total: 100,
            message: "Game files ready!".to_string(),
        },
    )
    .ok();

    let installed_marker = state
        .launcher_dir
        .join("versions")
        .join(&version)
        .join(".installed");
    fs::write(&installed_marker, "1").ok();

    Ok("Game downloaded successfully".to_string())
}


#[derive(serde::Serialize)]
pub struct CdnStatus {
    pub online: bool,
    pub latency_ms: u64,
}

pub async fn check_cdn_status() -> Result<CdnStatus, String> {
    let client = reqwest::Client::builder()
        .timeout(std::time::Duration::from_secs(1))
        .build()
        .map_err(|e| e.to_string())?;

    let start = std::time::Instant::now();
    // Any HTTP response - even a 404 - proves the server is up and answering requests. Only a
    // connection failure (refused, timed out, DNS) means the CDN is actually unreachable; a
    // missing file on an otherwise-live server isn't the same failure and shouldn't be reported
    // as one.
    match client
        .head(format!("{}/assets/mods/versions.json", api_base()))
        .send()
        .await
    {
        Ok(_) => Ok(CdnStatus {
            online: true,
            latency_ms: start.elapsed().as_millis() as u64,
        }),
        Err(_) => Ok(CdnStatus {
            online: false,
            latency_ms: start.elapsed().as_millis() as u64,
        }),
    }
}

pub enum VerifiedReplace {
    Replaced { had_existing: bool },
    KeptCached { reason: String },
    UpToDate,
}

pub fn verify_and_replace(
    dest: &PathBuf,
    bytes: &[u8],
    expected_sha1: Option<&str>,
) -> Result<VerifiedReplace, String> {
    if let Some(expected) = expected_sha1 {
        let mut hasher = Sha1::new();
        hasher.update(bytes);
        let actual = format!("{:x}", hasher.finalize());
        if actual != expected {
            if dest.exists() {
                return Ok(VerifiedReplace::KeptCached {
                    reason: format!("SHA1 mismatch (expected {}, got {})", expected, actual),
                });
            }
            return Err(format!(
                "SHA1 mismatch: expected {}, got {}. Download may be corrupted.",
                expected, actual
            ));
        }

        // If existing file on disk already matches expected SHA1, skip overwriting to avoid Windows file locks
        if dest.exists() {
            if let Ok(existing_bytes) = fs::read(dest) {
                let mut existing_hasher = Sha1::new();
                existing_hasher.update(&existing_bytes);
                if format!("{:x}", existing_hasher.finalize()) == expected {
                    return Ok(VerifiedReplace::UpToDate);
                }
            }
        }
    }

    let tmp_path = dest.with_extension("jar.tmp");
    if let Err(e) = fs::write(&tmp_path, bytes) {
        if dest.exists() {
            return Ok(VerifiedReplace::UpToDate);
        }
        return Err(format!("Failed to write temp file: {}", e));
    }

    let had_existing = dest.exists();
    if had_existing {
        fs::remove_file(dest).ok();
    }

    if let Err(e) = fs::rename(&tmp_path, dest) {
        fs::remove_file(&tmp_path).ok();
        if had_existing {
            return Ok(VerifiedReplace::UpToDate);
        }
        return Err(format!("Failed to replace {}: {}", dest.display(), e));
    }

    Ok(VerifiedReplace::Replaced { had_existing })
}


#[derive(serde::Serialize)]
pub struct CompanionModResult {
    pub action: String, // "updated", "up_to_date", "cached_offline", "fresh_install", "error"
    pub version: Option<String>,
    pub message: String,
}

// Used to have no signing check. Now it has TWO Ed25519 minisign keys, triple hashes (SHA-1/256/512),
// byte-length pinning, ZIP magic checks, and path-bound trusted comments. Nobody can flame us now.
pub async fn inject_companion_mod(
    app: AppHandle,
    state: State<'_, AppState>,
    instance_id: String,
    version: String,
) -> Result<CompanionModResult, String> {
    // Dev builds can keep whatever companion jar is installed (that's how test builds get tested).
    // Beta builds default to the same behaviour, so a jar installed from a bundle survives a launch.
    if load_dev_settings(&state.launcher_dir).skip_mod_updates
        || load_beta_settings(&state.launcher_dir).disable_mod_updates
    {
        return Ok(CompanionModResult {
            action: "skipped".to_string(),
            version: None,
            message: "Mod auto-update is off; keeping the installed mods".to_string(),
        });
    }

    let mod_path = instance_dir(&state, &instance_id)?
        .join("mods")
        .join("LeatherCompanion.jar");

    fs::create_dir_all(mod_path.parent().unwrap()).ok();

    // Resolve CDN artifacts from the manifest. Schema 2 lists explicit paths per Minecraft
    // version, so publishing a new MC version no longer requires a launcher release; older
    // manifests fall back to the original folder/bridge-name heuristics.
    let manifest_url = format!("{}/assets/mods/versions.json", api_base());
    let manifest_alpha_url = format!("{}/assets/mods/versions.json.alpha.sig", api_base());
    let manifest_omega_url = format!("{}/assets/mods/versions.json.omega.sig", api_base());
    let client = reqwest::Client::builder()
        .timeout(std::time::Duration::from_secs(10))
        .build()
        .map_err(|e| e.to_string())?;
    // Last-known-good cache: a CDN/API hiccup must not block a launch, and the manifest is small.
    let manifest_cache = state.launcher_dir.join("cache").join("mods-manifest.json");
    let fetched_manifest: Option<serde_json::Value> = async {
        let raw = client.get(&manifest_url).send().await.ok()?;
        if !raw.status().is_success() {
            return None;
        }
        let manifest_bytes = raw.bytes().await.ok()?;
        let alpha_res = client.get(&manifest_alpha_url).send().await.ok()?;
        let omega_res = client.get(&manifest_omega_url).send().await.ok()?;
        if !alpha_res.status().is_success() || !omega_res.status().is_success() {
            return None;
        }
        let alpha_sig = alpha_res.text().await.ok()?;
        let omega_sig = omega_res.text().await.ok()?;
        mod_signing::verify_manifest(&manifest_bytes, &alpha_sig, &omega_sig).ok()?;
        serde_json::from_slice::<serde_json::Value>(&manifest_bytes).ok()
    }
    .await;
    if let Some(json) = &fetched_manifest {
        if let Ok(bytes) = serde_json::to_vec(json) {
            if let Some(parent) = manifest_cache.parent() {
                let _ = fs::create_dir_all(parent);
            }
            // Atomic replace: two launchers racing must never leave a half-written cache.
            let tmp = manifest_cache.with_extension("json.tmp");
            if fs::write(&tmp, bytes).is_ok() {
                let _ = fs::rename(&tmp, &manifest_cache);
            }
        }
    }
    let manifest_json: Option<serde_json::Value> = fetched_manifest.or_else(|| {
        fs::read(&manifest_cache)
            .ok()
            .and_then(|bytes| serde_json::from_slice::<serde_json::Value>(&bytes).ok())
    });
    let assets = resolve_mod_assets(manifest_json.as_ref(), &version);

    // Manifest down but CDN up is the dangerous middle state: the hash is our only integrity
    // check, so never install a fresh download without it. Prefer what already ships or is cached.
    if manifest_json.is_none() {
        if let Some(bundled) = bundled_asset(&app, &assets.companion_path) {
            fs::copy(&bundled, &mod_path)
                .map_err(|e| format!("Failed to copy bundled Companion Mod: {}", e))?;
            copy_bundled_bridge(&app, mod_path.parent().unwrap(), &assets.bridge_path)?;
            return Ok(CompanionModResult {
                action: "downloaded".to_string(),
                version: None,
                message: "Manifest unavailable - installed bundled Companion Mod".to_string(),
            });
        }
        if mod_path.exists() {
            copy_bundled_bridge(&app, mod_path.parent().unwrap(), &assets.bridge_path)?;
            return Ok(CompanionModResult {
                action: "cached_offline".to_string(),
                version: None,
                message: "Manifest unavailable - keeping cached Companion Mod".to_string(),
            });
        }
        return Err(
            "Manifest unavailable and no cached or bundled Companion Mod exists".to_string(),
        );
    }

    let cdn_url = asset_url(&assets.companion_path);
    let cdn_online = matches!(client.head(&cdn_url).send().await, Ok(res) if res.status().is_success());

    if !cdn_online {
        if let Some(local_dev_mod) = bundled_asset(&app, &assets.companion_path) {
            fs::copy(&local_dev_mod, &mod_path)
                .map_err(|e| format!("Failed to copy bundled Companion Mod: {}", e))?;
            copy_bundled_bridge(&app, mod_path.parent().unwrap(), &assets.bridge_path)?;
            return Ok(CompanionModResult {
                action: "downloaded".to_string(),
                version: None,
                message: "Copied local Companion Mod artifact".to_string(),
            });
        }
        if mod_path.exists() {
            copy_bundled_bridge(&app, mod_path.parent().unwrap(), &assets.bridge_path)?;
            return Ok(CompanionModResult {
                action: "cached_offline".to_string(),
                version: None,
                message: "CDN unreachable - using cached Companion Mod".to_string(),
            });
        }
        return Err(
            "CDN is unreachable and no cached Companion Mod exists. Cannot proceed.".to_string(),
        );
    }

    let manifest_sha1 = assets.companion_sha1.clone();
    let bridge_sha1 = assets.bridge_sha1.clone();

    // Runs regardless of whether the companion mod itself needs updating below - LeatherBridge
    // is a separate jar on its own release cadence.
    download_leather_bridge(
        &app,
        &client,
        mod_path.parent().unwrap(),
        bridge_sha1,
        &assets.bridge_path,
        assets.bridge_sig.as_ref(),
    )    .await?;

    if let Some(ref expected_sha1) = manifest_sha1 {
        if mod_path.exists() && file_matches_sha1(&mod_path, expected_sha1) {
            return Ok(CompanionModResult {
                action: "up_to_date".to_string(),
                version: None,
                message: "Companion Mod is up-to-date".to_string(),
            });
        }
    }

    // A fresh install with no cached jar falls back to the copy bundled with the installer
    // instead of failing outright when the download itself goes wrong.
    let bundled_fallback = |reason: String| -> Result<CompanionModResult, String> {
        if mod_path.exists() {
            return Ok(CompanionModResult {
                action: "cached_offline".to_string(),
                version: None,
                message: format!("{} - using cached Companion Mod", reason),
            });
        }
        if let Some(bundled) = bundled_asset(&app, &assets.companion_path) {
            fs::copy(&bundled, &mod_path)
                .map_err(|e| format!("Failed to copy bundled Companion Mod: {}", e))?;
            return Ok(CompanionModResult {
                action: "downloaded".to_string(),
                version: None,
                message: format!("{} - installed bundled Companion Mod", reason),
            });
        }
        Err(format!("{} and no cached or bundled Companion Mod exists", reason))
    };

    let response = match client.get(&cdn_url).send().await {
        Ok(response) => response,
        Err(e) => return bundled_fallback(format!("Failed to download companion mod: {}", e)),
    };

    if !response.status().is_success() {
        return bundled_fallback(format!("CDN returned HTTP {}", response.status()));
    }

    let bytes = match response.bytes().await {
        Ok(bytes) => bytes,
        Err(e) => return bundled_fallback(format!("Failed to read response body: {}", e)),
    };

    // A fresh download with no hash to check it against is a download we cannot trust -
    // the manifest being missing/stale/unreachable is not a reason to install whatever the
    // CDN just handed back. Fall back to the cached/bundled jar instead of writing it.
    if manifest_sha1.is_none() {
        return bundled_fallback(
            "No checksum for this version in the manifest, refusing to install an unverified download"
                .to_string(),
        );
    }

    match &assets.companion_sig {
        Some(spec) => {
            if let Err(reason) = mod_signing::verify_mod_jar(&assets.companion_path, &bytes, spec) {
                return bundled_fallback(format!("Companion Mod signature rejected ({})", reason));
            }
        }
        None => {
            return bundled_fallback(
                "Companion Mod entry is missing dual signatures, refusing to install".to_string(),
            );
        }
    }

    match verify_and_replace(&mod_path, &bytes, manifest_sha1.as_deref())? {
        VerifiedReplace::UpToDate => Ok(CompanionModResult {
            action: "up_to_date".to_string(),
            version: None,
            message: "Companion Mod is up-to-date".to_string(),
        }),
        VerifiedReplace::KeptCached { reason } => Ok(CompanionModResult {
            action: "cached_offline".to_string(),
            version: None,
            message: format!("{} - keeping cached mod", reason),
        }),
        VerifiedReplace::Replaced { had_existing } => Ok(CompanionModResult {
            action: if had_existing {
                "updated"
            } else {
                "fresh_install"
            }
            .to_string(),
            version: None,
            message: "Companion Mod downloaded successfully".to_string(),
        }),
    }
}

pub fn bundled_asset(app: &AppHandle, relative_path: &str) -> Option<PathBuf> {
    let workspace_path = PathBuf::from(relative_path);
    if workspace_path.is_file() {
        return Some(workspace_path);
    }
    let resolved = app.resource_dir.join(relative_path);
    if resolved.is_file() {
        return Some(resolved);
    }
    // Installs from 1.0.8 and earlier put each resource inside a same-named folder
    // (e.g. LeatherCompanion.jar\LeatherCompanion.jar). Copying the folder itself fails with
    // "Access is denied", so look for the nested file instead.
    let nested = resolved.join(resolved.file_name()?);
    nested.is_file().then_some(nested)
}

/// The bridge jar published on the CDN for a Minecraft version. 1.8.9 and 26.x each need their
/// own build (different mappings); every 1.21.x shares LeatherBridge.jar. It is always installed
/// into the instance as LeatherBridge.jar.
pub fn bridge_filename_for(version: &str) -> &'static str {
    match version {
        "1.8.9" => "LeatherBridge-1.8.9.jar",
        "26.1" => "LeatherBridge-26.1.jar",
        "26.2" => "LeatherBridge-26.2.jar",
        "26.3" => "LeatherBridge-26.3.jar",
        "26.4" => "LeatherBridge-26.4.jar",
        _ => "LeatherBridge.jar",
    }
}


/// CDN-relative artifact paths for one Minecraft version, resolved from the manifest.
#[derive(Debug, Clone)]
pub struct ResolvedModAssets {
    /// e.g. "assets/mods/26.3/LeatherCompanion.jar"
    pub companion_path: String,
    pub companion_sha1: Option<String>,
    pub companion_sig: Option<mod_signing::SignedJarSpec>,
    /// e.g. "assets/mods/bridge/LeatherBridge-26.3.jar"
    pub bridge_path: String,
    pub bridge_sha1: Option<String>,
    pub bridge_sig: Option<mod_signing::SignedJarSpec>,
}

fn parse_signed_jar_spec(entry: &serde_json::Value, prefix: &str) -> Option<mod_signing::SignedJarSpec> {
    Some(mod_signing::SignedJarSpec {
        sha1: entry.get(&format!("{}_sha1", prefix))?.as_str()?.to_string(),
        sha256: entry.get(&format!("{}_sha256", prefix))?.as_str()?.to_string(),
        sha512: entry.get(&format!("{}_sha512", prefix))?.as_str()?.to_string(),
        size: entry.get(&format!("{}_size", prefix))?.as_u64()?,
        sig_alpha: entry.get(&format!("{}_sig_alpha", prefix))?.as_str()?.to_string(),
        sig_omega: entry.get(&format!("{}_sig_omega", prefix))?.as_str()?.to_string(),
    })
}

/// Pre-schema-2 folder rule: every 1.21.x shipped from the 1.21.1 folder, 26.2 had its own,
/// everything else used the version string verbatim.
fn legacy_asset_version(version: &str) -> String {
    if version.starts_with("1.21") {
        "1.21.1".to_string()
    } else if version == "26.2" {
        "26.2".to_string()
    } else {
        version.to_string()
    }
}

fn default_bridge_path(version: &str) -> String {
    if version.starts_with("26.") && !matches!(version, "26.1" | "26.2" | "26.3" | "26.4") {
        format!("assets/mods/bridge/LeatherBridge-{}.jar", version)
    } else {
        format!("assets/mods/bridge/{}", bridge_filename_for(version))
    }
}

/// Absolute URLs pass through; relative ones are CDN paths under the API base.
fn asset_url(path: &str) -> String {
    if path.starts_with("http://") || path.starts_with("https://") {
        path.to_string()
    } else {
        format!("{}/{}", api_base(), path.trim_start_matches('/'))
    }
}

fn normalize_asset_path(path: &str) -> String {
    let p = path.trim_start_matches('/');
    if p.starts_with("assets/") {
        p.to_string()
    } else {
        format!("assets/mods/{}", p)
    }
}

fn manifest_mod_sha1(manifest: Option<&serde_json::Value>, mod_id: &str, keys: &[&str]) -> Option<String> {
    let m = manifest?;
    let entry = m.get("mods")?.get(mod_id)?;
    if let Some(versions) = entry.get("versions") {
        for key in keys {
            if let Some(sha1) = versions.get(*key).and_then(|v| v.get("sha1")).and_then(|v| v.as_str()) {
                return Some(sha1.to_string());
            }
        }
    }
    entry.get("sha1").and_then(|v| v.as_str()).map(str::to_string)
}

/// Resolve the Companion + Bridge artifacts for a Minecraft version.
///
/// Schema 2 manifests carry explicit CDN paths per version, so a new Minecraft version is a
/// manifest entry and two uploads - no launcher update. Older manifests keep the original
/// folder-name and bridge-filename heuristics, so a v1 CDN still works with this launcher.
pub fn resolve_mod_assets(manifest: Option<&serde_json::Value>, version: &str) -> ResolvedModAssets {
    let legacy_version = legacy_asset_version(version);
    let legacy_keys: [&str; 2] = [legacy_version.as_str(), version];
    let legacy = || ResolvedModAssets {
        companion_path: format!("assets/mods/{}/LeatherCompanion.jar", legacy_version),
        companion_sha1: manifest_mod_sha1(manifest, "LeatherCompanion", &legacy_keys),
        companion_sig: None,
        bridge_path: default_bridge_path(version),
        bridge_sha1: manifest_mod_sha1(manifest, "LeatherBridge", &legacy_keys),
        bridge_sig: None,
    };

    let Some(m) = manifest else { return legacy() };
    if m.get("schema").and_then(|v| v.as_u64()).unwrap_or(0) < 2 {
        return legacy();
    }
    let entry = m
        .get("minecraft")
        .and_then(|mc| {
            if let Some(exact) = mc.get(version) {
                return Some(exact);
            }
            // Patch releases use the base build: 26.3.1 -> 26.3. The dot keeps 1.21.11 from
            // matching 1.21.1.
            mc.as_object()?
                .iter()
                .filter(|(key, _)| version.starts_with(&format!("{}.", key)))
                .max_by_key(|(key, _)| key.len())
                .map(|(_, value)| value)
        });
    let Some(entry) = entry else {
        return legacy();
    };
    let Some(companion) = entry.get("companion").and_then(|v| v.as_str()) else {
        return legacy();
    };
    ResolvedModAssets {
        companion_path: normalize_asset_path(companion),
        companion_sha1: entry
            .get("companion_sha1")
            .and_then(|v| v.as_str())
            .map(str::to_string)
            .or_else(|| manifest_mod_sha1(manifest, "LeatherCompanion", &legacy_keys)),
        companion_sig: parse_signed_jar_spec(entry, "companion"),
        bridge_path: entry
            .get("bridge")
            .and_then(|v| v.as_str())
            .map(normalize_asset_path)
            .unwrap_or_else(|| default_bridge_path(version)),
        bridge_sha1: entry
            .get("bridge_sha1")
            .and_then(|v| v.as_str())
            .map(str::to_string)
            .or_else(|| manifest_mod_sha1(manifest, "LeatherBridge", &legacy_keys)),
        bridge_sig: parse_signed_jar_spec(entry, "bridge"),
    }
}

pub fn copy_bundled_bridge(
    app: &AppHandle,
    mods_dir: &std::path::Path,
    bridge_path: &str,
) -> Result<bool, String> {
    let Some(source) = bundled_asset(app, bridge_path) else {
        return Ok(false);
    };
    fs::copy(&source, mods_dir.join("LeatherBridge.jar"))
        .map_err(|e| format!("Failed to copy bundled {}: {}", bridge_path, e))?;
    Ok(true)
}

pub async fn download_leather_bridge(
    app: &AppHandle,
    client: &reqwest::Client,
    mods_dir: &std::path::Path,
    expected_sha1: Option<String>,
    bridge_rel_path: &str,
    expected_sig: Option<&mod_signing::SignedJarSpec>,
) -> Result<(), String> {
    let bridge_path = mods_dir.join("LeatherBridge.jar");
    let bridge_url = asset_url(bridge_rel_path);

    // Same sha1-gate as the companion mod - was previously an unconditional redownload every
    // single launch, which worked but wasted bandwidth/time for the common case of nothing
    // having changed.
    if let Some(ref expected) = expected_sha1 {
        if bridge_path.exists() && file_matches_sha1(&bridge_path, expected) {
            return Ok(());
        }
    }

    let response = match client.get(&bridge_url).send().await {
        Ok(res) if res.status().is_success() => res,
        Ok(res) => {
            if copy_bundled_bridge(app, mods_dir, bridge_rel_path)? {
                return Ok(());
            }
            if bridge_path.exists() {
                return Ok(()); // CDN hiccup - keep whatever's already installed
            }
            return Err(format!(
                "CDN returned HTTP {} fetching LeatherBridge.jar and no cached copy exists",
                res.status()
            ));
        }
        Err(e) => {
            if copy_bundled_bridge(app, mods_dir, bridge_rel_path)? {
                return Ok(());
            }
            if bridge_path.exists() {
                return Ok(());
            }
            return Err(format!("Failed to download LeatherBridge.jar: {}", e));
        }
    };

    let bytes = response
        .bytes()
        .await
        .map_err(|e| format!("Failed to read LeatherBridge.jar response body: {}", e))?;

    // Same rule as the companion mod: no hash from the manifest means we cannot trust a
    // fresh download, so don't install it - fall back to whatever's already trusted.
    if expected_sha1.is_none() || expected_sig.is_none() {
        if copy_bundled_bridge(app, mods_dir, bridge_rel_path)? {
            return Ok(());
        }
        if bridge_path.exists() {
            return Ok(());
        }
        return Err(
            "Missing checksum or dual signatures for LeatherBridge.jar in the manifest, refusing to install"
                .to_string(),
        );
    }

    if let Some(spec) = expected_sig {
        if let Err(reason) = mod_signing::verify_mod_jar(bridge_rel_path, &bytes, spec) {
            if copy_bundled_bridge(app, mods_dir, bridge_rel_path)? {
                return Ok(());
            }
            if bridge_path.exists() {
                return Ok(());
            }
            return Err(format!("LeatherBridge.jar signature rejected: {}", reason));
        }
    }

    verify_and_replace(&bridge_path, &bytes, expected_sha1.as_deref())?;
    Ok(())
}

pub fn analyze_game_crash(
    game_dir: &PathBuf,
    launched_at: std::time::SystemTime,
    app: &AppHandle,
    logs: &Arc<Mutex<HashMap<String, Vec<String>>>>,
    instance_id: &str,
) {
    let crash_reports_dir = game_dir.join("crash-reports");
    let mut latest_crash: Option<(std::time::SystemTime, PathBuf)> = None;

    if crash_reports_dir.exists() {
        if let Ok(entries) = fs::read_dir(&crash_reports_dir) {
            for entry in entries.flatten() {
                let path = entry.path();
                if path.is_file() && path.extension().map_or(false, |ext| ext == "txt") {
                    if let Ok(meta) = fs::metadata(&path) {
                        if let Ok(modified) = meta.modified() {
                            if modified < launched_at {
                                continue;
                            }
                            if latest_crash.as_ref().map_or(true, |(m, _)| modified > *m) {
                                latest_crash = Some((modified, path));
                            }
                        }
                    }
                }
            }
        }
    }

    // JVM/native failures often produce hs_err files instead of Minecraft reports.
    if let Ok(entries) = fs::read_dir(game_dir) {
        for entry in entries.flatten() {
            let path = entry.path();
            let name = entry.file_name().to_string_lossy().into_owned();
            if name.starts_with("hs_err_pid") && name.ends_with(".log") {
                if let Ok(modified) = entry.metadata().and_then(|meta| meta.modified()) {
                    if modified >= launched_at
                        && latest_crash.as_ref().map_or(true, |(m, _)| modified > *m)
                    {
                        latest_crash = Some((modified, path));
                    }
                }
            }
        }
    }
    let mut crash_text = String::new();
    let mut report_path = None;
    if let Some((_, crash_path)) = latest_crash {
        if let Ok(text) = fs::read_to_string(&crash_path) {
            crash_text = text;
            report_path = Some(crash_path);
        }
    }

    if crash_text.is_empty() {
        // This buffer is cleared at launch and belongs only to this instance.
        if let Ok(buffers) = logs.lock() {
            if let Some(lines) = buffers.get(instance_id) {
                crash_text = lines.join("\n");
            }
        }
    }
    let diagnosis = if report_path.is_some() {
        crash_analysis::diagnose(&crash_text)
    } else {
        crash_analysis::diagnose_console(&crash_text)
    };
    emit_instance_log(
        app,
        logs,
        instance_id,
        format!("[System] CRASH ANALYZER: ⚠ {}", diagnosis),
    );
    if let Some(path) = report_path {
        emit_instance_log(
            app,
            logs,
            instance_id,
            format!("[System] Crash report: {}", path.display()),
        );
    }
}

pub fn instance_event(name: &str, instance_id: &str) -> String {
    format!(
        "{}-{}",
        name,
        instance_id
            .chars()
            .filter(|c| c.is_ascii_alphanumeric() || *c == '-' || *c == '_')
            .collect::<String>()
    )
}

#[cfg(test)]
mod instance_event_tests {
    #[test]
    fn keeps_instance_channels_separate_and_safe() {
        assert_eq!(
            super::instance_event("console-log", "1.21.1 / main"),
            "console-log-1211main"
        );
        assert_ne!(
            super::instance_event("console-log", "instance-a"),
            super::instance_event("console-log", "instance-b")
        );
    }
}

pub fn buffer_instance_logs(
    buffer: &Arc<Mutex<HashMap<String, Vec<String>>>>,
    instance_id: &str,
    lines: &[String],
) {
    if let Ok(mut buffers) = buffer.lock() {
        let log = buffers.entry(instance_id.to_string()).or_default();
        log.extend_from_slice(lines);
        if log.len() > 2000 {
            log.drain(0..log.len() - 2000);
        }
    }
}

pub fn emit_instance_log(
    app: &AppHandle,
    buffer: &Arc<Mutex<HashMap<String, Vec<String>>>>,
    instance_id: &str,
    line: String,
) {
    buffer_instance_logs(buffer, instance_id, std::slice::from_ref(&line));
    app.emit("console-log", line.clone()).ok();
    app.emit(&instance_event("console-log", instance_id), line)
        .ok();
}

pub fn emit_instance_batch(
    app: &AppHandle,
    buffer: &Arc<Mutex<HashMap<String, Vec<String>>>>,
    instance_id: &str,
    lines: Vec<String>,
) {
    buffer_instance_logs(buffer, instance_id, &lines);
    app.emit("console-log-batch", lines.clone()).ok();
    app.emit(&instance_event("console-log-batch", instance_id), lines)
        .ok();
}

pub fn emit_instance_status(app: &AppHandle, instance_id: &str, running: bool) {
    let payload = GameStatusPayload { running };
    app.emit("game-status", payload.clone()).ok();
    app.emit(&instance_event("game-status", instance_id), payload)
        .ok();
}

fn read_log_lines<R: std::io::Read>(reader: R, mut on_line: impl FnMut(String)) {
    use std::io::BufRead;
    let mut reader = std::io::BufReader::new(reader);
    let mut raw = Vec::new();
    loop {
        raw.clear();
        match reader.read_until(b'\n', &mut raw) {
            Ok(0) => break,
            Ok(_) => {
                if raw.last() == Some(&b'\n') {
                    raw.pop();
                    if raw.last() == Some(&b'\r') {
                        raw.pop();
                    }
                }
                on_line(String::from_utf8_lossy(&raw).into_owned());
            }
            Err(e) if e.kind() == std::io::ErrorKind::Interrupted => continue,
            Err(_) => break,
        }
    }
}

// Batches a game process output stream (up to 50 lines, or every 100ms) before emitting, instead
// of one event per line - stdout and stderr both need this identically, just with stderr lines
// prefixed.
pub fn spawn_log_reader<R: std::io::Read + Send + 'static>(
    reader: R,
    app: AppHandle,
    buffer: Arc<Mutex<HashMap<String, Vec<String>>>>,
    instance_id: String,
    prefix: &'static str,
) {
    std::thread::spawn(move || {
        let mut batch = Vec::new();
        let mut last_emit = std::time::Instant::now();
        read_log_lines(reader, |line| {
            batch.push(format!("{}{}", prefix, line));
            if batch.len() >= 50 || last_emit.elapsed().as_millis() > 100 {
                emit_instance_batch(&app, &buffer, &instance_id, std::mem::take(&mut batch));
                last_emit = std::time::Instant::now();
            }
        });
        if !batch.is_empty() {
            emit_instance_batch(&app, &buffer, &instance_id, batch);
        }
    });
}

/// Files this machine needs to start `version_info` that are missing or damaged: the client jar
/// (hash-checked) plus every library artifact (and native classifier) that applies to this OS
/// (size-checked). A version installed on another OS, interrupted mid-download, or corrupted on
/// disk looks installed but is missing these (e.g. the Linux LWJGL natives jar), and the game
/// then dies with "Failed to locate library: liblwjgl.so" or a bad-zip error.
pub fn bad_launch_files(
    version_info: &VersionInfo,
    libraries_dir: &Path,
    client_jar: &Path,
) -> Vec<PathBuf> {
    let mut bad = Vec::new();
    if !file_matches_sha1(&client_jar.to_path_buf(), &version_info.downloads.client.sha1) {
        bad.push(client_jar.to_path_buf());
    }
    let mut check = |artifact: &LibraryArtifact| {
        let p = libraries_dir.join(&artifact.path);
        let ok = fs::metadata(&p).map(|m| m.len() == artifact.size).unwrap_or(false);
        if !ok {
            bad.push(p);
        }
    };
    for lib in &version_info.libraries {
        if !library_applies(lib) {
            continue;
        }
        let Some(downloads) = &lib.downloads else {
            continue;
        };
        if let Some(artifact) = &downloads.artifact {
            check(artifact);
        }
        if let Some(classifiers) = &downloads.classifiers {
            if let Some(natives) = classifiers.get(&format!("natives-{}", native_os_name())) {
                check(natives);
            }
        }
    }
    bad
}


pub async fn launch_game(
    app: AppHandle,
    state: State<'_, AppState>,
    account_id: String,
    version: String,
    instance_id: String,
    mod_loader: String,
    discord_token: Option<String>,
) -> Result<String, String> {
    {
        let mut proc = state.game_process.lock().map_err(|e| e.to_string())?;
        if let Some(ref mut child) = *proc {
            match child.try_wait() {
                Ok(Some(_)) => {
                    *proc = None;
                }
                Ok(None) => {
                    return Err("Game is already running!".to_string());
                }
                Err(_) => {
                    *proc = None;
                }
            }
        }
    }

    // Fresh session: clear only this instance's tail; every manager window owns its own stream.
    if let Ok(mut buffers) = state.console_log_buffer.lock() {
        buffers.remove(&instance_id);
    }

    let version_id = &version;
    let launcher_dir = &state.launcher_dir;

    // Only Leather instances ever get the companion mod, so sync is meaningless for any other
    // loader, even if a stale sync_enabled flag lingers.
    let instance_sync_enabled = load_instances(launcher_dir)
        .instances
        .iter()
        .find(|i| i.id == instance_id)
        .map(|i| i.sync_enabled && i.mod_loader == "leather")
        .unwrap_or(false);
    let sync_json_path = launcher_dir.join("sync.json");

    // Paths
    let version_dir = launcher_dir.join("versions").join(version_id);
    let client_jar = version_dir.join(format!("{}.jar", version_id));
    let version_json_path = version_dir.join(format!("{}.json", version_id));
    let libraries_dir = launcher_dir.join("libraries");
    let assets_dir = launcher_dir.join("assets");
    let game_dir = instance_dir(&state, &instance_id)?;
    let launched_at = std::time::SystemTime::now();

    // Ensure game directory exists
    fs::create_dir_all(&game_dir).ok();
    fs::create_dir_all(game_dir.join("mods")).ok();

    let read_version_info = || -> Result<VersionInfo, String> {
        let text = fs::read_to_string(&version_json_path)
            .map_err(|e| format!("Failed to read version JSON: {}", e))?;
        serde_json::from_str(&text).map_err(|e| format!("Failed to parse version JSON: {}", e))
    };
    // A missing or half-written version JSON is repaired by re-running the install, which
    // refetches it, instead of failing the launch outright.
    let version_info: VersionInfo = match read_version_info() {
        Ok(v) => v,
        Err(first) => {
            eprintln!("[launch] {} - reinstalling {}", first, version_id);
            download_game(
                app.clone(),
                state.clone(),
                version_id.clone(),
                mod_loader.clone(),
            )
            .await
            .map_err(|e| format!("Could not repair the install of {}: {} ({})", version_id, e, first))?;
            read_version_info()?
        }
    };

    // Self-heal: if anything the game needs is missing or damaged (version installed on another
    // OS, interrupted or corrupt download), re-run the install - it only fetches what is missing
    // or fails its hash check.
    let missing = bad_launch_files(&version_info, &libraries_dir, &client_jar);
    if !missing.is_empty() {
        eprintln!(
            "[launch] {} file(s) missing or damaged for {}, repairing install (first: {})",
            missing.len(),
            version_id,
            missing[0].display()
        );
        download_game(
            app.clone(),
            state.clone(),
            version_id.clone(),
            mod_loader.clone(),
        )
        .await
        .map_err(|e| format!("Could not repair the install of {}: {}", version_id, e))?;
    }

    // The runtime this version needs is fetched during install (download_game), not here - a
    // Play click shouldn't trigger a surprise Java download. If it's genuinely missing, that
    // means the version was never installed properly.
    let java_exe = java_executable(
        &launcher_dir
            .join("runtime")
            .join(format!("java-{}", required_java_major(&version_info))),
    );
    // The runtime counts as installed only if it actually runs: an interrupted extraction can leave
    // java behind without its libraries. If it does not start, drop it and fetch it again.
    let java_runs = |exe: &Path| {
        if !exe.exists() {
            return false;
        }
        let mut probe = Command::new(exe);
        probe.arg("-version").stdout(Stdio::null()).stderr(Stdio::null());
        // No console window flashing up behind the launcher on Windows.
        #[cfg(target_os = "windows")]
        {
            use std::os::windows::process::CommandExt;
            probe.creation_flags(0x0800_0000); // CREATE_NO_WINDOW
        }
        probe.status().map(|s| s.success()).unwrap_or(false)
    };
    if !java_runs(&java_exe) {
        let major = required_java_major(&version_info);
        eprintln!("[launch] Java {} missing or broken, reinstalling it", major);
        let _ = fs::remove_dir_all(launcher_dir.join("runtime").join(format!("java-{}", major)));
        ensure_java_runtime(&app, &state, major)
            .await
            .map_err(|e| format!("Java {} could not be installed: {}", major, e))?;
    }
    if !java_exe.exists() {
        return Err(format!(
            "Java {} not found for this version - try reinstalling it.",
            required_java_major(&version_info)
        ));
    }

    let mut fabric_profile: Option<serde_json::Value> = None;
    if mod_loader == "fabric" || mod_loader == "leather" {
        let fabric_json_path = launcher_dir
            .join("versions")
            .join(format!("{}-fabric", version_id))
            .join(format!("{}-fabric.json", version_id));
        let read_profile = || -> Option<serde_json::Value> {
            let text = fs::read_to_string(&fabric_json_path).ok()?;
            serde_json::from_str(&text).ok()
        };
        fabric_profile = read_profile();
        // Missing or unreadable loader profile (interrupted install): fetch it again rather than
        // silently launching without Fabric.
        if fabric_profile.is_none() {
            let _ = fs::remove_file(&fabric_json_path);
            let _ = download_game(
                app.clone(),
                state.clone(),
                version_id.clone(),
                mod_loader.clone(),
            )
            .await;
            fabric_profile = read_profile();
        }
    } else if mod_loader == "neoforge" || mod_loader == "forge" {
        fabric_profile = find_loader_profile(launcher_dir, &mod_loader, version_id);
    }

    if (mod_loader == "neoforge" || mod_loader == "forge") && fabric_profile.is_none() {
        return Err(format!(
            "Could not find {} profile inheriting from {}",
            mod_loader, version_id
        ));
    }

    let mut classpath_map: std::collections::HashMap<String, String> =
        std::collections::HashMap::new();

    for lib in &version_info.libraries {
        if !library_applies(lib) {
            continue;
        }
        if let Some(downloads) = &lib.downloads {
            if let Some(artifact) = &downloads.artifact {
                let lib_path = libraries_dir.join(&artifact.path);
                if lib_path.exists() {
                    let path_str = lib_path.to_string_lossy().to_string();
                    let key = classpath_key(&lib.name, &path_str);
                    classpath_map.insert(key, path_str);
                }
            }
            if let Some(classifiers) = &downloads.classifiers {
                if let Some(natives) = classifiers.get(&format!("natives-{}", native_os_name())) {
                    let lib_path = libraries_dir.join(&natives.path);
                    if lib_path.exists() {
                        let natives_out = version_dir.join("natives");
                        let natives_exist = natives_out.exists()
                            && fs::read_dir(&natives_out)
                                .map(|mut d| d.next().is_some())
                                .unwrap_or(false);

                        if !natives_exist {
                            let natives_out_clone = natives_out.clone();
                            let lib_path_clone = lib_path.clone();
                            tokio::task::spawn_blocking(move || {
                                if fs::create_dir_all(&natives_out_clone).is_ok() {
                                    if let Ok(file) = fs::File::open(&lib_path_clone) {
                                        if let Ok(mut archive) = zip::ZipArchive::new(file) {
                                            for i in 0..archive.len() {
                                                if let Ok(mut entry) = archive.by_index(i) {
                                                    let name = match entry.name() {
                                                        Ok(n) => n,
                                                        Err(_) => continue,
                                                    };
                                                    if !name.ends_with(&format!(
                                                        ".{}",
                                                        native_lib_extension()
                                                    )) {
                                                        continue;
                                                    }
                                                    let out_path = match entry.enclosed_name() {
                                                        Some(p) => natives_out_clone.join(p),
                                                        None => continue,
                                                    };
                                                    if !out_path.exists() {
                                                        if let Some(parent) = out_path.parent() {
                                                            fs::create_dir_all(parent).ok();
                                                        }
                                                        if let Ok(mut out_file) =
                                                            fs::File::create(&out_path)
                                                        {
                                                            io::copy(&mut entry, &mut out_file)
                                                                .ok();
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            })
                            .await
                            .ok();
                        }
                    }
                }
            }
        }
    }

    if let Some(fabric) = &fabric_profile {
        if let Some(libs) = fabric["libraries"].as_array() {
            let client = reqwest::Client::new();
            for lib_val in libs {
                if lib_val.get("natives").and_then(|v| v.as_object()).is_some() {
                    continue;
                }
                if let Some(name) = lib_val["name"].as_str() {
                    if let Some(maven_path) = maven_to_path(name) {
                        let lib_path = libraries_dir.join(&maven_path);
                        if !lib_path.exists() || (maven_path.ends_with(".jar") && !jar_is_valid(&lib_path)) {
                            let _ = fs::remove_file(&lib_path);
                            let url = if let Some(url_str) = lib_val["url"].as_str() {
                                format!("{}{}", url_str, maven_path)
                            } else if version_id == "1.8.9" || version_id.starts_with("1.8.") {
                                format!("https://maven.legacyfabric.net/{}", maven_path)
                            } else {
                                format!("https://maven.fabricmc.net/{}", maven_path)
                            };
                            let _ = download_file(&client, &url, &lib_path, None).await;
                        }
                        if lib_path.exists() {
                            let path_str = lib_path.to_string_lossy().to_string();
                            let key = classpath_key(name, &path_str);
                            classpath_map.insert(key, path_str);
                        }
                    }
                }
            }
        }
    }

    let mut classpath_entries: Vec<String> = classpath_map.into_values().collect();

    let client_jar_str = client_jar.to_string_lossy().to_string();
    if !classpath_entries.contains(&client_jar_str) {
        classpath_entries.push(client_jar_str);
    }

    let classpath = classpath_entries.join(classpath_separator());

    let accounts_config = load_accounts(launcher_dir);
    let account = accounts_config
        .accounts
        .into_iter()
        .find(|a| a.id == account_id)
        .ok_or_else(|| "Account not found!".to_string())?;

    let username = account.username.clone();
    let network_account_type = if account.account_type == "offline" {
        "cracked"
    } else {
        "msa"
    }
    .to_string();
    let auth_uuid = account.uuid;

    let mut auth_access_token = "0".to_string();
    if account.account_type == "msa" {
        // MC session tokens die after ~24h, so a stored one is usually stale by the next launch.
        // 60s of slack so it can't expire between here and the game reaching the login screen.
        let fresh = load_tokens(&auth_uuid);
        auth_access_token = match fresh {
            Some(t)
                if !t.access_token.is_empty()
                    && t.expires_at > chrono::Utc::now().timestamp() + 60 =>
            {
                t.access_token
            }
            _ => refresh_session(&auth_uuid).await?,
        };
    }

    let user_type = if account.account_type == "msa" {
        "msa"
    } else {
        "legacy"
    };

    let mut jvm_args: Vec<String> = Vec::new();

    let mut raw_jvm = Vec::new();
    if let Some(ref arguments) = version_info.arguments {
        raw_jvm.extend(extract_string_args(&arguments.jvm));
    } else {
        // Fallback JVM args for versions using the old "minecraftArguments" string (pre-1.13,
        // includes 1.8) - these never had a jvm-args array to begin with, so unlike the modern
        // path above, java.library.path has to be set here explicitly or LWJGL can't find its
        // natives even though they're extracted correctly.
        raw_jvm.push("-Djava.library.path=${natives_directory}".to_string());
        raw_jvm.push("-cp".to_string());
        raw_jvm.push("${classpath}".to_string());
    }

    if let Some(fabric) = &fabric_profile {
        if let Some(args) = fabric["arguments"].get("jvm").and_then(|a| a.as_array()) {
            raw_jvm.extend(extract_string_args(args));
        }
    }

    if !raw_jvm.is_empty() {
        for arg in raw_jvm {
            if arg.contains("sun-misc-unsafe-memory-access=allow") {
                continue;
            }
            let replaced = arg
                .replace(
                    "${natives_directory}",
                    &version_dir.join("natives").to_string_lossy(),
                )
                .replace("${launcher_name}", "LeatherClient")
                .replace("${launcher_version}", "1.0.0")
                .replace("${classpath}", &classpath)
                .replace("${library_directory}", &libraries_dir.to_string_lossy())
                .replace("${version_name}", version_id)
                .replace("${classpath_separator}", classpath_separator());
            jvm_args.push(replaced);
        }
    }

    let settings = load_settings(launcher_dir);
    if cfg!(target_os = "windows") && settings.discord_overlay_enabled {
        set_minecraft_option(&game_dir.join("options.txt"), "fullscreen", "false")?;
        jvm_args.insert(0, "-Dleather.enforceDiscordOverlay=true".to_string());
    }
    for extra in settings.java_args.split_whitespace().rev() {
        jvm_args.insert(0, extra.to_string());
    }
    for extra in load_dev_settings(launcher_dir).extra_jvm_args.split_whitespace().rev() {
        jvm_args.insert(0, extra.to_string());
    }
    if instance_sync_enabled {
        jvm_args.insert(
            0,
            format!("-Dleather.syncConfig={}", sync_json_path.display()),
        );
    }
    // Launcher look for Leather Companion's menus (only Leather instances ship the companion mod).
    if mod_loader == "leather" {
        for arg in settings.appearance.companion_theme().jvm_args().into_iter().rev() {
            jvm_args.insert(0, arg);
        }
    }
    jvm_args.insert(0, format!("-Dleather.api={}", api_base()));
    jvm_args.insert(0, format!("-Dleather.root={}", launcher_dir.display()));
    jvm_args.insert(0, format!("-Xmx{}M", settings.max_memory_mb));
    jvm_args.insert(0, "-Xms512M".to_string());
    if !jvm_args
        .iter()
        .any(|a| a.contains("UseG1GC") || a.contains("UseZGC") || a.contains("UseParallelGC"))
    {
        jvm_args.insert(0, "-XX:+UseG1GC".to_string());
        jvm_args.insert(1, "-XX:+UnlockExperimentalVMOptions".to_string());
        jvm_args.insert(2, "-XX:G1NewSizePercent=20".to_string());
        jvm_args.insert(3, "-XX:G1ReservePercent=20".to_string());
        jvm_args.insert(4, "-XX:MaxGCPauseMillis=50".to_string());
        jvm_args.insert(5, "-XX:+AlwaysPreTouch".to_string());
        jvm_args.insert(6, "-XX:+DisableExplicitGC".to_string());
    }

    // Ensure natives directory exists
    let natives_dir = version_dir.join("natives");
    fs::create_dir_all(&natives_dir).ok();

    let mut game_args: Vec<String> = Vec::new();

    let mut raw_game = Vec::new();
    if let Some(ref arguments) = version_info.arguments {
        raw_game.extend(extract_string_args(&arguments.game));
    } else if let Some(ref mc_args) = version_info.minecraft_arguments {
        raw_game.extend(mc_args.split_whitespace().map(|s| s.to_string()));
    }

    if let Some(fabric) = &fabric_profile {
        if let Some(args) = fabric["arguments"].get("game").and_then(|a| a.as_array()) {
            raw_game.extend(extract_string_args(args));
        }
    }

    // Pre-1.6 versions ("minecraftArguments" string, not the modern "arguments" object) use
    // ${game_assets} pointing directly at a directory of real-named resource files, not the
    // hash-object store + separate index name the modern ${assets_root}/${assets_index_name}
    // pair expects. Falls back to assets_dir if download_game never had to materialize one
    // (current version doesn't use the legacy asset format).
    let virtual_assets_dir = assets_dir.join("virtual").join(&version_info.assets);
    let game_assets_dir = if virtual_assets_dir.exists() {
        &virtual_assets_dir
    } else {
        &assets_dir
    };

    if !raw_game.is_empty() {
        for arg in raw_game {
            let replaced = arg
                .replace("${auth_player_name}", &username)
                .replace("${version_name}", version_id)
                .replace("${game_directory}", &game_dir.to_string_lossy())
                .replace("${assets_root}", &assets_dir.to_string_lossy())
                .replace("${game_assets}", &game_assets_dir.to_string_lossy())
                .replace("${assets_index_name}", &version_info.assets)
                .replace("${auth_uuid}", &auth_uuid)
                .replace("${auth_access_token}", &auth_access_token)
                .replace("${user_type}", user_type)
                .replace("${version_type}", "release")
                .replace("${clientid}", "")
                .replace("${auth_xuid}", "0")
                .replace("${user_properties}", "{}");
            game_args.push(replaced);
        }
    }

    let mut main_class = version_info.main_class.clone();
    if let Some(fabric) = &fabric_profile {
        if let Some(mc) = fabric["mainClass"].as_str() {
            main_class = mc.to_string();
        }
    }

    let mut cmd_args = Vec::new();
    cmd_args.extend(jvm_args);
    cmd_args.push(main_class);
    cmd_args.extend(game_args);
    // 26.3's RenderPearl GL backend passes LWJGL's GL provider path to SDL. On a Wayland
    // session that is libEGL.so.1, which SDL rejects ("Could not retrieve OpenGL functions")
    // and 26.3 falls back to Vulkan; force OpenGL so it never silently swaps backends.
    if cfg!(target_os = "linux") && version_id == "26.3" {
        cmd_args.push("--graphicsBackend".to_string());
        cmd_args.push("opengl".to_string());
    }

    // --accessToken is a live session token; anyone reading the log could play as this account.
    let mut printable = cmd_args.join(" ");
    if account.account_type == "msa" {
        printable = printable.replace(&auth_access_token, "<redacted>");
    }
    println!("Launching: {} {}", java_exe.display(), printable);

    let mut cmd = game_command(&java_exe);
    cmd.args(&cmd_args)
        .current_dir(&game_dir)
        .stdout(Stdio::piped())
        .stderr(Stdio::piped());

    #[cfg(target_os = "linux")]
    {
        // The launcher may use software rendering to work around WebKit/NVIDIA
        // issues. Minecraft must use its own graphics driver selection.
        cmd.env_remove("LIBGL_ALWAYS_SOFTWARE");
        cmd.env_remove("WEBKIT_DISABLE_COMPOSITING_MODE");
        cmd.env_remove("WEBKIT_DISABLE_DMABUF_RENDERER");
        cmd.env_remove("GDK_BACKEND");
        if version_id == "26.3" {
            // LWJGL 3.4.3 picks EGL for GL on Wayland sessions, but 26.3 hands that path
            // to SDL_GL_LoadLibrary, which only works with GLX/GL on X11. Present an X11
            // session so LWJGL picks libGLX.so.0 and SDL uses x11 + OpenGL.
            cmd.env("XDG_SESSION_TYPE", "x11");
            cmd.env("SDL_VIDEO_DRIVER", "x11");
            cmd.env_remove("WAYLAND_DISPLAY");
            cmd.env_remove("EGL_PLATFORM");
        }
        strip_appimage_env(&mut cmd);
        // Own process group, so signals aimed at the launcher don't reach the game.
        use std::os::unix::process::CommandExt;
        cmd.process_group(0);
    }

    #[cfg(target_os = "windows")]
    {
        use std::os::windows::process::CommandExt;
        const CREATE_NO_WINDOW: u32 = 0x08000000;
        cmd.creation_flags(CREATE_NO_WINDOW);
    }

    let mut child = cmd
        .spawn()
        .map_err(|e| format!("Failed to launch game: {}", e))?;

    #[cfg(target_os = "windows")]
    let game_pid = child.id();

    #[cfg(target_os = "windows")]
    if let Err(error) = state.game_job.assign(&child) {
        child.kill().ok();
        return Err(error);
    }

    let stdout = child.stdout.take();
    let stderr = child.stderr.take();

    emit_instance_status(&app, &instance_id, true);

    {
        let mut cfg = load_instances(launcher_dir);
        if let Some(inst) = cfg.instances.iter_mut().find(|i| i.id == instance_id) {
            inst.last_played = Some(chrono::Local::now().to_rfc3339());
            save_instances(launcher_dir, &cfg).ok();
        }
    }

    if let Some(token) = discord_token {
        let app_clone = app.clone();
        let username_clone = username.clone();
        let account_type_clone = network_account_type.clone();
        let game_dir_clone = game_dir.clone();
        let instance_id_clone = instance_id.clone();
        let log_buffer = state.console_log_buffer.clone();

        tokio::spawn(async move {
            let client = reqwest::Client::new();
            let mut map = std::collections::HashMap::new();
            map.insert("mcName", username_clone.clone());
            map.insert("discordToken", token);
            map.insert("accountType", account_type_clone);

            if let Ok(res) = client
                .post(format!("{}/api/auth/generate_token", api_base()))
                .json(&map)
                .send()
                .await
            {
                if res.status().is_success() {
                    if let Ok(json) = res.json::<serde_json::Value>().await {
                        if let Some(t) = json.get("token").and_then(|v| v.as_str()) {
                            let token_path = game_dir_clone.join(".leather_token");
                            std::fs::write(&token_path, t).ok();
                            emit_instance_log(
                                &app_clone,
                                &log_buffer,
                                &instance_id_clone,
                                format!(
                                    "Successfully fetched and wrote Game Token for {}",
                                    username_clone
                                ),
                            );
                        }
                    }
                } else {
                    emit_instance_log(
                        &app_clone,
                        &log_buffer,
                        &instance_id_clone,
                        format!("[WARNING] Server rejected Discord Token: {}", res.status()),
                    );
                }
            } else {
                emit_instance_log(
                    &app_clone,
                    &log_buffer,
                    &instance_id_clone,
                    "[WARNING] Could not connect to Node server to fetch Game Token.".to_string(),
                );
            }
        });
    } else {
        emit_instance_log(
            &app,
            &state.console_log_buffer,
            &instance_id,
            "[WARNING] No Discord Token available. Game will launch without network auth."
                .to_string(),
        );
    }

    if let Some(out) = stdout {
        spawn_log_reader(
            out,
            app.clone(),
            state.console_log_buffer.clone(),
            instance_id.clone(),
            "",
        );
    }

    if let Some(err) = stderr {
        spawn_log_reader(
            err,
            app.clone(),
            state.console_log_buffer.clone(),
            instance_id.clone(),
            "[ERROR] ",
        );
    }

    if let Ok(mut proc) = state.game_process.lock() {
        *proc = Some(child);
    }

    #[cfg(target_os = "windows")]
    if settings.discord_overlay_enabled {
        make_game_borderless(game_pid);
    }

    let process_arc = state.game_process.clone();
    let app_clone = app.clone();
    let game_dir_crash = game_dir.clone();
    let instance_id_monitor = instance_id.clone();
    let log_buffer = state.console_log_buffer.clone();
    let launcher_dir_monitor = state.launcher_dir.clone();
    let session_started = std::time::Instant::now();
    std::thread::spawn(move || {
        loop {
            std::thread::sleep(std::time::Duration::from_secs(2));
            let mut proc = match process_arc.lock() {
                Ok(p) => p,
                Err(_) => break,
            };
            if let Some(ref mut child) = *proc {
                match child.try_wait() {
                    Ok(Some(status)) => {
                        *proc = None;
                        emit_instance_status(&app_clone, &instance_id_monitor, false);
                        emit_instance_log(
                            &app_clone,
                            &log_buffer,
                            &instance_id_monitor,
                            format!("[System] Game exited with status: {}", status),
                        );
                        if !status.success() {
                            analyze_game_crash(
                                &game_dir_crash,
                                launched_at,
                                &app_clone,
                                &log_buffer,
                                &instance_id_monitor,
                            );
                        }
                        break;
                    }
                    Ok(None) => {
                        // Still running
                    }
                    Err(_) => {
                        *proc = None;
                        emit_instance_status(&app_clone, &instance_id_monitor, false);
                        break;
                    }
                }
            } else {
                // Process was cleared (e.g. by kill_game)
                emit_instance_status(&app_clone, &instance_id_monitor, false);
                break;
            }
        }
        let secs = session_started.elapsed().as_secs();
        if secs > 0 {
            let mut cfg = load_instances(&launcher_dir_monitor);
            if let Some(inst) = cfg.instances.iter_mut().find(|i| i.id == instance_id_monitor) {
                inst.playtime_secs = inst.playtime_secs.saturating_add(secs);
                save_instances(&launcher_dir_monitor, &cfg).ok();
            }
        }
    });

    Ok("Game launched!".to_string())
}


pub fn get_console_logs(state: State<'_, AppState>, instance_id: String) -> Vec<String> {
    state
        .console_log_buffer
        .lock()
        .ok()
        .and_then(|buffers| buffers.get(&instance_id).cloned())
        .unwrap_or_default()
}


pub fn get_game_status(state: State<'_, AppState>) -> Result<bool, String> {
    let mut proc = state.game_process.lock().map_err(|e| e.to_string())?;
    if let Some(ref mut child) = *proc {
        match child.try_wait() {
            Ok(Some(_exit_status)) => {
                *proc = None;
                Ok(false)
            }
            Ok(None) => Ok(true),
            Err(_) => {
                *proc = None;
                Ok(false)
            }
        }
    } else {
        Ok(false)
    }
}


// On Linux (outside Flatpak, which already sandboxes it separately) the game runs in its own
// systemd scope. Desktops group windows by scope, so without this Minecraft shows up as part of
// the launcher with the launcher's icon. `--scope` execs in place: the child is still Java itself.
pub fn game_command(java_exe: &Path) -> Command {
    #[cfg(target_os = "linux")]
    if !is_flatpak() && systemd_scope_available() {
        let mut cmd = Command::new("systemd-run");
        cmd.args(["--user", "--scope", "--quiet", "--collect", "--description=Minecraft (Leather Client)", "--"])
            .arg(java_exe);
        return cmd;
    }
    Command::new(java_exe)
}

#[cfg(target_os = "linux")]
pub fn systemd_scope_available() -> bool {
    static AVAILABLE: std::sync::OnceLock<bool> = std::sync::OnceLock::new();
    *AVAILABLE.get_or_init(|| {
        let mut probe = Command::new("systemd-run");
        probe
            .args(["--user", "--scope", "--quiet", "--collect", "--", "true"])
            .stdout(Stdio::null())
            .stderr(Stdio::null());
        strip_appimage_env(&mut probe);
        probe.status().map(|s| s.success()).unwrap_or(false)
    })
}

// The AppImage runtime points LD_LIBRARY_PATH, PATH, XDG_DATA_DIRS, GTK/GIO module paths etc.
// into its own mount. Minecraft should see the user's normal environment, not the launcher's.
#[cfg(target_os = "linux")]
pub fn strip_appimage_env(cmd: &mut Command) {
    let Some(appdir) = std::env::var_os("APPDIR").map(|d| d.to_string_lossy().into_owned()) else {
        return;
    };
    if appdir.is_empty() {
        return;
    }
    for key in ["APPDIR", "APPIMAGE", "ARGV0", "OWD"] {
        cmd.env_remove(key);
    }
    for (key, value) in std::env::vars_os() {
        let value = value.to_string_lossy();
        if !value.contains(&appdir) {
            continue;
        }
        let kept: Vec<&str> = value.split(':').filter(|part| !part.is_empty() && !part.starts_with(&appdir)).collect();
        if kept.is_empty() {
            cmd.env_remove(&key);
        } else {
            cmd.env(&key, kept.join(":"));
        }
    }
}

pub fn kill_game(state: State<'_, AppState>) -> Result<String, String> {
    let mut proc = state.game_process.lock().map_err(|e| e.to_string())?;
    if let Some(ref mut child) = *proc {
        child
            .kill()
            .map_err(|e| format!("Failed to kill game: {}", e))?;
        *proc = None;
        Ok("Game killed".to_string())
    } else {
        Ok("No game running".to_string())
    }
}


pub fn set_minecraft_option(options_path: &Path, key: &str, value: &str) -> Result<(), String> {
    let mut lines: Vec<String> = if options_path.exists() {
        fs::read_to_string(options_path)
            .map_err(|e| format!("Failed to read {}: {}", options_path.display(), e))?
            .lines()
            .map(str::to_owned)
            .collect()
    } else {
        Vec::new()
    };
    let prefix = format!("{}:", key);
    let replacement = format!("{}:{}", key, value);
    if let Some(line) = lines.iter_mut().find(|line| line.starts_with(&prefix)) {
        *line = replacement;
    } else {
        lines.push(replacement);
    }
    fs::write(options_path, lines.join("\n") + "\n")
        .map_err(|e| format!("Failed to write {}: {}", options_path.display(), e))
}

// options.txt is plain `key:value` lines, one per setting - unlike everything in the mod
// bridge, this format hasn't changed across MC versions in years, so writing it directly (no
// version-specific Java API involved) carries none of the mapping-break risk the rest of this
// session has been fighting. Replaces each keybind's existing line in place if present, appends
// it otherwise, and leaves every other line (render distance, sound, whatever) untouched.
pub fn sync_controls(
    state: State<'_, AppState>,
    instance_ids: Vec<String>,
    keybinds: HashMap<String, String>,
) -> Result<(), String> {
    for instance_id in instance_ids {
        let instance_dir = instance_dir(&state, &instance_id)?;
        fs::create_dir_all(&instance_dir)
            .map_err(|e| format!("Failed to create instance dir for {}: {}", instance_id, e))?;
        let options_path = instance_dir.join("options.txt");

        for (key, value) in &keybinds {
            set_minecraft_option(&options_path, key, value)
                .map_err(|e| format!("Failed to sync controls for {}: {}", instance_id, e))?;
        }
    }
    Ok(())
}


// Any instance with sync_enabled=true gets launched with -Dleather.syncConfig=<sync.json path>
// instead of writing to its own per-instance config/leathercompanion_hud.json. LeatherConfig.java
// checks that system property first (see the mod source) - so every synced instance reads and
// writes the SAME file, live, no manual re-sync needed. No lock against running two synced
// instances at once (removed on purpose) - concurrent writers to sync.json is a known, accepted
// risk, not enforced against.

// Seeds sync.json from one instance's current config, so turning sync on elsewhere starts from
// a real baseline instead of an empty file.
pub fn import_sync_config(
    state: State<'_, AppState>,
    source_instance_id: String,
) -> Result<(), String> {
    let source_path = instance_dir(&state, &source_instance_id)?
        .join("config")
        .join("leathercompanion_hud.json");

    if !source_path.exists() {
        return Err(format!(
            "{} has no leathercompanion_hud.json yet - launch it and open the HUD settings at least once first.",
            source_instance_id
        ));
    }

    fs::copy(&source_path, state.launcher_dir.join("sync.json")).map_err(|e| {
        format!(
            "Failed to import sync config from {}: {}",
            source_instance_id, e
        )
    })?;
    Ok(())
}

pub fn set_instance_sync(
    state: State<'_, AppState>,
    instance_id: String,
    enabled: bool,
) -> Result<(), String> {
    let mut config = load_instances(&state.launcher_dir);
    let inst = config
        .instances
        .iter_mut()
        .find(|i| i.id == instance_id)
        .ok_or_else(|| format!("Instance {} not found", instance_id))?;
    if enabled && inst.mod_loader != "leather" {
        return Err("Only Leather Client instances can be sync-enabled.".to_string());
    }
    inst.sync_enabled = enabled;
    save_instances(&state.launcher_dir, &config)
}


pub fn open_instance_folder(
    state: State<'_, AppState>,
    instance_id: String,
    folder: Option<String>,
) -> Result<(), String> {
    let mut target_dir = instance_dir(&state, &instance_id)?;
    if let Some(folder) = folder {
        if !matches!(folder.as_str(), "mods" | "resourcepacks" | "shaderpacks") {
            return Err("Unsupported instance folder".to_string());
        }
        target_dir = target_dir.join(folder);
    }
    std::fs::create_dir_all(&target_dir).map_err(|e| format!("Failed to create folder: {}", e))?;

    #[cfg(target_os = "windows")]
    let opener = "explorer";
    #[cfg(target_os = "macos")]
    let opener = "open";
    #[cfg(not(any(target_os = "windows", target_os = "macos")))]
    let opener = "xdg-open";

    std::process::Command::new(opener)
        .arg(target_dir)
        .spawn()
        .map_err(|e| format!("Failed to open folder: {}", e))?;

    Ok(())
}

#[derive(serde::Serialize, Clone, Debug)]
pub struct ModInfo {
    pub name: String,
    pub filename: String,
    pub size: u64,
    pub enabled: bool,
}

pub async fn download_mod(
    state: State<'_, AppState>,
    instance_id: String,
    url: String,
    filename: String,
) -> Result<(), String> {
    validate_https_url(&url)?;
    validate_mod_host(&url)?;
    safe_component(&filename, "filename")?;
    let mods_dir = instance_dir(&state, &instance_id)?.join("mods");
    fs::create_dir_all(&mods_dir).ok();

    let dest_path = mods_dir.join(&filename);
    let client = reqwest::Client::new();

    // Retry, and only keep the file once it opens as a real jar: a truncated download used to be
    // saved as-is and then crash the game at startup.
    let mut last_err = String::new();
    for attempt in 0..3u64 {
        if attempt > 0 {
            tokio::time::sleep(std::time::Duration::from_millis(800 * attempt)).await;
        }
        let res = match client.get(&url).send().await {
            Ok(r) => r,
            Err(e) => {
                last_err = e.to_string();
                continue;
            }
        };
        let bytes = match response_bytes_limited(res, 100 * 1024 * 1024).await {
            Ok(b) => b,
            Err(e) => {
                last_err = e;
                continue;
            }
        };
        let tmp = dest_path.with_extension("part");
        if let Err(e) = fs::write(&tmp, &bytes) {
            last_err = format!("Failed to write mod: {}", e);
            continue;
        }
        if filename.ends_with(".jar") && !jar_is_valid(&tmp) {
            let _ = fs::remove_file(&tmp);
            last_err = format!("{} downloaded corrupt", filename);
            continue;
        }
        return fs::rename(&tmp, &dest_path).map_err(|e| {
            let _ = fs::remove_file(&tmp);
            format!("Failed to write mod: {}", e)
        });
    }
    Err(last_err)
}

/// True if `path` opens as a zip/jar with at least one entry.
pub fn jar_is_valid(path: &Path) -> bool {
    fs::File::open(path)
        .ok()
        .and_then(|f| zip::ZipArchive::new(f).ok())
        .map(|a| a.len() > 0)
        .unwrap_or(false)
}

/// Moves mod jars that are not valid zip files (interrupted or corrupt downloads) aside as
/// `<name>.corrupt`, so Fabric stops crashing on them and the caller can reinstall what is
/// missing. Returns the file names that were set aside.
pub fn quarantine_corrupt_mods(
    state: State<'_, AppState>,
    instance_id: String,
) -> Result<Vec<String>, String> {
    let mods_dir = instance_dir(&state, &instance_id)?.join("mods");
    let mut moved = Vec::new();
    let Ok(entries) = fs::read_dir(&mods_dir) else {
        return Ok(moved);
    };
    for entry in entries.flatten() {
        let name = entry.file_name().to_string_lossy().to_string();
        if !(name.ends_with(".jar") || name.ends_with(".jar.disabled")) {
            continue;
        }
        let path = entry.path();
        if !path.is_file() || jar_is_valid(&path) {
            continue;
        }
        let aside = mods_dir.join(format!("{}.corrupt", name));
        if fs::rename(&path, &aside).is_ok() {
            moved.push(name);
        }
    }
    Ok(moved)
}

pub fn get_instance_mods(
    state: State<'_, AppState>,
    instance_id: String,
) -> Result<Vec<ModInfo>, String> {
    let mods_dir = instance_dir(&state, &instance_id)?.join("mods");
    let mut mods = Vec::new();

    if mods_dir.exists() {
        if let Ok(entries) = fs::read_dir(mods_dir) {
            for entry in entries.flatten() {
                if let Ok(metadata) = entry.metadata() {
                    if metadata.is_file() {
                        let filename = entry.file_name().to_string_lossy().to_string();
                        if filename.ends_with(".jar") || filename.ends_with(".jar.disabled") {
                            let enabled = !filename.ends_with(".disabled");
                            mods.push(ModInfo {
                                name: if enabled {
                                    filename.clone()
                                } else {
                                    filename
                                        .strip_suffix(".disabled")
                                        .unwrap_or(&filename)
                                        .to_string()
                                },
                                filename,
                                size: metadata.len(),
                                enabled,
                            });
                        }
                    }
                }
            }
        }
    }

    Ok(mods)
}

pub fn delete_mod(
    state: State<'_, AppState>,
    instance_id: String,
    filename: String,
) -> Result<(), String> {
    let mod_path = safe_instance_file(&state, &instance_id, "mods", &filename)?;
    if mod_path.exists() {
        fs::remove_file(mod_path).map_err(|e| e.to_string())?;
    }
    Ok(())
}

pub fn enable_mod(
    state: State<'_, AppState>,
    instance_id: String,
    filename: String,
) -> Result<(), String> {
    if !filename.ends_with(".disabled") {
        return Ok(());
    }
    safe_component(&filename, "filename")?;
    let mods_dir = instance_dir(&state, &instance_id)?.join("mods");
    let disabled_path = mods_dir.join(&filename);
    let enabled_path = mods_dir.join(filename.strip_suffix(".disabled").unwrap());

    if disabled_path.exists() {
        fs::rename(disabled_path, enabled_path)
            .map_err(|e| format!("Failed to enable mod: {}", e))?;
    }
    Ok(())
}

pub fn disable_mod(
    state: State<'_, AppState>,
    instance_id: String,
    filename: String,
) -> Result<(), String> {
    if filename.ends_with(".disabled") {
        return Ok(());
    }
    safe_component(&filename, "filename")?;
    let mods_dir = instance_dir(&state, &instance_id)?.join("mods");
    let enabled_path = mods_dir.join(&filename);
    let disabled_path = mods_dir.join(format!("{}.disabled", filename));

    if enabled_path.exists() {
        fs::rename(enabled_path, disabled_path)
            .map_err(|e| format!("Failed to disable mod: {}", e))?;
    }
    Ok(())
}

pub fn add_mod_file(
    state: State<'_, AppState>,
    instance_id: String,
    source_path: String,
    folder: Option<String>,
) -> Result<String, String> {
    let instance_dir = instance_dir(&state, &instance_id)?;
    let folder = folder.unwrap_or_else(|| "mods".to_string());
    if !matches!(folder.as_str(), "mods" | "resourcepacks" | "shaderpacks") {
        return Err("Unsupported instance folder".to_string());
    }
    let mods_dir = instance_dir.join(folder);

    fs::create_dir_all(&mods_dir).map_err(|e| format!("Failed to create mods directory: {}", e))?;

    let source_path = std::path::Path::new(&source_path);
    if !source_path.exists() {
        return Err("Source file does not exist".to_string());
    }

    let file_name = source_path.file_name().ok_or("Invalid file name")?;
    safe_component(&file_name.to_string_lossy(), "filename")?;
    let dest_path = mods_dir.join(file_name);

    fs::copy(source_path, &dest_path).map_err(|e| format!("Failed to copy mod file: {}", e))?;
    Ok("Mod added successfully".to_string())
}
pub async fn add_mod_bytes(
    state: State<'_, AppState>,
    instance_id: String,
    filename: String,
    bytes: Vec<u8>,
    folder: Option<String>,
) -> Result<(), String> {
    safe_component(&filename, "filename")?;
    if bytes.len() > 100 * 1024 * 1024 {
        return Err("Mod file is too large".to_string());
    }
    let folder = folder.unwrap_or_else(|| "mods".to_string());
    if !matches!(folder.as_str(), "mods" | "resourcepacks" | "shaderpacks") {
        return Err("Unsupported instance folder".to_string());
    }
    let mods_dir = instance_dir(&state, &instance_id)?.join(folder);
    fs::create_dir_all(&mods_dir).map_err(|e| format!("Failed to create mods directory: {}", e))?;
    let dest_path = mods_dir.join(&filename);
    fs::write(&dest_path, bytes).map_err(|e| format!("Failed to write mod file: {}", e))?;
    Ok(())
}

pub async fn download_instance_file(
    state: State<'_, AppState>,
    instance_id: String,
    folder: String,
    url: String,
    filename: String,
) -> Result<(), String> {
    validate_https_url(&url)?;
    validate_mod_host(&url)?;
    let dest_path = safe_instance_file(&state, &instance_id, &folder, &filename)?;
    let target_dir = dest_path.parent().ok_or("Invalid destination")?;
    fs::create_dir_all(&target_dir).map_err(|e| format!("Failed to create directory: {}", e))?;
    let client = reqwest::Client::new();
    let res = client.get(&url).send().await.map_err(|e| e.to_string())?;
    let bytes = response_bytes_limited(res, 500 * 1024 * 1024).await?;
    fs::write(&dest_path, bytes).map_err(|e| format!("Failed to write file: {}", e))?;
    Ok(())
}

pub fn get_instance_files(
    state: State<'_, AppState>,
    instance_id: String,
    folder: String,
) -> Result<Vec<ModInfo>, String> {
    safe_component(&folder, "folder")?;
    let target_dir = instance_dir(&state, &instance_id)?.join(&folder);
    let mut files = Vec::new();
    if !target_dir.exists() {
        return Ok(files);
    }
    let entries = fs::read_dir(&target_dir).map_err(|e| e.to_string())?;
    for entry in entries.flatten() {
        let path = entry.path();
        let filename = entry.file_name().to_string_lossy().to_string();
        if filename.starts_with('.') || filename.eq_ignore_ascii_case("desktop.ini") {
            continue;
        }
        let size = if path.is_file() {
            fs::metadata(&path).map(|m| m.len()).unwrap_or(0)
        } else {
            0
        };
        files.push(ModInfo {
            name: filename.clone(),
            filename,
            size,
            enabled: true,
        });
    }
    Ok(files)
}

pub fn delete_instance_file(
    state: State<'_, AppState>,
    instance_id: String,
    folder: String,
    filename: String,
) -> Result<(), String> {
    let file_path = safe_instance_file(&state, &instance_id, &folder, &filename)?;
    if file_path.exists() {
        fs::remove_file(file_path).map_err(|e| format!("Failed to delete file: {}", e))?;
    }
    Ok(())
}

pub async fn get_resource_pack_icon(
    state: State<'_, AppState>,
    instance_id: String,
    filename: String,
) -> Result<String, String> {
    let cache_dir = state.launcher_dir.join("cache").join("pack_icons");
    fs::create_dir_all(&cache_dir).ok();

    let safe_name = filename.replace(|c: char| !c.is_alphanumeric() && c != '.', "_");
    let cache_file = cache_dir.join(format!("{}.png", safe_name));

    if cache_file.exists() {
        if let Ok(bytes) = fs::read(&cache_file) {
            use base64::Engine;
            let b64 = base64::engine::general_purpose::STANDARD.encode(&bytes);
            return Ok(format!("data:image/png;base64,{}", b64));
        }
    }

    let pack_path = safe_instance_file(&state, &instance_id, "resourcepacks", &filename)?;
    if !pack_path.exists() {
        return Err("Pack file not found".to_string());
    }

    if pack_path.is_file() && filename.ends_with(".zip") {
        if let Ok(file) = fs::File::open(&pack_path) {
            if let Ok(mut archive) = zip::ZipArchive::new(file) {
                if let Ok(mut pack_icon_file) = archive.by_name("pack.png") {
                    let mut buffer = Vec::new();
                    if std::io::Read::read_to_end(&mut pack_icon_file, &mut buffer).is_ok() {
                        fs::write(&cache_file, &buffer).ok();
                        use base64::Engine;
                        let b64 = base64::engine::general_purpose::STANDARD.encode(&buffer);
                        return Ok(format!("data:image/png;base64,{}", b64));
                    }
                }
            }
        }
    } else if pack_path.is_dir() {
        let pack_png = pack_path.join("pack.png");
        if pack_png.exists() {
            if let Ok(bytes) = fs::read(&pack_png) {
                fs::write(&cache_file, &bytes).ok();
                use base64::Engine;
                let b64 = base64::engine::general_purpose::STANDARD.encode(&bytes);
                return Ok(format!("data:image/png;base64,{}", b64));
            }
        }
    }

    // 3. Fallback: Search Modrinth ONCE by filename
    let clean_name = filename.trim_end_matches(".zip").trim_end_matches(".rar");
    let search_url = format!(
        "https://api.modrinth.com/v2/search?query={}&facets=[[\"project_type:resourcepack\"]]",
        clean_name
    );
    let client = reqwest::Client::new();
    if let Ok(res) = client.get(&search_url).send().await {
        if let Ok(json) = res.json::<serde_json::Value>().await {
            if let Some(hits) = json["hits"].as_array() {
                if let Some(first) = hits.first() {
                    if let Some(icon_url) = first["icon_url"].as_str() {
                        if let Ok(img_res) = client.get(icon_url).send().await {
                            if let Ok(bytes) = img_res.bytes().await {
                                fs::write(&cache_file, &bytes).ok();
                                use base64::Engine;
                                let b64 = base64::engine::general_purpose::STANDARD.encode(&bytes);
                                return Ok(format!("data:image/png;base64,{}", b64));
                            }
                        }
                    }
                }
            }
        }
    }

    Err("No pack icon found".to_string())
}

pub async fn get_shader_pack_icon(
    state: State<'_, AppState>,
    instance_id: String,
    filename: String,
) -> Result<String, String> {
    let cache_dir = state.launcher_dir.join("cache").join("shader_icons");
    fs::create_dir_all(&cache_dir).ok();

    let safe_name = filename.replace(|c: char| !c.is_alphanumeric() && c != '.', "_");
    let cache_file = cache_dir.join(format!("{}.png", safe_name));

    if cache_file.exists() {
        if let Ok(bytes) = fs::read(&cache_file) {
            use base64::Engine;
            let b64 = base64::engine::general_purpose::STANDARD.encode(&bytes);
            return Ok(format!("data:image/png;base64,{}", b64));
        }
    }

    let pack_path = safe_instance_file(&state, &instance_id, "shaderpacks", &filename)?;
    if !pack_path.exists() {
        return Err("Shaderpack file not found".to_string());
    }

    // 2. Extract icon.png, pack.png, or thumbnail.png directly from ZIP or Folder metadata
    if pack_path.is_file() && filename.ends_with(".zip") {
        if let Ok(file) = fs::File::open(&pack_path) {
            if let Ok(mut archive) = zip::ZipArchive::new(file) {
                for icon_name in &["icon.png", "pack.png", "thumbnail.png"] {
                    if let Ok(mut icon_file) = archive.by_name(icon_name) {
                        let mut buffer = Vec::new();
                        if std::io::Read::read_to_end(&mut icon_file, &mut buffer).is_ok() {
                            fs::write(&cache_file, &buffer).ok();
                            use base64::Engine;
                            let b64 = base64::engine::general_purpose::STANDARD.encode(&buffer);
                            return Ok(format!("data:image/png;base64,{}", b64));
                        }
                    }
                }
            }
        }
    } else if pack_path.is_dir() {
        for icon_name in &["icon.png", "pack.png", "thumbnail.png"] {
            let icon_file = pack_path.join(icon_name);
            if icon_file.exists() {
                if let Ok(bytes) = fs::read(&icon_file) {
                    fs::write(&cache_file, &bytes).ok();
                    use base64::Engine;
                    let b64 = base64::engine::general_purpose::STANDARD.encode(&bytes);
                    return Ok(format!("data:image/png;base64,{}", b64));
                }
            }
        }
    }

    // 3. Fallback: Search Modrinth ONCE by filename
    let clean_name = filename.trim_end_matches(".zip").trim_end_matches(".rar");
    let search_url = format!(
        "https://api.modrinth.com/v2/search?query={}&facets=[[\"project_type:shader\"]]",
        clean_name
    );
    let client = reqwest::Client::new();
    if let Ok(res) = client.get(&search_url).send().await {
        if let Ok(json) = res.json::<serde_json::Value>().await {
            if let Some(hits) = json["hits"].as_array() {
                if let Some(first) = hits.first() {
                    if let Some(icon_url) = first["icon_url"].as_str() {
                        if let Ok(img_res) = client.get(icon_url).send().await {
                            if let Ok(bytes) = img_res.bytes().await {
                                fs::write(&cache_file, &bytes).ok();
                                use base64::Engine;
                                let b64 = base64::engine::general_purpose::STANDARD.encode(&bytes);
                                return Ok(format!("data:image/png;base64,{}", b64));
                            }
                        }
                    }
                }
            }
        }
    }

    Err("No shader icon found".to_string())
}

pub fn update_instance(
    state: State<'_, AppState>,
    instance_id: String,
    new_version: Option<String>,
    new_mod_loader: Option<String>,
) -> Result<(), String> {
    let mut config = load_instances(&state.launcher_dir);
    let inst = config
        .instances
        .iter_mut()
        .find(|i| i.id == instance_id)
        .ok_or_else(|| "Instance not found".to_string())?;

    if let Some(v) = new_version {
        inst.version = v;
    }
    if let Some(ml) = new_mod_loader {
        // Sync only ever makes sense for Leather (the only loader that gets the companion mod) -
        // dropping out of it must drop sync_enabled too, or the instance keeps grabbing sync.lock
        // while writing nothing to sync.json.
        if ml != "leather" {
            inst.sync_enabled = false;
        }
        inst.mod_loader = ml;
    }

    save_instances(&state.launcher_dir, &config)
}

#[derive(Serialize, Clone, Debug)]
pub struct ScreenshotInfo {
    pub name: String,
    pub path: String,
    pub created: u64,
    pub thumbnail: String,
}

// Downscaled JPEG previews for the gallery grid. The full-resolution PNGs can be
// tens of megabytes each; decoding hundreds of them in a <img> is what made the
// tab guzzle RAM. A ~480px JPEG keeps the grid smooth and the memory flat.
pub const THUMBNAIL_WIDTH: u32 = 480;

pub fn thumbnail_cache_dir(root: &Path) -> Result<PathBuf, String> {
    let dir = root.join("thumbnails");
    fs::create_dir_all(&dir).map_err(|e| e.to_string())?;
    Ok(dir)
}

pub fn thumbnail_for(image: &Path, cache: &Path) -> Result<String, String> {
    let name = image.file_name().and_then(|n| n.to_str()).unwrap_or("shot");
    let modified = fs::metadata(image)
        .and_then(|m| m.modified())
        .ok()
        .and_then(|t| t.duration_since(std::time::SystemTime::UNIX_EPOCH).ok())
        .map(|d| d.as_secs())
        .unwrap_or(0);
    let key = format!("{}-{}-{}.jpg", modified, THUMBNAIL_WIDTH, name);
    let out = cache.join(&key);
    if out.is_file() {
        return Ok(out.to_string_lossy().to_string());
    }

    let img = image::open(image).map_err(|e| e.to_string())?;
    let thumb = img.thumbnail(THUMBNAIL_WIDTH, THUMBNAIL_WIDTH);
    thumb
        .to_rgb8()
        .save_with_format(&out, image::ImageFormat::Jpeg)
        .map_err(|e| e.to_string())?;
    Ok(out.to_string_lossy().to_string())
}

pub fn screenshot_directories(root: &Path) -> Result<Vec<PathBuf>, String> {
    let global = root.join("screenshots");
    fs::create_dir_all(&global).map_err(|e| e.to_string())?;
    let canonical_root = root.canonicalize().map_err(|e| e.to_string())?;
    let mut directories = vec![global];
    if let Ok(instances) = fs::read_dir(root.join("instances")) {
        for instance in instances.flatten() {
            let directory = instance.path().join("screenshots");
            if directory.is_dir() {
                directories.push(directory);
            }
        }
    }
    Ok(directories
        .into_iter()
        .filter_map(|directory| directory.canonicalize().ok())
        .filter(|directory| directory.starts_with(&canonical_root))
        .collect())
}

pub fn is_screenshot(path: &Path) -> bool {
    matches!(
        path.extension()
            .map(|e| e.to_string_lossy().to_ascii_lowercase())
            .as_deref(),
        Some("png" | "jpg" | "jpeg")
    )
}

#[cfg(test)]
mod screenshot_tests {
    use super::*;
    #[test]
    fn finds_global_and_instance_folders_and_rejects_non_images() {
        let root =
            std::env::temp_dir().join(format!("leather-gallery-test-{}", uuid::Uuid::new_v4()));
        let instance = root.join("instances/test/screenshots");
        fs::create_dir_all(&instance).unwrap();
        let directories = screenshot_directories(&root).unwrap();
        assert_eq!(directories.len(), 2);
        assert!(directories.contains(&instance.canonicalize().unwrap()));
        assert!(is_screenshot(Path::new("capture.PNG")));
        assert!(is_screenshot(Path::new("capture.jpeg")));
        assert!(!is_screenshot(Path::new("capture.exe")));
        fs::remove_dir_all(root).unwrap();
    }
}

pub fn open_screenshot(state: State<'_, AppState>, path: String) -> Result<(), String> {
    let image = PathBuf::from(path)
        .canonicalize()
        .map_err(|e| e.to_string())?;
    let directories = screenshot_directories(&state.launcher_dir)?;
    if !image.is_file()
        || !is_screenshot(&image)
        || !directories
            .iter()
            .any(|directory| image.parent() == Some(directory.as_path()))
    {
        return Err("Only gallery screenshots can be opened".to_string());
    }
    // `explorer` needs the /select flag or it silently does nothing on Windows.
    #[cfg(target_os = "windows")]
    {
        std::process::Command::new("explorer")
            .arg(format!("/select,{}", image.display()))
            .spawn()
            .map_err(|e| format!("Failed to open photo viewer: {}", e))?;
    }
    #[cfg(not(target_os = "windows"))]
    {
        open_path_shim(
            image.to_string_lossy().to_string(),
            None::<&str>,
        )
        .map_err(|e| format!("Failed to open photo viewer: {}", e))?;
    }
    Ok(())
}

pub fn get_screenshots(
    _app: AppHandle,
    state: State<'_, AppState>,
) -> Result<Vec<ScreenshotInfo>, String> {
    let mut screenshots = Vec::new();
    let cache = thumbnail_cache_dir(&state.launcher_dir)?;
    for screenshots_dir in screenshot_directories(&state.launcher_dir)? {
        if let Ok(entries) = fs::read_dir(&screenshots_dir) {
            for entry in entries.flatten() {
                if let Ok(metadata) = entry.metadata() {
                    if metadata.is_file() {
                        let filename = entry.file_name().to_string_lossy().to_string();
                        let image = entry.path().canonicalize().map_err(|e| e.to_string())?;
                        if is_screenshot(&image)
                            && image.parent() == Some(screenshots_dir.as_path())
                        {
                            let thumbnail = thumbnail_for(&image, &cache).unwrap_or_default();
                            screenshots.push(ScreenshotInfo {
                                name: filename,
                                path: image.to_string_lossy().to_string(),
                                created: metadata
                                    .created()
                                    .or_else(|_| metadata.modified())
                                    .unwrap_or(std::time::SystemTime::UNIX_EPOCH)
                                    .duration_since(std::time::SystemTime::UNIX_EPOCH)
                                    .unwrap_or_default()
                                    .as_secs(),
                                thumbnail,
                            });
                        }
                    }
                }
            }
        }
    }

    screenshots.sort_by(|a, b| b.created.cmp(&a.created));

    Ok(screenshots)
}


pub fn init_discord_rpc(state: State<'_, AppState>) -> Result<(), String> {
    let mut client = DiscordIpcClient::new("1524966490598543432").map_err(|e| e.to_string())?;

    // It's ok if this fails (Discord might not be open)
    let _ = client.connect();

    let mut rpc_guard = state.discord_rpc.lock().unwrap();
    *rpc_guard = Some(client);

    Ok(())
}

pub fn update_discord_rpc(
    state: State<'_, AppState>,
    details: String,
    state_str: String,
) -> Result<(), String> {
    *state.discord_activity.lock().unwrap() = (details, state_str);
    send_discord_activity(&state, load_settings(&state.launcher_dir).hacker_mode)
}

// Increases opsec by one billion trillion
pub fn discord_activity_lines(hacker_mode: bool, normal: &(String, String)) -> (&str, Option<&str>) {
    if hacker_mode {
        ("Hacking into the mainframe", None)
    } else {
        (&normal.0, Some(&normal.1))
    }
}

#[test]
pub fn hacker_activity_omits_second_line_and_restores_normal() {
    let normal = ("Playing test instance".to_string(), "In-Game".to_string());
    assert_eq!(
        discord_activity_lines(true, &normal),
        ("Hacking into the mainframe", None)
    );
    assert_eq!(
        discord_activity_lines(false, &normal),
        ("Playing test instance", Some("In-Game"))
    );
}

pub fn send_discord_activity(state: &AppState, hacker_mode: bool) -> Result<(), String> {
    let normal = state.discord_activity.lock().unwrap().clone();
    let (details, second_line) = discord_activity_lines(hacker_mode, &normal);
    let mut rpc_guard = state.discord_rpc.lock().unwrap();
    if let Some(client) = rpc_guard.as_mut() {
        let mut payload = activity::Activity::new()
            .details(details)
            .assets(activity::Assets::new().large_image("icon")); // Assuming we upload an 'icon' asset to Discord Portal
        if let Some(line) = second_line {
            payload = payload.state(line);
        }
        client
            .set_activity(payload)
            .map_err(|e| format!("Failed to update Discord activity: {}", e))?;
    }
    Ok(())
}

/// What the Leather API accepted as proof that this launcher controls a Minecraft name.
pub enum IdentityProof {
    /// Offline (cracked) accounts have nothing to prove; the server just issues a one-time proof.
    Offline(String),
    /// Online accounts: the server's challenge, which the launcher has already "joined" with Mojang
    /// using the account's session token, so the server can confirm it via hasJoined.
    Mojang(String),
}

/// Asks the Leather API for an identity challenge for `mc_name` and, for online accounts, answers
/// it by joining the challenge as a server id with Mojang. Used for linking a Discord account and
/// for transferring a Leather identity to another name, so ownership of the name is always proven.
pub async fn request_identity_proof(
    state: &State<'_, AppState>,
    mc_name: &str,
    account_type: &str,
) -> Result<IdentityProof, String> {
    let client = reqwest::Client::new();
    let challenge_response = client
        .post(format!("{}/auth/identity-challenge", api_base()))
        .json(&serde_json::json!({ "mcName": mc_name, "accountType": account_type }))
        .send()
        .await
        .map_err(|e| format!("Account verification failed: {}", e))?;
    let challenge_status = challenge_response.status();
    let challenge_data: serde_json::Value =
        challenge_response.json().await.map_err(|e| e.to_string())?;

    if challenge_status == reqwest::StatusCode::FORBIDDEN && challenge_data["error"] == "No" {
        let proof = challenge_data["proof"]
            .as_str()
            .ok_or("Server did not return an offline proof")?;
        return Ok(IdentityProof::Offline(proof.to_string()));
    }
    if !challenge_status.is_success() {
        return Err(challenge_data["error"]
            .as_str()
            .unwrap_or("Account verification failed")
            .to_string());
    }

    let challenge = challenge_data["challenge"]
        .as_str()
        .ok_or("Server did not return a Minecraft challenge")?;
    let account = load_accounts(&state.launcher_dir)
        .accounts
        .into_iter()
        .find(|account| {
            account.account_type == "msa" && account.username.eq_ignore_ascii_case(mc_name)
        })
        .ok_or("The selected online account is not signed into Microsoft.")?;
    let stored = load_tokens(&account.uuid)
        .ok_or("Microsoft login expired. Remove the account and sign in again.")?;
    let minecraft_token = if !stored.access_token.is_empty()
        && stored.expires_at > chrono::Utc::now().timestamp() + 60
    {
        stored.access_token
    } else {
        refresh_session(&account.uuid).await?
    };
    let join_response = client
        .post("https://sessionserver.mojang.com/session/minecraft/join")
        .json(&serde_json::json!({
            "accessToken": minecraft_token,
            "selectedProfile": account.uuid.replace('-', ""),
            "serverId": challenge
        }))
        .send()
        .await
        .map_err(|e| format!("Mojang verification failed: {}", e))?;
    if !join_response.status().is_success() {
        return Err(
            "Mojang rejected the online-account proof. Sign into Microsoft again and retry."
                .to_string(),
        );
    }
    Ok(IdentityProof::Mojang(challenge.to_string()))
}

/// Proof for the Leather API that this launcher controls `mc_name`, as JSON the caller merges into
/// its request body: `{"proof": ...}` for offline accounts or `{"challenge": ...}` for online ones.
pub async fn prove_account_identity(
    state: State<'_, AppState>,
    mc_name: String,
    account_type: String,
) -> Result<serde_json::Value, String> {
    Ok(match request_identity_proof(&state, &mc_name, &account_type).await? {
        IdentityProof::Offline(proof) => serde_json::json!({ "proof": proof }),
        IdentityProof::Mojang(challenge) => serde_json::json!({ "challenge": challenge }),
    })
}

pub async fn start_discord_oauth(
    state: State<'_, AppState>,
    mc_name: String,
    account_type: String,
) -> Result<String, String> {
    use std::io::{Read, Write};
    use std::net::TcpListener;

    let url = match request_identity_proof(&state, &mc_name, &account_type).await? {
        IdentityProof::Offline(proof) => reqwest::Url::parse_with_params(
            &format!("{}/auth/discord", api_base()),
            &[("proof", proof.as_str())],
        ),
        IdentityProof::Mojang(challenge) => reqwest::Url::parse_with_params(
            &format!("{}/auth/discord", api_base()),
            &[("challenge", challenge.as_str())],
        ),
    }
    .map_err(|e| format!("Bad auth URL: {}", e))?
    .to_string();

    #[cfg(target_os = "windows")]
    {
        use std::os::windows::process::CommandExt;
        const CREATE_NO_WINDOW: u32 = 0x08000000;
        std::process::Command::new("cmd")
            .args(["/C", "start", "", &url])
            .creation_flags(CREATE_NO_WINDOW)
            .spawn()
            .map_err(|e| format!("Failed to open browser: {}", e))?;
    }
    #[cfg(target_os = "macos")]
    {
        std::process::Command::new("open")
            .arg(&url)
            .spawn()
            .map_err(|e| format!("Failed to open browser: {}", e))?;
    }
    #[cfg(not(any(target_os = "windows", target_os = "macos")))]
    {
        std::process::Command::new("xdg-open")
            .arg(&url)
            .spawn()
            .map_err(|e| format!("Failed to open browser: {}", e))?;
    }

    // 2. Listen for the redirect back from the Node.js API on port 3456
    let listener = TcpListener::bind("127.0.0.1:3456")
        .map_err(|e| format!("Failed to bind callback port 3456: {}", e))?;

    // 200ms accept poll against a deadline, so an abandoned login releases
    // the port instead of pinning a thread forever. Swap for a oneshot channel if the
    // launcher ever needs to cancel the wait early.
    let token = tokio::task::spawn_blocking(move || {
        listener.set_nonblocking(true).ok();
        let deadline = std::time::Instant::now() + std::time::Duration::from_secs(300);

        while std::time::Instant::now() < deadline {
            let (mut stream, _) = match listener.accept() {
                Ok(pair) => pair,
                Err(ref e) if e.kind() == io::ErrorKind::WouldBlock => {
                    std::thread::sleep(std::time::Duration::from_millis(200));
                    continue;
                }
                Err(_) => break,
            };

            stream.set_nonblocking(false).ok();
            let mut buffer = [0; 2048];
            stream.read(&mut buffer).unwrap_or_default();
            let request = String::from_utf8_lossy(&buffer);

            if request.starts_with("GET /auth?token=") {
                if let Some(token_start) = request.find("?token=") {
                    let token_part = &request[token_start + 7..];
                    let token_end = token_part
                        .find(|c| c == ' ' || c == '&')
                        .unwrap_or(token_part.len());

                    let response = "HTTP/1.1 200 OK\r\nContent-Type: text/html\r\n\r\n\
                    <html><body style='font-family: sans-serif; text-align: center; margin-top: 50px;'>\
                    <h2>Login Successful!</h2><p>You can close this window and return to Leather Client.</p>\
                    <script>setTimeout(() => window.close(), 1500);</script></body></html>";
                    stream.write_all(response.as_bytes()).ok();

                    return Some(token_part[..token_end].to_string());
                }
            }

            stream.write_all(b"HTTP/1.1 400 Bad Request\r\n\r\nBad Request").ok();
        }
        None
    })
    .await
    .map_err(|e| format!("Callback task failed: {}", e))?;

    token.ok_or_else(|| "Discord login timed out or was cancelled.".to_string())
}

pub async fn is_first_launch(state: State<'_, AppState>) -> Result<bool, String> {
    // user.tuff also holds token records, so the marker is a line, not the
    // file's existence.
    let flag_file = state.launcher_dir.join("user.tuff");
    let done = fs::read_to_string(&flag_file)
        .map(|raw| raw.lines().any(|line| line.trim() == "setup_complete=true"))
        .unwrap_or(false);
    Ok(!done)
}

pub async fn finish_first_launch(state: State<'_, AppState>) -> Result<(), String> {
    let flag_file = state.launcher_dir.join("user.tuff");

    // Read-modify-write: never drop the token records kept in the same file.
    let existing = fs::read_to_string(&flag_file).unwrap_or_default();
    if existing.lines().any(|line| line.trim() == "setup_complete=true") {
        return Ok(());
    }
    let mut content = existing;
    if !content.is_empty() && !content.ends_with('\n') {
        content.push('\n');
    }
    content.push_str("setup_complete=true\n");
    fs::write(&flag_file, content).map_err(|e| e.to_string())?;
    Ok(())
}

pub fn is_game_downloaded(state: State<'_, AppState>, version: String, mod_loader: String) -> bool {
    let launcher_dir = &state.launcher_dir;
    let version_dir = launcher_dir.join("versions").join(&version);
    let client_jar = version_dir.join(format!("{}.jar", &version));

    if !client_jar.exists() {
        return false;
    }

    if mod_loader == "fabric" || mod_loader == "leather" {
        let fabric_json_path = launcher_dir
            .join("versions")
            .join(format!("{}-fabric", version))
            .join(format!("{}-fabric.json", version));
        if !fabric_json_path.exists() {
            return false;
        }
    } else if mod_loader == "neoforge" || mod_loader == "forge" {
        if find_loader_profile(launcher_dir, &mod_loader, &version).is_none() {
            return false;
        }
    }

    // Fast-path: if marked installed, skip expensive asset scanning
    let installed_marker = version_dir.join(".installed");
    if installed_marker.exists() {
        return true;
    }

    // Fallback: verify asset index objects if marker doesn't exist yet
    if let Ok(version_json_text) =
        fs::read_to_string(version_dir.join(format!("{}.json", &version)))
    {
        if let Ok(version_info) = serde_json::from_str::<VersionInfo>(&version_json_text) {
            let asset_index_path = launcher_dir
                .join("assets")
                .join("indexes")
                .join(format!("{}.json", version_info.asset_index.id));

            match fs::read_to_string(&asset_index_path) {
                Ok(asset_index_text) => match serde_json::from_str::<AssetIndex>(&asset_index_text)
                {
                    Ok(asset_index) => {
                        let objects_dir = launcher_dir.join("assets").join("objects");
                        for obj in asset_index.objects.values() {
                            let asset_path = objects_dir.join(&obj.hash[..2]).join(&obj.hash);
                            if !asset_path.exists() {
                                return false;
                            }
                        }
                    }
                    Err(_) => return false,
                },
                Err(_) => return false,
            }
        } else {
            return false;
        }
    } else {
        return false;
    }

    // Cache successful verification so future calls are O(1)
    fs::write(&installed_marker, "1").ok();
    true
}


pub async fn launch_dev_launcher() -> Result<(), String> {
    let exe = std::env::current_exe().map_err(|e| e.to_string())?;

    let dev_dir = dirs::desktop_dir()
        .unwrap_or_else(|| std::path::PathBuf::from("."))
        .join("leatherdev");

    let webview_dir = dev_dir.join("webview");

    std::process::Command::new(exe)
        .env("LEATHER_DEV_INSTANCE", "1")
        .env(
            "WEBVIEW2_USER_DATA_FOLDER",
            webview_dir.to_string_lossy().to_string(),
        )
        .spawn()
        .map_err(|e| e.to_string())?;
    Ok(())
}


// Wayland has no per-window icon: the desktop finds it through a .desktop file named after the app id
// ("leather-client"). AppImages and dev builds don't install one, so write a hidden entry (no menu item) and
// the icon into the user's data dir. Flatpak exports its own.
#[cfg(target_os = "linux")]
pub fn install_desktop_entry() {
    let Some(data) = dirs::data_dir() else { return };
    let exec = std::env::var_os("APPIMAGE")
        .map(PathBuf::from)
        .or_else(|| std::env::current_exe().ok());
    let Some(exec) = exec else { return };
    let apps = data.join("applications");
    let icons = data.join("icons/hicolor/256x256/apps");
    if fs::create_dir_all(&apps).is_err() || fs::create_dir_all(&icons).is_err() {
        return;
    }
    let icon = icons.join("leather-client.png");
    if !icon.exists() {
        fs::write(&icon, include_bytes!("../icons/128x128@2x.png")).ok();
    }
    // A full path, not a theme name: Plasma's icon cache can miss a theme icon added while it's running.
    let entry = format!(
        "[Desktop Entry]\nType=Application\nName=Leather Client\nExec=\"{}\"\nIcon={}\nStartupWMClass=leather-client\nNoDisplay=true\n",
        exec.display(),
        icon.display()
    );
    let desktop = apps.join("leather-client.desktop");
    if fs::read_to_string(&desktop).ok().as_deref() != Some(entry.as_str()) {
        fs::write(&desktop, entry).ok();
    }
}


pub fn is_flatpak() -> bool {
    std::env::var_os("FLATPAK_ID").is_some()
}

/// Opens a file or folder with the OS default handler (replaces `tauri_plugin_opener::open_path`).
pub fn open_path_shim(path: String, _with: Option<&str>) -> Result<(), String> {
    open::that(path).map_err(|e| e.to_string())
}

/// What Tauri's `main()` used to do before opening a window: resolve the data directory, start
/// the token store and logger, and build the shared `AppState`.
pub fn init_state() -> AppState {
    #[cfg(target_os = "linux")]
    if !is_flatpak() {
        install_desktop_entry();
    }
    let launcher_dir = if std::env::var("LEATHER_DEV_INSTANCE").unwrap_or_default() == "1" {
        dirs::desktop_dir()
            .unwrap_or_else(|| PathBuf::from("."))
            .join("leatherdev")
    } else if cfg!(target_os = "linux") && is_flatpak() {
        // Flatpak redirects XDG_DATA_HOME into its sandbox. Use the same
        // LeatherClient directory as the AppImage, with narrow filesystem access.
        dirs::home_dir()
            .unwrap_or_else(|| PathBuf::from("."))
            .join(".local/share/LeatherClient")
    } else {
        dirs::data_dir()
            .unwrap_or_else(|| PathBuf::from("."))
            .join("LeatherClient")
    };

    fs::create_dir_all(&launcher_dir).expect("Failed to create launcher directory");

    // Tells the token store where launcher state lives: tokens are kept in
    // plaintext in user.tuff next to accounts.json on every platform.
    secret_store::init(launcher_dir.clone());

    // Opt-in log file (Settings > Logs); stderr is always mirrored for redirected launches.
    logger::init(launcher_dir.clone(), load_settings(&launcher_dir).logging_enabled);
    logger::info(&format!(
        "Leather Client {} starting ({}, {})",
        env!("CARGO_PKG_VERSION"),
        std::env::consts::OS,
        std::env::consts::ARCH
    ));
    println!("Leather Client data directory: {}", launcher_dir.display());
    DEV_LOCAL_API.store(
        load_dev_settings(&launcher_dir).use_local_api,
        std::sync::atomic::Ordering::Relaxed,
    );

    #[cfg(target_os = "windows")]
    let game_job = GameJob::new().expect("Failed to initialize Minecraft process lifetime guard");

    AppState {
        game_process: Arc::new(Mutex::new(None)),
        #[cfg(target_os = "windows")]
        game_job,
        launcher_dir,
        discord_rpc: Arc::new(Mutex::new(None)),
        discord_activity: Mutex::new(("Idle".to_string(), "Browsing launcher".to_string())),
        console_log_buffer: Arc::new(Mutex::new(HashMap::new())),
        nvidia_gpu_cached: Arc::new(Mutex::new(None)),
    }
}

/// The device-code poll loop formerly in `msaAuth.ts`: keeps polling until the user finishes the
/// browser step (returning the account) or the code expires (returning `None`). Drop the future
/// to cancel.
pub async fn msa_wait_for_login(
    app_state: &AppState,
    code: &DeviceCodeResponse,
) -> Result<Option<Account>, String> {
    let deadline = std::time::Instant::now() + std::time::Duration::from_secs(code.expires_in);
    let mut delay = std::time::Duration::from_secs(5);
    while std::time::Instant::now() < deadline {
        match poll_msa_auth(State(app_state), code.device_code.clone()).await {
            Ok(account) => return Ok(Some(account)),
            Err(e) if e == "authorization_pending" || e == "slow_down" => {
                if e == "slow_down" {
                    delay += std::time::Duration::from_secs(5); // Microsoft asked us to back off
                }
                tokio::time::sleep(delay).await;
            }
            Err(e) => return Err(e),
        }
    }
    Ok(None)
}

/// Supported Leather Companion versions, straight from the CDN manifest's `minecraft` map.
/// Falls back to the hardcoded list at the call site, so an offline launch still works.
pub async fn fetch_leather_versions() -> Result<Vec<(String, String)>, String> {
    let client = reqwest::Client::builder()
        .timeout(std::time::Duration::from_secs(8))
        .build()
        .map_err(|e| e.to_string())?;
    let url = format!("{}/assets/mods/versions.json", api_base());
    let res = client.get(&url).send().await.map_err(|e| e.to_string())?;
    if !res.status().is_success() {
        return Err(format!("HTTP {}", res.status().as_u16()));
    }
    let json: serde_json::Value = res.json().await.map_err(|e| e.to_string())?;
    let mut out: Vec<(String, String)> = Vec::new();
    if let Some(mc) = json.get("minecraft").and_then(|v| v.as_object()) {
        for (version, entry) in mc {
            let label = entry.get("name").and_then(|n| n.as_str()).unwrap_or(version).to_string();
            out.push((version.clone(), label));
        }
    }
    if out.is_empty() {
        return Err("manifest lists no Minecraft versions".to_string());
    }
    let key = |v: &str| v.split('.').map(|p| p.parse::<u64>().unwrap_or(0)).collect::<Vec<_>>();
    out.sort_by(|a, b| key(&b.0).cmp(&key(&a.0)));
    Ok(out)
}

/// Minecraft versions Leather Client (the Companion Mod) is built for: (version, picker label).
pub const LEATHER_VERSIONS: &[(&str, &str)] = &[
    ("26.4", "26.4 Fabric"),
    ("26.3", "26.3 Fabric"),
    ("26.2", "26.2 Fabric"),
    ("26.1", "26.1 Fabric"),
    ("1.21.11", "1.21.11 Fabric"),
    ("1.21.10", "1.21.10 Fabric"),
    ("1.21.9", "1.21.9 Fabric"),
    ("1.21.8", "1.21.8 Fabric"),
    ("1.21.7", "1.21.7 Fabric"),
    ("1.21.6", "1.21.6 Fabric"),
    ("1.21.5", "1.21.5 Fabric"),
    ("1.21.4", "1.21.4 Fabric"),
    ("1.21.3", "1.21.3 Fabric"),
    ("1.21.2", "1.21.2 Fabric"),
    ("1.21.1", "1.21.1 Fabric"),
    ("1.21", "1.21 Fabric"),
    ("1.8.9", "1.8.9 Fabric"),
];

/// Whether a Companion Mod build exists for this version + loader.
pub fn is_companion_mod_available(version: &str, loader: &str) -> bool {
    if version.is_empty() || loader == "none" || loader == "leather" {
        return false;
    }
    (version.starts_with("1.21") || version.starts_with("26.")) && loader == "fabric"
}

/// Dev-only: packs `manifest.json` and all PNG sheets in `snapshots_dir` into a single `ui.zip` bundle.
#[cfg(feature = "dev")]
pub fn export_ui_zip(snapshots_dir: &Path, out_zip: &Path) -> Result<usize, String> {
    use std::io::Write;
    let file = fs::File::create(out_zip).map_err(|e| format!("create zip: {e}"))?;
    let mut zw = zip::ZipWriter::new(file);
    let opts = zip::write::SimpleFileOptions::default().compression_method(zip::CompressionMethod::Stored);
    let mut count = 0usize;
    let entries = fs::read_dir(snapshots_dir).map_err(|e| format!("read snapshots dir: {e}"))?;
    for entry in entries.flatten() {
        let p = entry.path();
        if !p.is_file() {
            continue;
        }
        let name = entry.file_name().to_string_lossy().into_owned();
        if !(name == "manifest.json" || name.ends_with(".png")) {
            continue;
        }
        let bytes = fs::read(&p).map_err(|e| format!("read {name}: {e}"))?;
        zw.start_file(&name, opts).map_err(|e| format!("zip start {name}: {e}"))?;
        zw.write_all(&bytes).map_err(|e| format!("zip write {name}: {e}"))?;
        count += 1;
    }
    zw.finish().map_err(|e| format!("zip finish: {e}"))?;
    if count == 0 {
        return Err("No snapshot PNGs found - capture the UI atlas first.".into());
    }
    Ok(count)
}


#[cfg(test)]
mod log_reader_tests {
    use super::read_log_lines;

    struct FailingReader {
        first: Option<&'static [u8]>,
    }

    impl std::io::Read for FailingReader {
        fn read(&mut self, buf: &mut [u8]) -> std::io::Result<usize> {
            if let Some(data) = self.first.take() {
                let n = data.len().min(buf.len());
                buf[..n].copy_from_slice(&data[..n]);
                return Ok(n);
            }
            Err(std::io::Error::new(std::io::ErrorKind::Other, "terminal read failure"))
        }
    }

    #[test]
    fn keeps_reading_after_invalid_utf8_line() {
        let mut lines = Vec::new();
        read_log_lines(&b"before\n\xff\nafter\n"[..], |line| lines.push(line));
        assert_eq!(lines.len(), 3);
        assert_eq!(lines[0], "before");
        assert!(lines[1].contains('\u{fffd}'));
        assert_eq!(lines[2], "after");
    }

    #[test]
    fn stops_on_terminal_read_failure() {
        let mut lines = Vec::new();
        read_log_lines(FailingReader { first: Some(b"before\n") }, |line| lines.push(line));
        assert_eq!(lines, vec!["before".to_string()]);
    }
}
