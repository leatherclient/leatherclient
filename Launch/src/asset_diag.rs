//! Dev-only (`#[cfg(feature = "dev")]`) asset verification & diagnostic contact-sheet PNG generator.
//! Completely stripped from non-dev / beta / release builds (zero bytes, zero RAM, zero CPU).
use crate::theme;
use image::{Rgba, RgbaImage};
use std::path::{Path, PathBuf};
use std::time::Instant;

pub struct Report {
    pub passed: usize,
    pub total: usize,
    pub elapsed_ms: u128,
    pub path: PathBuf,
    pub png_bytes: Vec<u8>,
    pub checks: Vec<Check>,
}

pub struct Check {
    pub name: String,
    pub ok: bool,
    pub detail: String,
}

/// Every embedded SVG icon in `Launch/assets/icons/` (name, raw bytes).
pub const ALL_ICONS: &[(&str, &[u8])] = &[
    ("play", include_bytes!("../assets/icons/play.svg")),
    ("layers", include_bytes!("../assets/icons/layers.svg")),
    ("compass", include_bytes!("../assets/icons/compass.svg")),
    ("camera", include_bytes!("../assets/icons/camera.svg")),
    ("sliders", include_bytes!("../assets/icons/sliders.svg")),
    ("users", include_bytes!("../assets/icons/users.svg")),
    ("newspaper", include_bytes!("../assets/icons/newspaper.svg")),
    ("flask-conical", include_bytes!("../assets/icons/flask-conical.svg")),
    ("code-2", include_bytes!("../assets/icons/code-2.svg")),
    ("settings", include_bytes!("../assets/icons/settings.svg")),
    ("chevron-down", include_bytes!("../assets/icons/chevron-down.svg")),
    ("square", include_bytes!("../assets/icons/square.svg")),
    ("minus", include_bytes!("../assets/icons/minus.svg")),
    ("x", include_bytes!("../assets/icons/x.svg")),
    ("user", include_bytes!("../assets/icons/user.svg")),
    ("search", include_bytes!("../assets/icons/search.svg")),
    ("plus", include_bytes!("../assets/icons/plus.svg")),
    ("package", include_bytes!("../assets/icons/package.svg")),
    ("folder", include_bytes!("../assets/icons/folder.svg")),
    ("terminal", include_bytes!("../assets/icons/terminal.svg")),
    ("trash-2", include_bytes!("../assets/icons/trash-2.svg")),
    ("download", include_bytes!("../assets/icons/download.svg")),
    ("chevron-up", include_bytes!("../assets/icons/chevron-up.svg")),
    ("refresh-cw", include_bytes!("../assets/icons/refresh-cw.svg")),
    ("copy", include_bytes!("../assets/icons/copy.svg")),
    ("check-circle-2", include_bytes!("../assets/icons/check-circle-2.svg")),
    ("image-off", include_bytes!("../assets/icons/image-off.svg")),
    ("image", include_bytes!("../assets/icons/image.svg")),
    ("sun", include_bytes!("../assets/icons/sun.svg")),
    ("sparkles", include_bytes!("../assets/icons/sparkles.svg")),
    ("chevron-left", include_bytes!("../assets/icons/chevron-left.svg")),
];

const ICON_PNG: &[u8] = include_bytes!("../assets/icon.png");
const LOGO_PNG: &[u8] = include_bytes!("../assets/logo_long_no_bkg.png");

