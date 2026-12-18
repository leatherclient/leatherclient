#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

use sha2::{Digest, Sha256};
use std::io::Write;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::Arc;

const RELEASES_BASE: &str =
    "https://github.com/Leather-Client/version/releases/latest/download";
const INSTALLER_NAME: &str = "LeatherClient-Setup.exe";

fn main() {
    #[cfg(windows)]
    show_info_notice();

    let done_flag = Arc::new(AtomicBool::new(false));
    let done_flag_ui = done_flag.clone();

    #[cfg(windows)]
    let ui_handle = std::thread::spawn(move || {
        show_progress_dialog(done_flag_ui);
    });

    let result = run();

    done_flag.store(true, Ordering::Relaxed);

    #[cfg(windows)]
    let _ = ui_handle.join();

    if let Err(e) = result {
        show_error(&format!("Couldn't download Leather Client:\n\n{e}"));
        std::process::exit(1);
    }
}

fn run() -> Result<(), String> {
    let client = reqwest::blocking::Client::builder()
        .user_agent("leatherclient-bootstrap")
        .connect_timeout(std::time::Duration::from_secs(30))
        .timeout(std::time::Duration::from_secs(300))
        .build()
        .map_err(|e| e.to_string())?;

    let installer_url = format!("{RELEASES_BASE}/{INSTALLER_NAME}");
    let hash_url = format!("{RELEASES_BASE}/{INSTALLER_NAME}.sha256");

    let mut installer_bytes_opt = None;
    let mut last_err = String::new();
    for _attempt in 1..=3 {
        match client.get(&installer_url).send().and_then(|r| r.error_for_status()?.bytes()) {
            Ok(bytes) => {
                installer_bytes_opt = Some(bytes);
                break;
            }
            Err(e) => {
                last_err = e.to_string();
                std::thread::sleep(std::time::Duration::from_secs(1));
            }
        }
    }
    let installer_bytes = installer_bytes_opt.ok_or_else(|| format!("download failed: {last_err}"))?;

    let expected_hex = client
        .get(&hash_url)
        .send()
        .map_err(|e| format!("checksum download failed: {e}"))?
        .error_for_status()
        .map_err(|e| format!("checksum download failed: {e}"))?
        .text()
        .map_err(|e| e.to_string())?;

    let expected_hex = expected_hex
        .split_whitespace()
        .next()
        .ok_or("checksum file was empty")?
        .to_lowercase();

    let mut hasher = Sha256::new();
    hasher.update(&installer_bytes);
    let actual_hex = hex_encode(&hasher.finalize());

    if actual_hex != expected_hex {
        return Err("downloaded installer failed checksum verification".into());
    }

    let installer_path = std::env::temp_dir().join(INSTALLER_NAME);
    {
        let mut file = std::fs::File::create(&installer_path).map_err(|e| e.to_string())?;
        file.write_all(&installer_bytes).map_err(|e| e.to_string())?;
    }

    std::process::Command::new(&installer_path)
        .spawn()
        .map_err(|e| format!("couldn't launch installer: {e}"))?;

    Ok(())
}

fn hex_encode(bytes: &[u8]) -> String {
    bytes.iter().map(|b| format!("{b:02x}")).collect()
}

