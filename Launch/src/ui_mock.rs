//! Deterministic mock data injected strictly during dev-only UI Visual Snapshot Atlas capture
//! (`CaptureUiSheet`), then completely restored afterwards. Zero disk writes, zero network calls,
//! and zero bytes compiled into non-dev builds.

use std::collections::HashMap;
use iced::widget::image;
use leather_core::modrinth::Hit;
use leather_core::{Account, Instance, ModInfo, ScreenshotInfo, VersionListEntry};

use crate::{config, manager, mods, network, network_more, new_instance, news, screenshots, settings, shop, Launcher, Tab};

pub struct MockSnapshot {
    tab: Tab,
    settings_tab: settings::SubTab,
    instances: Vec<Instance>,
    selected: Option<String>,
    accounts: Vec<Account>,
    active_account: Option<String>,
    selected_account: Option<String>,
    account_avatars: HashMap<String, image::Handle>,
    username: Option<String>,
    log_text: String,
    log_path: String,
    news: news::Status,
    mods: mods::State,
    shots: screenshots::State,
    config: config::State,
    net: network::State,
    versions_cache: Vec<VersionListEntry>,
}

fn mix(a: [f32; 3], b: [f32; 3], t: f32) -> [f32; 3] {
    [a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t, a[2] + (b[2] - a[2]) * t]
}

fn star_points(cx: f32, cy: f32, outer: f32, inner: f32) -> Vec<(f32, f32)> {
    (0..10)
        .map(|i| {
            let r = if i % 2 == 0 { outer } else { inner };
            let a = -std::f32::consts::FRAC_PI_2 + i as f32 * std::f32::consts::PI / 5.0;
            (cx + a.cos() * r, cy + a.sin() * r)
        })
        .collect()
}

fn inside_poly(px: f32, py: f32, pts: &[(f32, f32)]) -> bool {
    let mut hit = false;
    let mut j = pts.len() - 1;
    for i in 0..pts.len() {
        let (xi, yi) = pts[i];
        let (xj, yj) = pts[j];
        if (yi > py) != (yj > py) && px < (xj - xi) * (py - yi) / (yj - yi) + xi {
            hit = !hit;
        }
        j = i;
    }
    hit
}

/// A round medal icon (ring, tinted well, star) drawn procedurally for mock badge tiles.
/// Dev-only preview data; the live locker uses the server's composited badge art.
pub fn mock_badge_icon(c1: [u8; 3], c2: [u8; 3]) -> image::Handle {
    const S: u32 = 192;
    let mut px = vec![0u8; (S * S * 4) as usize];
    let c = S as f32 / 2.0;
    let rgb = [c1[0] as f32 / 255.0, c1[1] as f32 / 255.0, c1[2] as f32 / 255.0];
    let rgb2 = [c2[0] as f32 / 255.0, c2[1] as f32 / 255.0, c2[2] as f32 / 255.0];
    let rim = S as f32 * 0.42;
    let band = S as f32 * 0.085;
    let star = star_points(c, c, S as f32 * 0.21, S as f32 * 0.09);
    for y in 0..S {
        for x in 0..S {
            let dx = x as f32 + 0.5 - c;
            let dy = y as f32 + 0.5 - c;
            let d = (dx * dx + dy * dy).sqrt();
            if d > rim {
                continue;
            }
            let mut col = mix(rgb, rgb2, (dy / rim).mul_add(0.5, 0.5));
            let mut a = 1.0;
            if d < rim - band {
                col = mix(col, [0.0, 0.0, 0.0], 0.35);
            }
            if inside_poly(x as f32, y as f32, &star) {
                col = mix(col, [1.0, 1.0, 1.0], 0.85);
                a = 1.0;
            }
            let i = ((y * S + x) * 4) as usize;
            px[i] = (col[0] * 255.0) as u8;
            px[i + 1] = (col[1] * 255.0) as u8;
            px[i + 2] = (col[2] * 255.0) as u8;
            px[i + 3] = (a * 255.0) as u8;
        }
    }
    let out = ::image::imageops::resize(&::image::RgbaImage::from_raw(S, S, px).unwrap(), 64, 64, ::image::imageops::FilterType::Lanczos3);
    image::Handle::from_rgba(64, 64, out.into_raw())
}