pub async fn run(launcher_dir: PathBuf) -> Result<Report, String> {
    let t0 = Instant::now();

    let client = reqwest::Client::builder()
        .user_agent(concat!("LeatherClient-Diag/", env!("CARGO_PKG_VERSION")))
        .timeout(std::time::Duration::from_secs(6))
        .build()
        .map_err(|e| e.to_string())?;

    let versions_check = {
        let ts = Instant::now();
        match client.get("https://api.leatherclient.net/assets/mods/versions.json").send().await {
            Ok(r) if r.status().is_success() => match r.json::<serde_json::Value>().await {
                Ok(v) => {
                    let ver = v["version"].as_str().unwrap_or("?");
                    Check { name: "API versions.json".into(), ok: ver != "?", detail: format!("v{ver} ({} ms)", ts.elapsed().as_millis()) }
                }
                Err(e) => Check { name: "API versions.json".into(), ok: false, detail: format!("bad JSON: {e}") },
            },
            Ok(r) => Check { name: "API versions.json".into(), ok: false, detail: format!("HTTP {}", r.status().as_u16()) },
            Err(e) => Check { name: "API versions.json".into(), ok: false, detail: format!("unreachable: {e}") },
        }
    };

    let modrinth_check = {
        let ts = Instant::now();
        match client.get("https://api.modrinth.com/v2/search?limit=1").send().await {
            Ok(r) if r.status().is_success() => Check {
                name: "Modrinth v2 API".into(),
                ok: true,
                detail: format!("HTTP 200 ({} ms)", ts.elapsed().as_millis()),
            },
            Ok(r) => Check { name: "Modrinth v2 API".into(), ok: false, detail: format!("HTTP {}", r.status().as_u16()) },
            Err(e) => Check { name: "Modrinth v2 API".into(), ok: false, detail: format!("unreachable: {e}") },
        }
    };

    // 2. CPU/disk checks + PNG contact-sheet compilation on blocking pool.
    let dir_clone = launcher_dir.clone();
    tokio::task::spawn_blocking(move || -> Result<Report, String> {
        let mut checks = Vec::new();

        let mut bad_svgs = Vec::new();
        for (name, bytes) in ALL_ICONS {
            let s = std::str::from_utf8(bytes).unwrap_or("");
            if !s.contains("<svg") || !s.contains("</svg>") || !s.contains("viewBox") {
                bad_svgs.push(*name);
            }
        }
        checks.push(Check {
            name: format!("Embedded SVGs ({})", ALL_ICONS.len()),
            ok: bad_svgs.is_empty(),
            detail: if bad_svgs.is_empty() { "all valid SVG + viewBox".into() } else { format!("invalid: {}", bad_svgs.join(", ")) },
        });

        // Decode icon.png & logo_long_no_bkg.png.
        let icon_img = image::load_from_memory(ICON_PNG).ok().map(|i| i.to_rgba8());
        let icon_ok = icon_img.as_ref().is_some_and(|i| i.width() > 0 && i.height() > 0 && i.pixels().any(|p| p[3] > 0));
        checks.push(Check {
            name: "Asset icon.png".into(),
            ok: icon_ok,
            detail: icon_img.as_ref().map(|i| format!("{}x{} ({} B)", i.width(), i.height(), ICON_PNG.len())).unwrap_or_else(|| "decode failed".into()),
        });

        let logo_img = image::load_from_memory(LOGO_PNG).ok().map(|i| i.to_rgba8());
        let logo_ok = logo_img.as_ref().is_some_and(|i| i.width() > 0 && i.height() > 0 && i.pixels().any(|p| p[3] > 0));
        checks.push(Check {
            name: "Asset logo_long_no_bkg.png".into(),
            ok: logo_ok,
            detail: logo_img.as_ref().map(|i| format!("{}x{} ({} B)", i.width(), i.height(), LOGO_PNG.len())).unwrap_or_else(|| "decode failed".into()),
        });

        // Thumbnail decode + resize benchmark check.
        let thumb_check = {
            let ts = Instant::now();
            let mut synth = RgbaImage::new(640, 360);
            for (x, y, p) in synth.enumerate_pixels_mut() {
                *p = Rgba([(x % 256) as u8, (y % 256) as u8, 128, 255]);
            }
            let resized = image::imageops::resize(&synth, 320, 180, image::imageops::FilterType::Triangle);
            let ok = resized.width() == 320 && resized.height() == 180;
            Check {
                name: "Thumbnail resize pipeline".into(),
                ok,
                detail: format!("640x360 -> 320x180 ({} ms)", ts.elapsed().as_millis()),
            }
        };
        checks.push(thumb_check);

        // Theme contrast check (TEXT vs dark panel).
        let text_lum = rel_lum(theme::TEXT);
        let bg_lum = rel_lum(theme::surface(1.0));
        let contrast = (text_lum.max(bg_lum) + 0.05) / (text_lum.min(bg_lum) + 0.05);
        checks.push(Check {
            name: "Theme contrast (TEXT/SURFACE)".into(),
            ok: contrast >= 7.0,
            detail: format!("{contrast:.1}:1 (AAA >= 7.0)"),
        });

        // Data dir + instances.json + modmeta check.
        let inst_file = dir_clone.join("instances.json");
        let inst_list = leather_core::load_instances(&dir_clone).instances;
        checks.push(Check {
            name: "Data dir & instances.json".into(),
            ok: inst_file.exists(),
            detail: format!("{} instance(s) found", inst_list.len()),
        });

        // Sample modmeta scan on the first instance that has a mods/ folder.
        let modmeta_check = {
            let ts = Instant::now();
            let mut scanned = 0usize;
            let mut icons_found = 0usize;
            for inst in &inst_list {
                let mdir = dir_clone.join("instances").join(&inst.id).join("mods");
                if let Ok(rd) = std::fs::read_dir(&mdir) {
                    let jars: Vec<String> = rd
                        .flatten()
                        .filter_map(|e| {
                            let n = e.file_name().to_string_lossy().into_owned();
                            (n.ends_with(".jar") || n.ends_with(".jar.disabled")).then_some(n)
                        })
                        .collect();
                    if !jars.is_empty() {
                        let res = leather_core::modmeta::read_all(&mdir, &jars);
                        scanned = res.len();
                        icons_found = res.iter().filter(|(_, m)| m.icon.is_some()).count();
                        break;
                    }
                }
            }
            Check {
                name: "Mod jar metadata parser".into(),
                ok: true,
                detail: format!("{scanned} jars, {icons_found} icons ({} ms)", ts.elapsed().as_millis()),
            }
        };
        checks.push(modmeta_check);

        // Renderer backend info.
        let backend = std::env::var("ICED_BACKEND").unwrap_or_else(|_| "wgpu (default)".into());
        checks.push(Check {
            name: "Renderer backend".into(),
            ok: true,
            detail: backend,
        });

        checks.push(versions_check);
        checks.push(modrinth_check);

        let passed = checks.iter().filter(|c| c.ok).count();
        let total = checks.len();
        let elapsed_ms = t0.elapsed().as_millis();

        let canvas = render_sheet(&checks, icon_img.as_ref(), logo_img.as_ref(), passed, total, elapsed_ms);
        let mut png_bytes = Vec::new();
        {
            let mut cursor = std::io::Cursor::new(&mut png_bytes);
            canvas.write_to(&mut cursor, image::ImageFormat::Png).map_err(|e| e.to_string())?;
        }

        let logs_dir = dir_clone.join("logs");
        let _ = std::fs::create_dir_all(&logs_dir);
        let out_path = logs_dir.join("asset-diagnostics.png");
        let _ = std::fs::write(&out_path, &png_bytes);

        Ok(Report { passed, total, elapsed_ms, path: out_path, png_bytes, checks })
    })
    .await
    .map_err(|e| e.to_string())?
}