#[cfg(windows)]
fn show_progress_dialog(done: Arc<AtomicBool>) {
    use std::ffi::c_void;

    #[repr(C)]
    struct TASKDIALOGCONFIG {
        cbSize: u32,
        hwndParent: *mut c_void,
        hInstance: *mut c_void,
        dwFlags: u32,
        dwCommonButtons: u32,
        pszWindowTitle: *const u16,
        hMainIcon: *mut c_void,
        pszMainInstruction: *const u16,
        pszContent: *const u16,
        cButtons: u32,
        pButtons: *const c_void,
        nDefaultButton: i32,
        cRadioButtons: u32,
        pRadioButtons: *const c_void,
        nDefaultRadioButton: i32,
        pszVerificationText: *const u16,
        pszExpandedInformation: *const u16,
        pszExpandedControlText: *const u16,
        pszCollapsedControlText: *const u16,
        hFooterIcon: *mut c_void,
        pszFooter: *const u16,
        pfCallback: Option<unsafe extern "system" fn(*mut c_void, u32, usize, isize, usize) -> i32>,
        lpCallbackData: usize,
        cxWidth: u32,
    }

    const TDF_SHOW_MARQUEE_PROGRESS_BAR: u32 = 0x0004;
    const TDF_CALLBACK_TIMER: u32 = 0x0800;
    const TDN_CREATED: u32 = 0;
    const TDN_TIMER: u32 = 4;
    const TDM_SET_PROGRESS_BAR_MARQUEE: u32 = 0x0400 + 107;
    const TDM_CLICK_BUTTON: u32 = 0x0400 + 102;
    const IDCANCEL: i32 = 2;

    static DONE_FLAG: std::sync::atomic::AtomicBool = std::sync::atomic::AtomicBool::new(false);
    DONE_FLAG.store(done.load(Ordering::Relaxed), Ordering::Relaxed);

    unsafe extern "system" fn callback(
        hwnd: *mut c_void,
        msg: u32,
        _wparam: usize,
        _lparam: isize,
        data: usize,
    ) -> i32 {
        if msg == TDN_CREATED {
            SendMessageW(hwnd, TDM_SET_PROGRESS_BAR_MARQUEE, 1, 30);
        } else if msg == TDN_TIMER {
            let done_ref = &*(data as *const AtomicBool);
            if done_ref.load(Ordering::Relaxed) {
                SendMessageW(hwnd, TDM_CLICK_BUTTON, IDCANCEL as usize, 0);
            }
        }
        0
    }

    #[link(name = "comctl32")]
    extern "system" {
        fn TaskDialogIndirect(
            pTaskConfig: *const TASKDIALOGCONFIG,
            pnButton: *mut i32,
            pnRadioButton: *mut i32,
            pfVerificationFlagChecked: *mut i32,
        ) -> i32;
        fn SendMessageW(hwnd: *mut c_void, msg: u32, wparam: usize, lparam: isize) -> isize;
    }

    let to_wide = |s: &str| -> Vec<u16> { s.encode_utf16().chain(std::iter::once(0)).collect() };
    let title = to_wide("Leather Client Setup");
    let instruction = to_wide("Downloading Leather Client...");
    let content = to_wide("Fetching the latest release files from GitHub. Please wait...");

    let done_ptr = Arc::into_raw(done) as usize;

    let config = TASKDIALOGCONFIG {
        cbSize: std::mem::size_of::<TASKDIALOGCONFIG>() as u32,
        hwndParent: std::ptr::null_mut(),
        hInstance: std::ptr::null_mut(),
        dwFlags: TDF_SHOW_MARQUEE_PROGRESS_BAR | TDF_CALLBACK_TIMER,
        dwCommonButtons: 0,
        pszWindowTitle: title.as_ptr(),
        hMainIcon: std::ptr::null_mut(),
        pszMainInstruction: instruction.as_ptr(),
        pszContent: content.as_ptr(),
        cButtons: 0,
        pButtons: std::ptr::null(),
        nDefaultButton: 0,
        cRadioButtons: 0,
        pRadioButtons: std::ptr::null(),
        nDefaultRadioButton: 0,
        pszVerificationText: std::ptr::null(),
        pszExpandedInformation: std::ptr::null(),
        pszExpandedControlText: std::ptr::null(),
        pszCollapsedControlText: std::ptr::null(),
        hFooterIcon: std::ptr::null_mut(),
        pszFooter: std::ptr::null(),
        pfCallback: Some(callback),
        lpCallbackData: done_ptr,
        cxWidth: 0,
    };

    unsafe {
        let mut button = 0;
        TaskDialogIndirect(&config, &mut button, std::ptr::null_mut(), std::ptr::null_mut());
        let _ = Arc::from_raw(done_ptr as *const AtomicBool);
    }
}

fn show_error(message: &str) {
    #[cfg(windows)]
    {
        use std::ffi::c_void;

        #[link(name = "user32")]
        extern "system" {
            fn MessageBoxW(
                hwnd: *mut c_void,
                text: *const u16,
                caption: *const u16,
                utype: u32,
            ) -> i32;
        }

        let to_wide = |s: &str| -> Vec<u16> {
            s.encode_utf16().chain(std::iter::once(0)).collect()
        };
        let text = to_wide(message);
        let caption = to_wide("Leather Client Setup");
        const MB_ICONERROR: u32 = 0x10;
        unsafe {
            MessageBoxW(std::ptr::null_mut(), text.as_ptr(), caption.as_ptr(), MB_ICONERROR);
        }
    }
    #[cfg(not(windows))]
    {
        eprintln!("{message}");
    }
}

#[cfg(windows)]
fn show_info_notice() {
    use std::ffi::c_void;

    #[link(name = "user32")]
    extern "system" {
        fn MessageBoxW(
            hwnd: *mut c_void,
            text: *const u16,
            caption: *const u16,
            utype: u32,
        ) -> i32;
    }

    let to_wide = |s: &str| -> Vec<u16> { s.encode_utf16().chain(std::iter::once(0)).collect() };
    let text = to_wide("Downloading Leather Client from GitHub...\n\nPlease click OK to start downloading the latest release files.");
    let caption = to_wide("Leather Client Setup");
    const MB_ICONINFORMATION: u32 = 0x40;
    const MB_OK: u32 = 0x00;

    unsafe {
        MessageBoxW(std::ptr::null_mut(), text.as_ptr(), caption.as_ptr(), MB_OK | MB_ICONINFORMATION);
    }
}