/// A 160x256 cape (trapezoid, collar band, shaded folds) drawn procedurally for mock tiles.
pub fn mock_cape_art(c1: [u8; 3], c2: [u8; 3]) -> image::Handle {
    const W: u32 = 480;
    const H: u32 = 768;
    let mut px = vec![0u8; (W * H * 4) as usize];
    let top = [c1[0] as f32 / 255.0, c1[1] as f32 / 255.0, c1[2] as f32 / 255.0];
    let deep = [c2[0] as f32 / 255.0, c2[1] as f32 / 255.0, c2[2] as f32 / 255.0];
    for y in 0..H {
        let v = (y as f32 + 0.5) / H as f32;
        if !(0.045..=0.955).contains(&v) {
            continue;
        }
        let t = (v - 0.045) / 0.91;
        // Narrow at the shoulders, flaring to the hem like the in-game cape texture.
        let mut half = 0.155 + 0.145 * t;
        if t < 0.07 {
            half *= 0.72 + 0.28 * (t / 0.07);
        }
        let cx = W as f32 / 2.0;
        let hw = half * W as f32;
        for x in 0..W {
            let du = (x as f32 + 0.5 - cx).abs();
            if du > hw {
                continue;
            }
            let edge = du / hw;
            let mut col = mix(top, deep, (t * 0.9).min(1.0));
            col = mix(col, [0.0, 0.0, 0.0], 0.10 * edge * edge);
            if t < 0.055 {
                col = mix(col, [0.0, 0.0, 0.0], 0.45); // collar
            } else if t > 0.16 && t < 0.92 && edge < 0.12 {
                col = mix(col, [1.0, 1.0, 1.0], 0.08); // centre fold highlight
            }
            if edge > 0.985 || t < 0.008 || t > 0.992 {
                col = mix(col, [0.0, 0.0, 0.0], 0.35);
            }
            let i = ((y * W + x) * 4) as usize;
            px[i] = (col[0] * 255.0) as u8;
            px[i + 1] = (col[1] * 255.0) as u8;
            px[i + 2] = (col[2] * 255.0) as u8;
            px[i + 3] = 255;
        }
    }
    let out = ::image::imageops::resize(&::image::RgbaImage::from_raw(W, H, px).unwrap(), 160, 256, ::image::imageops::FilterType::Lanczos3);
    image::Handle::from_rgba(160, 256, out.into_raw())
}

/// Pure in-memory deterministic gradient swatch (100% identical on Linux & Windows).
pub fn swatch(w: u32, h: u32, c1: [u8; 3], c2: [u8; 3]) -> image::Handle {
    let mut px = Vec::with_capacity((w * h * 4) as usize);
    let wf = (w.max(1) - 1).max(1) as f32;
    let hf = (h.max(1) - 1).max(1) as f32;
    for y in 0..h {
        let ty = y as f32 / hf;
        for x in 0..w {
            let tx = x as f32 / wf;
            let t = (tx * 0.65 + ty * 0.35).clamp(0.0, 1.0);
            let r = (c1[0] as f32 + (c2[0] as f32 - c1[0] as f32) * t) as u8;
            let g = (c1[1] as f32 + (c2[1] as f32 - c1[1] as f32) * t) as u8;
            let b = (c1[2] as f32 + (c2[2] as f32 - c1[2] as f32) * t) as u8;
            px.extend_from_slice(&[r, g, b, 255]);
        }
    }
    image::Handle::from_rgba(w, h, px)
}

pub fn mock_versions() -> Vec<VersionListEntry> {
    vec![
        VersionListEntry { id: "1.21.11".into(), version_type: "release".into(), release_time: "2026-10-15T12:00:00Z".into() },
        VersionListEntry { id: "1.21.4".into(), version_type: "release".into(), release_time: "2025-12-03T12:00:00Z".into() },
        VersionListEntry { id: "1.21.1".into(), version_type: "release".into(), release_time: "2024-08-08T12:00:00Z".into() },
        VersionListEntry { id: "1.20.4".into(), version_type: "release".into(), release_time: "2023-12-07T12:00:00Z".into() },
        VersionListEntry { id: "1.19.2".into(), version_type: "release".into(), release_time: "2022-08-05T12:00:00Z".into() },
        VersionListEntry { id: "26w14a".into(), version_type: "snapshot".into(), release_time: "2026-04-01T12:00:00Z".into() },
    ]
}