fn rel_lum(c: iced::Color) -> f32 {
    0.2126 * c.r + 0.7152 * c.g + 0.0722 * c.b
}

fn to_rgba(c: iced::Color) -> Rgba<u8> {
    Rgba([(c.r * 255.0) as u8, (c.g * 255.0) as u8, (c.b * 255.0) as u8, (c.a * 255.0) as u8])
}

fn render_sheet(
    checks: &[Check],
    icon_img: Option<&RgbaImage>,
    logo_img: Option<&RgbaImage>,
    passed: usize,
    total: usize,
    elapsed_ms: u128,
) -> RgbaImage {
    let (w, h) = (1400u32, 860u32);
    let mut img = RgbaImage::from_pixel(w, h, Rgba([11, 11, 13, 255]));

    let card_bg = Rgba([20, 20, 24, 255]);
    let border = Rgba([42, 42, 48, 255]);
    let text_col = Rgba([244, 244, 246, 255]);
    let muted = Rgba([154, 154, 160, 255]);
    let brand = to_rgba(theme::brand());
    let green = Rgba([34, 197, 94, 255]);
    let red = Rgba([239, 68, 68, 255]);

    // Header bar
    fill_rect(&mut img, 0, 0, w, 84, Rgba([16, 16, 20, 255]));
    fill_rect(&mut img, 0, 83, w, 1, border);
    draw_text(&mut img, 32, 22, "LEATHER CLIENT - ASSET & DIAGNOSTICS SHEET", 3, text_col);
    let sub = format!("VERSION {}  |  {} / {} CHECKS PASSED  |  {} MS", env!("CARGO_PKG_VERSION"), passed, total, elapsed_ms);
    draw_text(&mut img, 32, 54, &sub, 2, muted);

    let badge_col = if passed == total { green } else { red };
    let badge_txt = if passed == total { "ALL PASS" } else { "ISSUES FOUND" };
    fill_rect(&mut img, w - 210, 22, 178, 40, badge_col);
    draw_text(&mut img, w - 190, 35, badge_txt, 2, Rgba([12, 12, 14, 255]));

    // Left column: Embedded Raster Assets + Theme Palette
    draw_card(&mut img, 32, 108, 560, 340, card_bg, border);
    draw_text(&mut img, 52, 126, "EMBEDDED RASTER ASSETS (CHECKERBOARD)", 2, muted);

    // Checkerboard box for icon.png (160x160)
    draw_checker(&mut img, 52, 162, 160, 160, 10);
    if let Some(ic) = icon_img {
        let scaled = image::imageops::resize(ic, 140, 140, image::imageops::FilterType::Lanczos3);
        blit_alpha(&mut img, &scaled, 62, 172);
    }
    draw_text(&mut img, 52, 332, "icon.png (140x140)", 2, text_col);

    // Checkerboard box for logo_long_no_bkg.png (320x160)
    draw_checker(&mut img, 236, 162, 332, 160, 10);
    if let Some(lg) = logo_img {
        let scale = (312.0 / lg.width().max(1) as f32).min(140.0 / lg.height().max(1) as f32).min(1.0);
        let dw = (lg.width() as f32 * scale).round().max(1.0) as u32;
        let dh = (lg.height() as f32 * scale).round().max(1.0) as u32;
        let scaled = image::imageops::resize(lg, dw, dh, image::imageops::FilterType::Lanczos3);
        blit_alpha(&mut img, &scaled, 236 + (332 - dw) / 2, 162 + (160 - dh) / 2);
    }
    draw_text(&mut img, 236, 332, "logo_long_no_bkg.png", 2, text_col);

    // SVG count summary
    draw_text(&mut img, 52, 384, &format!("EMBEDDED SVG ICONS: {} FILES VERIFIED", ALL_ICONS.len()), 2, green);
    draw_text(&mut img, 52, 410, "LIVE VECTOR GRID RENDERED IN DEV TAB BELOW", 2, muted);

    // Theme Swatches card
    draw_card(&mut img, 32, 468, 560, 360, card_bg, border);
    draw_text(&mut img, 52, 486, "THEME PALETTE & CONTRAST", 2, muted);
    let swatches = [
        ("BRAND", brand),
        ("TEXT", to_rgba(theme::TEXT)),
        ("TEXT_MUTED", to_rgba(theme::TEXT_MUTED)),
        ("GREEN", to_rgba(theme::GREEN)),
        ("RED_SOFT", to_rgba(theme::RED_SOFT)),
        ("SURFACE", to_rgba(theme::surface(1.0))),
    ];
    for (i, (label, col)) in swatches.iter().enumerate() {
        let row = (i / 2) as u32;
        let col_idx = (i % 2) as u32;
        let sx = 52 + col_idx * 265;
        let sy = 524 + row * 94;
        fill_rect(&mut img, sx, sy, 64, 64, *col);
        stroke_rect(&mut img, sx, sy, 64, 64, border);
        draw_text(&mut img, sx + 78, sy + 12, label, 2, text_col);
        let hex = format!("#{:02X}{:02X}{:02X}", col[0], col[1], col[2]);
        draw_text(&mut img, sx + 78, sy + 38, &hex, 2, muted);
    }

    // Right column: Self-Test Results
    draw_card(&mut img, 616, 108, 752, 720, card_bg, border);
    draw_text(&mut img, 640, 126, "DIAGNOSTIC CHECKLIST", 2, muted);

    for (i, c) in checks.iter().enumerate() {
        let ry = 166 + (i as u32) * 62;
        if ry + 52 > 812 {
            break;
        }
        fill_rect(&mut img, 636, ry, 712, 52, Rgba([28, 28, 34, 255]));
        stroke_rect(&mut img, 636, ry, 712, 52, border);
        let pill = if c.ok { green } else { red };
        fill_rect(&mut img, 648, ry + 12, 68, 28, pill);
        draw_text(&mut img, 658, ry + 19, if c.ok { "PASS" } else { "FAIL" }, 2, Rgba([12, 12, 14, 255]));
        draw_text(&mut img, 732, ry + 10, &c.name.to_uppercase(), 2, text_col);
        draw_text(&mut img, 732, ry + 30, &c.detail, 2, muted);
    }

    img
}

fn fill_rect(img: &mut RgbaImage, x: u32, y: u32, w: u32, h: u32, c: Rgba<u8>) {
    let max_x = (x + w).min(img.width());
    let max_y = (y + h).min(img.height());
    for py in y..max_y {
        for px in x..max_x {
            img.put_pixel(px, py, c);
        }
    }
}

fn stroke_rect(img: &mut RgbaImage, x: u32, y: u32, w: u32, h: u32, c: Rgba<u8>) {
    if w == 0 || h == 0 { return; }
    fill_rect(img, x, y, w, 1, c);
    fill_rect(img, x, y + h - 1, w, 1, c);
    fill_rect(img, x, y, 1, h, c);
    fill_rect(img, x + w - 1, y, 1, h, c);
}

fn draw_card(img: &mut RgbaImage, x: u32, y: u32, w: u32, h: u32, bg: Rgba<u8>, border: Rgba<u8>) {
    fill_rect(img, x, y, w, h, bg);
    stroke_rect(img, x, y, w, h, border);
}

fn draw_checker(img: &mut RgbaImage, x: u32, y: u32, w: u32, h: u32, cell: u32) {
    let a = Rgba([34, 34, 40, 255]);
    let b = Rgba([46, 46, 54, 255]);
    for py in 0..h {
        for px in 0..w {
            let c = if ((px / cell) + (py / cell)) % 2 == 0 { a } else { b };
            if x + px < img.width() && y + py < img.height() {
                img.put_pixel(x + px, y + py, c);
            }
        }
    }
}