pub fn mock_modrinth_hits() -> Vec<Hit> {
    vec![
        Hit {
            project_id: "sodium".into(),
            title: "Sodium".into(),
            description: "The fastest and most compatible rendering optimization mod for Minecraft.".into(),
            icon_url: Some("mock://sodium".into()),
        },
        Hit {
            project_id: "iris".into(),
            title: "Iris Shaders".into(),
            description: "A modern shader mod for Minecraft intended to be compatible with existing OptiFine shader packs.".into(),
            icon_url: Some("mock://iris".into()),
        },
        Hit {
            project_id: "lithium".into(),
            title: "Lithium".into(),
            description: "No-compromises game logic optimization mod for Minecraft servers and clients.".into(),
            icon_url: Some("mock://lithium".into()),
        },
        Hit {
            project_id: "ferritecore".into(),
            title: "FerriteCore".into(),
            description: "Memory usage optimizations for modern Minecraft versions.".into(),
            icon_url: Some("mock://ferrite".into()),
        },
        Hit {
            project_id: "modmenu".into(),
            title: "Mod Menu".into(),
            description: "Adds a mod menu to view the list of mods you have installed.".into(),
            icon_url: Some("mock://modmenu".into()),
        },
    ]
}

fn mock_files_mods() -> manager::Files {
    let mut f = manager::Files::default();
    let specs = [
        ("fabric-api-0.115.0+1.21.11.jar", "Fabric API", "0.115.0", true, [215, 165, 85], [140, 95, 45]),
        ("ferritecore-7.1.0-fabric.jar", "FerriteCore", "7.1.0", true, [180, 70, 70], [90, 35, 45]),
        ("iris-fabric-1.8.8+mc1.21.11.jar", "Iris Shaders", "1.8.8", true, [95, 130, 235], [150, 75, 220]),
        ("leather-companion-2.8.jar", "Leather Companion", "2.8", true, [229, 160, 77], [130, 75, 28]),
        ("lithium-fabric-0.14.7.jar", "Lithium", "0.14.7", true, [80, 195, 140], [35, 110, 95]),
        ("sodium-fabric-0.6.5.jar", "Sodium", "0.6.5", false, [60, 185, 215], [35, 95, 145]),
    ];
    for (file, name, ver, enabled, c1, c2) in specs {
        let filename = if enabled { file.to_string() } else { format!("{file}.disabled") };
        f.installed.push(ModInfo {
            name: name.into(),
            filename,
            size: 1_240_000,
            enabled,
        });
        f.meta.insert(
            file.to_string(),
            manager::FileMeta {
                name: Some(name.into()),
                version: Some(ver.into()),
                icon: Some(swatch(32, 32, c1, c2)),
            },
        );
    }
    f.selected = Some("leather-companion-2.8.jar".into());
    f.results = mock_modrinth_hits();
    f.icons.insert("mock://sodium".into(), swatch(36, 36, [60, 185, 215], [35, 95, 145]));
    f.icons.insert("mock://iris".into(), swatch(36, 36, [95, 130, 235], [150, 75, 220]));
    f.icons.insert("mock://lithium".into(), swatch(36, 36, [80, 195, 140], [35, 110, 95]));
    f.icons.insert("mock://ferrite".into(), swatch(36, 36, [180, 70, 70], [90, 35, 45]));
    f.icons.insert("mock://modmenu".into(), swatch(36, 36, [225, 175, 70], [160, 95, 35]));
    f
}

fn mock_files_packs() -> manager::Files {
    let mut f = manager::Files::default();
    for (name, enabled) in [
        ("Faithful_32x_1.21.zip", true),
        ("FreshAnimations_v1.9.2.zip", true),
        ("LowFire_Minimal_HUD.zip", true),
        ("Classic_Retro_Sounds.zip", false),
    ] {
        f.installed.push(ModInfo {
            name: name.into(),
            filename: if enabled { name.into() } else { format!("{name}.disabled") },
            size: 4_850_000,
            enabled,
        });
    }
    f
}

fn mock_files_shaders() -> manager::Files {
    let mut f = manager::Files::default();
    for (name, enabled) in [
        ("ComplementaryUnbound_r5.4.zip", true),
        ("BSL_v8.4.01.zip", true),
        ("MakeUp-UltraFast-9.1a.zip", false),
    ] {
        f.installed.push(ModInfo {
            name: name.into(),
            filename: if enabled { name.into() } else { format!("{name}.disabled") },
            size: 2_120_000,
            enabled,
        });
    }
    f
}