fn blit_alpha(dst: &mut RgbaImage, src: &RgbaImage, ox: u32, oy: u32) {
    for (x, y, sp) in src.enumerate_pixels() {
        let dx = ox + x;
        let dy = oy + y;
        if dx >= dst.width() || dy >= dst.height() || sp[3] == 0 {
            continue;
        }
        let dp = *dst.get_pixel(dx, dy);
        let a = sp[3] as f32 / 255.0;
        let inv = 1.0 - a;
        let blend = |s: u8, d: u8| (s as f32 * a + d as f32 * inv).round() as u8;
        dst.put_pixel(dx, dy, Rgba([blend(sp[0], dp[0]), blend(sp[1], dp[1]), blend(sp[2], dp[2]), 255]));
    }
}

/// Tiny 5x7 uppercase bitmap font (zero external font crate needed).
fn draw_text(img: &mut RgbaImage, mut x: u32, y: u32, s: &str, scale: u32, col: Rgba<u8>) {
    for ch in s.chars() {
        let rows = glyph(ch.to_ascii_uppercase());
        for (ry, bits) in rows.iter().enumerate() {
            for rx in 0..5u32 {
                if (bits >> (4 - rx)) & 1 == 1 {
                    fill_rect(img, x + rx * scale, y + (ry as u32) * scale, scale, scale, col);
                }
            }
        }
        x += 6 * scale;
        if x + 6 * scale >= img.width() {
            break;
        }
    }
}

fn glyph(c: char) -> [u8; 7] {
    match c {
        'A' => [0x0E, 0x11, 0x11, 0x1F, 0x11, 0x11, 0x11],
        'B' => [0x1E, 0x11, 0x11, 0x1E, 0x11, 0x11, 0x1E],
        'C' => [0x0E, 0x11, 0x10, 0x10, 0x10, 0x11, 0x0E],
        'D' => [0x1C, 0x12, 0x11, 0x11, 0x11, 0x12, 0x1C],
        'E' => [0x1F, 0x10, 0x10, 0x1E, 0x10, 0x10, 0x1F],
        'F' => [0x1F, 0x10, 0x10, 0x1E, 0x10, 0x10, 0x10],
        'G' => [0x0E, 0x11, 0x10, 0x17, 0x11, 0x11, 0x0F],
        'H' => [0x11, 0x11, 0x11, 0x1F, 0x11, 0x11, 0x11],
        'I' => [0x0E, 0x04, 0x04, 0x04, 0x04, 0x04, 0x0E],
        'J' => [0x07, 0x02, 0x02, 0x02, 0x12, 0x12, 0x0C],
        'K' => [0x11, 0x12, 0x14, 0x18, 0x14, 0x12, 0x11],
        'L' => [0x10, 0x10, 0x10, 0x10, 0x10, 0x10, 0x1F],
        'M' => [0x11, 0x1B, 0x15, 0x15, 0x11, 0x11, 0x11],
        'N' => [0x11, 0x19, 0x15, 0x13, 0x11, 0x11, 0x11],
        'O' => [0x0E, 0x11, 0x11, 0x11, 0x11, 0x11, 0x0E],
        'P' => [0x1E, 0x11, 0x11, 0x1E, 0x10, 0x10, 0x10],
        'Q' => [0x0E, 0x11, 0x11, 0x11, 0x15, 0x12, 0x0D],
        'R' => [0x1E, 0x11, 0x11, 0x1E, 0x14, 0x12, 0x11],
        'S' => [0x0F, 0x10, 0x10, 0x0E, 0x01, 0x01, 0x1E],
        'T' => [0x1F, 0x04, 0x04, 0x04, 0x04, 0x04, 0x04],
        'U' => [0x11, 0x11, 0x11, 0x11, 0x11, 0x11, 0x0E],
        'V' => [0x11, 0x11, 0x11, 0x11, 0x11, 0x0A, 0x04],
        'W' => [0x11, 0x11, 0x11, 0x15, 0x15, 0x1B, 0x11],
        'X' => [0x11, 0x11, 0x0A, 0x04, 0x0A, 0x11, 0x11],
        'Y' => [0x11, 0x11, 0x0A, 0x04, 0x04, 0x04, 0x04],
        'Z' => [0x1F, 0x01, 0x02, 0x04, 0x08, 0x10, 0x1F],
        '0' => [0x0E, 0x11, 0x13, 0x15, 0x19, 0x11, 0x0E],
        '1' => [0x04, 0x0C, 0x04, 0x04, 0x04, 0x04, 0x0E],
        '2' => [0x0E, 0x11, 0x01, 0x06, 0x08, 0x10, 0x1F],
        '3' => [0x1E, 0x01, 0x01, 0x0E, 0x01, 0x01, 0x1E],
        '4' => [0x02, 0x06, 0x0A, 0x12, 0x1F, 0x02, 0x02],
        '5' => [0x1F, 0x10, 0x1E, 0x01, 0x01, 0x11, 0x0E],
        '6' => [0x0E, 0x10, 0x10, 0x1E, 0x11, 0x11, 0x0E],
        '7' => [0x1F, 0x01, 0x02, 0x04, 0x08, 0x08, 0x08],
        '8' => [0x0E, 0x11, 0x11, 0x0E, 0x11, 0x11, 0x0E],
        '9' => [0x0E, 0x11, 0x11, 0x0F, 0x01, 0x01, 0x0E],
        '.' => [0x00, 0x00, 0x00, 0x00, 0x00, 0x0C, 0x0C],
        ',' => [0x00, 0x00, 0x00, 0x00, 0x04, 0x04, 0x08],
        ':' => [0x00, 0x0C, 0x0C, 0x00, 0x0C, 0x0C, 0x00],
        '-' => [0x00, 0x00, 0x00, 0x1F, 0x00, 0x00, 0x00],
        '_' => [0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x1F],
        '/' => [0x01, 0x02, 0x02, 0x04, 0x08, 0x08, 0x10],
        '|' => [0x04, 0x04, 0x04, 0x04, 0x04, 0x04, 0x04],
        '(' => [0x02, 0x04, 0x08, 0x08, 0x08, 0x04, 0x02],
        ')' => [0x08, 0x04, 0x02, 0x02, 0x02, 0x04, 0x08],
        '#' => [0x0A, 0x0A, 0x1F, 0x0A, 0x1F, 0x0A, 0x0A],
        '&' => [0x0C, 0x12, 0x14, 0x08, 0x15, 0x12, 0x0D],
        '>' => [0x10, 0x08, 0x04, 0x02, 0x04, 0x08, 0x10],
        '=' => [0x00, 0x00, 0x1F, 0x00, 0x1F, 0x00, 0x00],
        '+' => [0x00, 0x04, 0x04, 0x1F, 0x04, 0x04, 0x00],
        '%' => [0x19, 0x19, 0x02, 0x04, 0x08, 0x13, 0x13],
        _ => [0x00; 7],
    }
}