pub fn populate_mock_new_instance(ni: &mut new_instance::State) {
    ni.versions = mock_versions();
    ni.selected_version = "1.21.11".into();
    ni.loader = "fabric".into();
    ni.pack_query = "performance".into();
    ni.pack_results = mock_modrinth_hits();
    ni.pack_icons.insert("mock://sodium".into(), swatch(36, 36, [60, 185, 215], [35, 95, 145]));
    ni.pack_icons.insert("mock://iris".into(), swatch(36, 36, [95, 130, 235], [150, 75, 220]));
    ni.pack_icons.insert("mock://lithium".into(), swatch(36, 36, [80, 195, 140], [35, 110, 95]));
    ni.pack_icons.insert("mock://ferrite".into(), swatch(36, 36, [180, 70, 70], [90, 35, 45]));
    ni.pack_icons.insert("mock://modmenu".into(), swatch(36, 36, [225, 175, 70], [160, 95, 35]));
}

pub fn populate_mock_manager(m: &mut manager::State) {
    m.logs = vec![
        "[12:00:00] [main/INFO]: Loading Minecraft 1.21.11 with Leather Client (Fabric Loader 0.16.10)".into(),
        "[12:00:01] [main/INFO]: Loading 6 mods: fabric-api, ferritecore, iris, leather-companion, lithium, sodium".into(),
        "[12:00:02] [Render thread/INFO]: Leather Companion v2.8 initialized (HUD + Cosmetics active)".into(),
        "[12:00:03] [Render thread/WARN]: Optional shader cache miss - rebuilding pipeline".into(),
        "[12:00:04] [Render thread/ERROR]: Sample error line for log color verification".into(),
        "[12:00:05] [Render thread/INFO]: Created: 2048x1024x4 minecraft:textures/atlas/blocks.png-atlas".into(),
    ];
    m.mods = mock_files_mods();
    m.packs = mock_files_packs();
    m.shaders = mock_files_shaders();
}