#[allow(dead_code)]
fn _unused(_: &Path) {}

/// Stitches live-captured `iced::window::Screenshot` frames into 4 high-resolution grouped PNG
/// sheets under `<launcher_dir>/logs/ui-snapshots/`, and writes a deterministic `manifest.json`
/// with exact `{ id, label, x, y, w, h }` sector coordinates for automated cross-version / OS pixel diffing.
pub fn stitch_grouped_sheets(
    shots: Vec<(&'static str, &'static str, &'static str, Vec<u8>, u32, u32)>,
    launcher_dir: &Path,
) -> Result<(PathBuf, Vec<(String, Vec<u8>, PathBuf, usize)>), String> {
    if shots.is_empty() {
        return Err("No screenshots captured".into());
    }
    let out_dir = launcher_dir.join("logs").join("ui-snapshots");
    std::fs::create_dir_all(&out_dir).map_err(|e| e.to_string())?;

    let groups: &[(&str, &str, &str)] = &[
        ("popups", "01-popups-and-modals.png", "POPUPS, MODALS & OVERLAYS"),
        ("settings", "02-settings.png", "SETTINGS SUB-TABS"),
        ("main", "03-main-and-config.png", "MAIN PAGES & GAME CONFIG"),
        ("network", "04-network-and-news.png", "LEATHER NETWORK & NEWS"),
        ("manager", "05-instance-manager.png", "INSTANCE MANAGER"),
    ];

    let mut out = Vec::new();
    let mut manifest_sheets = Vec::new();
    for (key, filename, title) in groups {
        let items: Vec<(&'static str, &'static str, Vec<u8>, u32, u32)> = shots
            .iter()
            .filter(|(g, _, _, _, _, _)| g == key)
            .map(|(_, id, name, rgba, w, h)| (*id, *name, rgba.clone(), *w, *h))
            .collect();
        if items.is_empty() {
            continue;
        }
        let count = items.len();
        let cols = if count > 8 { 3u32 } else { 2u32 };
        let (png_bytes, canvas_w, canvas_h, tiles_json) = render_group_sheet(title, items, cols)?;
        let path = out_dir.join(filename);
        std::fs::write(&path, &png_bytes).map_err(|e| e.to_string())?;
        manifest_sheets.push(serde_json::json!({
            "file": filename,
            "group": key,
            "title": title,
            "width": canvas_w,
            "height": canvas_h,
            "tiles": tiles_json,
        }));
        out.push(((*title).to_string(), png_bytes, path, count));
    }

    let manifest = serde_json::json!({
        "schema": 1,
        "os": std::env::consts::OS,
        "arch": std::env::consts::ARCH,
        "version": env!("CARGO_PKG_VERSION"),
        "tile_size": [900, 540],
        "sheets": manifest_sheets,
    });
    let manifest_bytes = serde_json::to_vec_pretty(&manifest).map_err(|e| e.to_string())?;
    std::fs::write(out_dir.join("manifest.json"), manifest_bytes).map_err(|e| e.to_string())?;

    Ok((out_dir, out))
}

fn render_group_sheet(
    title: &str,
    shots: Vec<(&'static str, &'static str, Vec<u8>, u32, u32)>,
    cols: u32,
) -> Result<(Vec<u8>, u32, u32, Vec<serde_json::Value>), String> {
    let rows = ((shots.len() as u32) + cols - 1) / cols;
    let tile_w = 900u32;
    let tile_h = 540u32;
    let label_h = 34u32;
    let pad = 24u32;
    let gap = 18u32;
    let header_h = 76u32;

    let canvas_w = pad * 2 + cols * tile_w + (cols - 1) * gap;
    let canvas_h = header_h + pad + rows * (tile_h + label_h) + (rows - 1) * gap + pad;

    let mut img = RgbaImage::from_pixel(canvas_w, canvas_h, Rgba([11, 11, 13, 255]));
    let card_bg = Rgba([20, 20, 24, 255]);
    let border = Rgba([44, 44, 52, 255]);
    let text_col = Rgba([244, 244, 246, 255]);
    let muted = Rgba([154, 154, 160, 255]);

    fill_rect(&mut img, 0, 0, canvas_w, header_h, Rgba([16, 16, 20, 255]));
    fill_rect(&mut img, 0, header_h - 1, canvas_w, 1, border);
    draw_text(&mut img, pad, 18, &format!("LEATHER CLIENT - {title}"), 3, text_col);
    draw_text(
        &mut img,
        pad,
        48,
        &format!("VERSION {}  |  {} STATES  |  {}X{} PER TILE", env!("CARGO_PKG_VERSION"), shots.len(), tile_w, tile_h),
        2,
        muted,
    );

    let mut tiles_json = Vec::with_capacity(shots.len());
    for (idx, (id, name, rgba, sw, sh)) in shots.into_iter().enumerate() {
        let c = (idx as u32) % cols;
        let r = (idx as u32) / cols;
        let tx = pad + c * (tile_w + gap);
        let ty = header_h + pad + r * (tile_h + label_h + gap);

        draw_card(&mut img, tx, ty, tile_w, tile_h + label_h, card_bg, border);
        draw_text(&mut img, tx + 12, ty + 10, &format!("{}. {}", idx + 1, name), 2, text_col);

        let mut ox = tx + 4;
        let mut oy = ty + label_h + 4;
        let mut dw = tile_w - 8;
        let mut dh = tile_h - 8;
        if let Some(src) = RgbaImage::from_raw(sw, sh, rgba) {
            let inner_w = tile_w - 8;
            let inner_h = tile_h - 8;
            let scale = (inner_w as f32 / sw.max(1) as f32).min(inner_h as f32 / sh.max(1) as f32);
            dw = ((sw as f32 * scale).round() as u32).clamp(1, inner_w);
            dh = ((sh as f32 * scale).round() as u32).clamp(1, inner_h);
            let resized = image::imageops::resize(&src, dw, dh, image::imageops::FilterType::Triangle);
            ox = tx + 4 + (inner_w - dw) / 2;
            oy = ty + label_h + 4 + (inner_h - dh) / 2;
            blit_alpha(&mut img, &resized, ox, oy);
        }
        tiles_json.push(serde_json::json!({
            "id": id,
            "label": name,
            "x": ox,
            "y": oy,
            "w": dw,
            "h": dh,
            "src_w": sw,
            "src_h": sh,
        }));
    }

    let mut png_bytes = Vec::new();
    {
        let mut cursor = std::io::Cursor::new(&mut png_bytes);
        img.write_to(&mut cursor, image::ImageFormat::Png).map_err(|e| e.to_string())?;
    }
    Ok((png_bytes, canvas_w, canvas_h, tiles_json))
}