pub fn apply_mock_data(l: &mut Launcher) -> MockSnapshot {
    let snap = MockSnapshot {
        tab: l.tab,
        settings_tab: l.settings_tab,
        instances: std::mem::take(&mut l.instances),
        selected: l.selected.take(),
        accounts: std::mem::take(&mut l.accounts),
        active_account: l.active_account.take(),
        selected_account: l.selected_account.take(),
        account_avatars: std::mem::take(&mut l.account_avatars),
        username: l.username.take(),
        log_text: std::mem::take(&mut l.log_text),
        log_path: std::mem::take(&mut l.log_path),
        news: std::mem::take(&mut l.news),
        mods: std::mem::take(&mut l.mods),
        shots: std::mem::take(&mut l.shots),
        config: std::mem::take(&mut l.config),
        net: std::mem::take(&mut l.net),
        versions_cache: std::mem::take(&mut l.versions_cache),
    };

    l.instances = vec![
        Instance {
            id: "mock-leather-1.21.11".into(),
            name: "Leather Survival 1.21.11".into(),
            version: "1.21.11".into(),
            mod_loader: "leather".into(),
            created: "2026-08-10".into(),
            last_played: Some("2026-11-27T18:30:00Z".into()),
            sync_enabled: true,
            playtime_secs: 12_600,
        },
        Instance {
            id: "mock-fabric-1.21.4".into(),
            name: "Fabric Performance".into(),
            version: "1.21.4".into(),
            mod_loader: "fabric".into(),
            created: "2026-07-02".into(),
            last_played: Some("2026-11-20T14:15:00Z".into()),
            sync_enabled: true,
            playtime_secs: 4_200,
        },
        Instance {
            id: "mock-neoforge-1.21.1".into(),
            name: "Create Modpack".into(),
            version: "1.21.1".into(),
            mod_loader: "neoforge".into(),
            created: "2026-06-14".into(),
            last_played: Some("2026-10-12T09:00:00Z".into()),
            sync_enabled: false,
            playtime_secs: 900,
        },
        Instance {
            id: "mock-vanilla-1.20.4".into(),
            name: "Vanilla SMP".into(),
            version: "1.20.4".into(),
            mod_loader: "none".into(),
            created: "2026-03-22".into(),
            last_played: None,
            sync_enabled: false,
            playtime_secs: 0,
        },
    ];
    l.selected = Some("mock-leather-1.21.11".into());
    l.versions_cache = mock_versions();

    l.accounts = vec![
        Account {
            id: "acc-1".into(),
            username: "LeatherDev".into(),
            uuid: "00000000-0000-4000-8000-000000000001".into(),
            account_type: "msa".into(),
            access_token: None,
            refresh_token: None,
            needs_relogin: false,
        },
        Account {
            id: "acc-2".into(),
            username: "BuilderOffline".into(),
            uuid: "00000000-0000-4000-8000-000000000002".into(),
            account_type: "offline".into(),
            access_token: None,
            refresh_token: None,
            needs_relogin: false,
        },
        Account {
            id: "acc-3".into(),
            username: "ExpiredSession".into(),
            uuid: "00000000-0000-4000-8000-000000000003".into(),
            account_type: "msa".into(),
            access_token: None,
            refresh_token: None,
            needs_relogin: true,
        },
    ];
    l.active_account = Some("acc-1".into());
    l.selected_account = Some("acc-1".into());
    l.username = Some("LeatherDev".into());
    l.account_avatars.insert("acc-1".into(), swatch(32, 32, [229, 160, 77], [120, 68, 22]));
    l.account_avatars.insert("acc-2".into(), swatch(32, 32, [90, 155, 220], [45, 75, 130]));
    l.account_avatars.insert("acc-3".into(), swatch(32, 32, [190, 85, 95], [95, 35, 45]));

    l.log_path = "LeatherClient/logs/launcher.log".into();
    l.log_text = [
        "[2026-11-28 12:00:00] [INFO] Leather Client 1.2.1 starting",
        "[2026-11-28 12:00:01] [INFO] Loaded 4 instances and 3 accounts",
        "[2026-11-28 12:00:02] [INFO] Renderer initialized (Noto Sans + Noto Sans Mono bundled)",
        "[2026-11-28 12:00:03] [WARN] Sample warning entry for log viewer verification",
        "[2026-11-28 12:00:04] [INFO] UI Visual Snapshot Atlas mock state active",
    ]
    .join("\n");

    l.news = news::Status::Loaded(vec![
        news::NewsItem {
            id: serde_json::json!(1),
            title: "Leather Client 1.2.1 - Rust Rewrite & Companion 2.8".into(),
            date: "2026-11-27".into(),
            body: "Faster native startup, **smooth scrolling**, bundled *Noto Sans Mono* log viewer, and the brand-new [UI Visual Diff Studio](https://leatherclient.net).".into(),
        },
        news::NewsItem {
            id: serde_json::json!(2),
            title: "Companion Mod 2.8 Security & Screenshots Update".into(),
            date: "2026-11-20".into(),
            body: "In-game **Screenshots** markup with marker drawing, clipboard copy, and strict *SHA-512* resource & shader pack verification.".into(),
        },
        news::NewsItem {
            id: serde_json::json!(3),
            title: "Leather Network Cosmetics & Badges".into(),
            date: "2026-11-05".into(),
            body: "Customize your cape, badges, and profile directly inside the **Leather Network** tab with instant in-game sync.".into(),
        },
    ]);

    l.mods = mods::State {
        target: Some("mock-leather-1.21.11".into()),
        pane: mods::Pane::Installed,
        files: mock_files_mods(),
        checking: false,
        updates: None,
        status: None,
        page_limit: 100,
    };

    let shot_specs = [
        ("2026-11-27_18.42.10.png", "November 27, 2026", "6:42 PM", [52, 118, 198], [229, 155, 72]),
        ("2026-11-27_18.15.03.png", "November 27, 2026", "6:15 PM", [44, 145, 110], [26, 62, 92]),
        ("2026-11-27_17.50.44.png", "November 27, 2026", "5:50 PM", [168, 76, 138], [52, 34, 88]),
        ("2026-11-25_21.11.09.png", "November 25, 2026", "9:11 PM", [198, 96, 54], [48, 28, 36]),
        ("2026-11-25_20.04.31.png", "November 25, 2026", "8:04 PM", [62, 168, 185], [34, 64, 108]),
        ("2026-11-25_19.30.00.png", "November 25, 2026", "7:30 PM", [122, 164, 68], [38, 76, 48]),
    ];
    let mut cached = Vec::new();
    let mut images_info = Vec::new();
    for (idx, (name, day, ctime, c1, c2)) in shot_specs.into_iter().enumerate() {
        let info = ScreenshotInfo {
            name: name.into(),
            path: format!("mock/screenshots/{name}"),
            created: 1_795_700_000u64.saturating_sub((idx as u64) * 3600),
            thumbnail: String::new(),
        };
        let handle = swatch(240, 135, c1, c2);
        cached.push(screenshots::CachedShot {
            info: info.clone(),
            lower_name: name.to_lowercase(),
            source_id: "mock-leather-1.21.11".into(),
            taken_ts: info.created as i64,
            day_label: day.into(),
            caption_time: ctime.into(),
            lightbox_time: format!("{day} · {ctime}"),
            thumb_handle: handle.clone(),
            full_handle: handle,
        });
        images_info.push(info);
    }
    l.shots = screenshots::State {
        images: images_info,
        cached,
        visible_indices: (0..6).collect(),
        day_groups: vec![
            ("November 27, 2026".into(), vec![0, 1, 2]),
            ("November 25, 2026".into(), vec![3, 4, 5]),
        ],
        source_counts: vec![("mock-leather-1.21.11".into(), 6)],
        page_limit: 60,
        loading: false,
        error: String::new(),
        query: String::new(),
        source: None,
        oldest_first: false,
        viewer: None,
        notice: None,
        notice_anim: Default::default(),
    };

    l.config = config::State::default();
    l.config.controls_enabled = true;
    l.config.controls_ids = vec!["mock-leather-1.21.11".into(), "mock-fabric-1.21.4".into()];
    l.config.mod_enabled = true;
    l.config.mod_source = Some("mock-leather-1.21.11".into());

    // 8. Leather Network (Inventory, Shop, Leather+, Support, Account, Info)
    let mut net = network::State::default();
    net.token = Some("mock-token".into());
    net.user = Some(network::DiscordUser {
        id: "100000000000000001".into(),
        username: "LeatherDev".into(),
        avatar: None,
    });
    net.user_avatar = Some(swatch(36, 36, [229, 160, 77], [120, 68, 22]));
    net.account_avatar = Some(swatch(48, 48, [229, 160, 77], [120, 68, 22]));
    // The linked tuple is (Minecraft name, account type) - a UUID here used to make every preview
    // render the "Transfer Leather Network" prompt instead of the locker.
    net.linked = Some(("LeatherDev".into(), "msa".into()));
    net.terms = Some(network::Terms { accepted: true, version: serde_json::json!(1) });
    net.badges = vec![
        network::Badge {
            id: "founder".into(),
            name: "Founder".into(),
            description: "Early supporter of Leather Client.".into(),
            color: "#e5a04d".into(),
            outline_url: String::new(),
            fill_url: String::new(),
        },
        network::Badge {
            id: "plus".into(),
            name: "Leather+".into(),
            description: "Active Leather+ member.".into(),
            color: "#a855f7".into(),
            outline_url: String::new(),
            fill_url: String::new(),
        },
        network::Badge {
            id: "dev".into(),
            name: "Developer".into(),
            description: "Awarded to Leather Client developers.".into(),
            color: "#009ac9".into(),
            outline_url: String::new(),
            fill_url: String::new(),
        },
        network::Badge {
            id: "tester".into(),
            name: "Beta Tester".into(),
            description: "Helped test the Rust launcher rewrite.".into(),
            color: "#38bdf8".into(),
            outline_url: String::new(),
            fill_url: String::new(),
        },
        network::Badge {
            id: "og".into(),
            name: "OG".into(),
            description: "Awarded to early Leather members.".into(),
            color: "#26a269".into(),
            outline_url: String::new(),
            fill_url: String::new(),
        },
        network::Badge {
            id: "mupdater".into(),
            name: "Master Updater".into(),
            description: "Shipped at least 3 meaningful updates.".into(),
            color: "#7c5cff".into(),
            outline_url: String::new(),
            fill_url: String::new(),
        },
    ];
    net.inv = network::Inventory {
        items: vec!["cape-amber".into(), "cape-obsidian".into(), "cape-frost".into(), "cape-starter".into()],
        owned_badges: vec!["founder".into(), "plus".into(), "dev".into()],
        equipped_badge: "founder".into(),
        equipped_cape: Some("cape-amber".into()),
    };
    // Deterministic stand-in art so the visual atlas shows real icons/capes instead of empty tiles.
    for b in &net.badges {
        let c = network::parse_color(&b.color);
        let rgb = |v: f32| (v * 255.0) as u8;
        net.images.insert(
            format!("badge:{}", b.id),
            mock_badge_icon([rgb(c.r), rgb(c.g), rgb(c.b)], [(rgb(c.r) as u16 * 6 / 10) as u8, (rgb(c.g) as u16 * 6 / 10) as u8, (rgb(c.b) as u16 * 6 / 10) as u8]),
        );
    }
    for (id, top, deep) in [
        ("cape-amber", [229u8, 160, 77], [110u8, 60, 18]),
        ("cape-obsidian", [64, 66, 78], [18, 19, 24]),
        ("cape-frost", [150, 214, 255], [48, 108, 168]),
        ("cape-starter", [168, 116, 72], [86, 52, 28]),
    ] {
        net.images.insert(format!("/assets/back-papers/{id}.png"), mock_cape_art(top, deep));
    }
    net.extra = network_more::Extra {
        balance: Some(1250),
        plus: Some(network_more::Plus {
            active: true,
            expires_at: Some(1_820_000_000),
            auto_renew: true,
            source: Some("coins".into()),
            price_coins: 500,
            balance: 1250,
        }),
        tickets: vec![
            network_more::Ticket {
                id: 1042,
                category: "Bug Report".into(),
                subject: "Sample ticket for Support UI verification".into(),
                status: "open".into(),
                updated_at: serde_json::json!("2026-11-27"),
                messages: vec![network_more::TicketMessage {
                    author_role: "user".into(),
                    author: "LeatherDev".into(),
                    created_at: serde_json::json!("2026-11-27"),
                    body: "Everything looks clean and legible across Linux and Windows!".into(),
                }],
            },
            network_more::Ticket {
                id: 1019,
                category: "General".into(),
                subject: "Cosmetic cape sync question".into(),
                status: "resolved".into(),
                updated_at: serde_json::json!("2026-11-15"),
                messages: Vec::new(),
            },
        ],
        ..Default::default()
    };
    net.shop = shop::State {
        data: Some(shop::Data {
            currency: Some("Coins".into()),
            items: vec![
                shop::Item {
                    id: "cape-amber".into(),
                    name: "Amber Cloak".into(),
                    price: Some(400.0),
                    description: Some("Warm amber gradient cape.".into()),
                    for_sale: true,
                    flags: vec!["featured".into()],
                    sold_out: false,
                    expired: false,
                },
                shop::Item {
                    id: "cape-obsidian".into(),
                    name: "Obsidian Wings".into(),
                    price: Some(650.0),
                    description: Some("Dark obsidian cosmetic cloak.".into()),
                    for_sale: true,
                    flags: vec!["limited".into()],
                    sold_out: false,
                    expired: false,
                },
                shop::Item {
                    id: "cape-frost".into(),
                    name: "Frostline Cape".into(),
                    price: Some(300.0),
                    description: Some("Crisp icy blue shimmer.".into()),
                    for_sale: true,
                    flags: vec![],
                    sold_out: false,
                    expired: false,
                },
                shop::Item {
                    id: "cape-starter".into(),
                    name: "Leather Classic".into(),
                    price: Some(0.0),
                    description: Some("Free classic Leather Client cape.".into()),
                    for_sale: true,
                    flags: vec!["free".into()],
                    sold_out: false,
                    expired: false,
                },
            ],
            bundles: vec![shop::Bundle {
                id: "bundle-founder".into(),
                name: "Founder Pack".into(),
                price: 900.0,
                discount_percent: Some(25.0),
                sale_price: Some(675.0),
                description: Some("Includes Amber Cloak + Obsidian Wings.".into()),
                for_sale: true,
                items: vec!["cape-amber".into(), "cape-obsidian".into()],
                sold_out: false,
                expired: false,
            }],
        }),
        ..Default::default()
    };
    l.net = net;

    snap
}

pub fn restore_mock_data(l: &mut Launcher, snap: MockSnapshot) {
    l.tab = snap.tab;
    l.settings_tab = snap.settings_tab;
    l.instances = snap.instances;
    l.selected = snap.selected;
    l.accounts = snap.accounts;
    l.active_account = snap.active_account;
    l.selected_account = snap.selected_account;
    l.account_avatars = snap.account_avatars;
    l.username = snap.username;
    l.log_text = snap.log_text;
    l.log_path = snap.log_path;
    l.news = snap.news;
    l.mods = snap.mods;
    l.shots = snap.shots;
    l.config = snap.config;
    l.net = snap.net;
    l.versions_cache = snap.versions_cache;
}
