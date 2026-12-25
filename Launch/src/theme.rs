//! Colours and widget styles for the launcher UI.
use iced::widget::{button, container};
use crate::play::LaunchState;
use iced::font::Weight;
use iced::{border, Background, Border, Color, Font, Theme};

pub const BG: Color = Color::from_rgb(0.0, 0.0, 0.0);
pub const TEXT: Color = Color::WHITE;
pub const TEXT_MUTED: Color = Color::from_rgb(0.545, 0.545, 0.545); // #8b8b8b
pub const BRAND: Color = Color::from_rgb(0.851, 0.604, 0.306); // #d99a4e

pub const SIDEBAR_W: f32 = 220.0;
pub const SIDEBAR_COMPACT_W: f32 = 80.0;

// The style functions below read this instead of hard-coded constants, so a change in Settings >
// Launcher repaints everything on the next frame without threading prefs through every view.

#[derive(Debug, Clone, Copy, PartialEq)]
pub enum Backdrop {
    Solid(Color),
    /// From, to, angle in degrees.
    Gradient(Color, Color, f32),
}

pub struct Look {
    pub accent: Color,
    pub background: Backdrop,
    pub surface: f32,
    pub round: f32,
    pub scale: f32,
    pub compact: bool,
    pub compact_sidebar: bool,
    pub animations: bool,
}

impl Default for Look {
    fn default() -> Self {
        Self {
            accent: BRAND,
            background: Backdrop::Solid(APP_BG),
            surface: 1.0,
            round: 1.0,
            scale: 1.0,
            compact: false,
            compact_sidebar: false,
            animations: true,
        }
    }
}

static LOOK: std::sync::LazyLock<std::sync::RwLock<Look>> = std::sync::LazyLock::new(Default::default);
/// The main window's size as it would be at 100% scale, for keeping a scaled-up UI inside 960x600.
static MAIN_SIZE: std::sync::Mutex<Option<iced::Size>> = std::sync::Mutex::new(None);

pub fn with<R>(f: impl FnOnce(&Look) -> R) -> R {
    f(&LOOK.read().unwrap_or_else(|e| e.into_inner()))
}

/// `#rgb` / `#rrggbb` (the `#` is optional) to a colour.
pub fn parse_hex(s: &str) -> Option<Color> {
    let h = s.trim().trim_start_matches('#');
    let h = match h.len() {
        3 => h.chars().flat_map(|c| [c, c]).collect::<String>(),
        6 => h.to_string(),
        _ => return None,
    };
    let v = u32::from_str_radix(&h, 16).ok()?;
    Some(Color::from_rgb8((v >> 16) as u8, (v >> 8) as u8, v as u8))
}

/// Applies saved appearance prefs; cheap, so it runs after every settings edit.
pub fn apply(a: &leather_core::Appearance) {
    let d = leather_core::Appearance::default();
    let color = |s: &str, fallback: &str| parse_hex(s).or_else(|| parse_hex(fallback)).unwrap_or(APP_BG);
    let mut l = LOOK.write().unwrap_or_else(|e| e.into_inner());
    l.accent = parse_hex(&a.accent).unwrap_or(BRAND);
    l.background = match a.background.as_str() {
        "gradient" => Backdrop::Gradient(color(&a.background_color, &d.background_color), color(&a.gradient_to, &d.gradient_to), a.gradient_angle as f32),
        _ => Backdrop::Solid(color(&a.background_color, &d.background_color)),
    };
    l.surface = a.surface_opacity.clamp(0.0, 2.0);
    l.round = a.roundness.clamp(0.0, 2.0);
    l.scale = a.ui_scale.clamp(0.85, 1.25);
    l.compact = a.density == "compact";
    l.compact_sidebar = a.sidebar == "compact";
    l.animations = a.animations;
}

pub fn brand() -> Color {
    with(|l| l.accent)
}
pub fn brand_soft() -> Color {
    Color { a: 0.14, ..brand() }
}
pub fn brand_line() -> Color {
    Color { a: 0.45, ..brand() }
}
pub fn brand_hover() -> Color {
    let c = brand();
    let up = |v: f32| (v + (1.0 - v) * 0.15).min(1.0);
    Color { r: up(c.r), g: up(c.g), b: up(c.b), a: 1.0 }
}
/// Text on an accent fill: near-black on light accents, white on dark ones.
pub fn ink_on(c: Color) -> Color {
    if 0.2126 * c.r + 0.7152 * c.g + 0.0722 * c.b > 0.45 { Color::from_rgb(0.102, 0.071, 0.024) } else { Color::WHITE }
}
pub fn brand_ink() -> Color {
    ink_on(brand())
}
/// "Compact" UI density: tighter padding and spacing.
pub fn compact() -> bool {
    with(|l| l.compact)
}
/// Picks the comfortable or compact value for a padding/spacing.
pub fn dense(normal: f32, compact_px: f32) -> f32 {
    if compact() { compact_px } else { normal }
}
/// Icon-only sidebar.
pub fn compact_sidebar() -> bool {
    with(|l| l.compact_sidebar)
}
/// Whether UI animations should play. Code adding transitions (anim.rs) should check this.
#[allow(dead_code)]
pub fn animations() -> bool {
    with(|l| l.animations)
}
/// A black surface whose opacity follows the "panel opacity" pref.
pub fn surface(a: f32) -> Color {
    Color { a: (a * with(|l| l.surface)).clamp(0.0, 1.0), ..Color::BLACK }
}
/// A corner radius scaled by the "roundness" pref.
pub fn r(px: f32) -> f32 {
    px * with(|l| l.round)
}
fn rad(px: f32) -> border::Radius {
    border::radius(r(px))
}
fn rounded(px: f32) -> Border {
    border::rounded(r(px))
}

/// Records the main window's size (as reported, i.e. at the current scale).
pub fn main_resized(size: iced::Size) {
    let s = window_scale(true);
    *MAIN_SIZE.lock().unwrap_or_else(|e| e.into_inner()) = Some(iced::Size::new(size.width * s, size.height * s));
}

/// The scale factor for a window: the "text size" pref, but never so large that the main window's
/// content would be smaller than the 960x600 layout everything is designed to fit.
pub fn window_scale(main: bool) -> f32 {
    let pref = with(|l| l.scale);
    if pref <= 1.0 {
        return pref;
    }
    if !main {
        return 1.0;
    }
    match *MAIN_SIZE.lock().unwrap_or_else(|e| e.into_inner()) {
        Some(sz) => pref.min(sz.width / 960.0).min(sz.height / 600.0).max(1.0),
        None => 1.0,
    }
}

/// On/off switch in the accent colour, used for every boolean setting.
pub fn switch(_: &Theme, status: iced::widget::toggler::Status) -> iced::widget::toggler::Style {
    use iced::widget::toggler::{Status, Style};
    let (on, hovered, disabled) = match status {
        Status::Active { is_toggled } => (is_toggled, false, false),
        Status::Hovered { is_toggled } => (is_toggled, true, false),
        Status::Disabled { is_toggled } => (is_toggled, false, true),
    };
    let fade = if disabled { 0.4 } else { 1.0 };
    Style {
        background: Background::Color(if on { Color { a: fade, ..brand() } } else { white(if hovered { 0.22 } else { 0.14 }) }),
        background_border_width: 0.0,
        background_border_color: Color::TRANSPARENT,
        foreground: Background::Color(if on { Color { a: fade, ..brand_ink() } } else { white(0.85 * fade) }),
        foreground_border_width: 0.0,
        foreground_border_color: Color::TRANSPARENT,
        text_color: Some(TEXT),
        border_radius: None,
        padding_ratio: 0.12,
    }
}

fn white(a: f32) -> Color {
    Color { r: 1.0, g: 1.0, b: 1.0, a }
}

pub fn sidebar(_: &Theme) -> container::Style {
    container::Style {
        background: Some(Background::Color(surface(0.15))),
        border: Border { color: white(0.05), width: 1.0, radius: 0.0.into() },
        ..Default::default()
    }
}

pub fn panel(_: &Theme) -> container::Style {
    container::Style {
        background: Some(Background::Color(surface(0.32))),
        border: Border { color: white(0.07), width: 1.0, radius: rad(12.0) },
        ..Default::default()
    }
}

pub fn nav_item(active: bool) -> impl Fn(&Theme, button::Status) -> button::Style {
    move |_, status| {
        let hovered = matches!(status, button::Status::Hovered | button::Status::Pressed);
        let bg = if active {
            Some(Background::Color(white(0.10)))
        } else if hovered {
            Some(Background::Color(white(0.05)))
        } else {
            None
        };
        button::Style {
            background: bg,
            text_color: if active || hovered { TEXT } else { TEXT_MUTED },
            border: rounded(8.0),
            ..Default::default()
        }
    }
}

pub const REGULAR: Font = Font::with_name("Noto Sans");
pub const MONO: Font = Font::with_name("Noto Sans Mono");
pub const MEDIUM: Font = Font { weight: Weight::Medium, ..Font::with_name("Noto Sans") };
pub const BOLD: Font = Font { weight: Weight::Bold, ..Font::with_name("Noto Sans") };
pub const EXTRA_BOLD: Font = Font { weight: Weight::ExtraBold, ..Font::with_name("Noto Sans") };

/// `.app-container`: the dimmed, blurred backdrop reads as a flat near-black blue.
pub const APP_BG: Color = Color { r: 0.051, g: 0.055, b: 0.067, a: 1.0 };

/// The window backdrop: the personalised solid colour or gradient.
pub fn app_background(_: &Theme) -> container::Style {
    let bg = with(|l| match l.background {
        Backdrop::Solid(c) => Background::Color(c),
        Backdrop::Gradient(a, b, angle) => Background::Gradient(
            iced::gradient::Linear::new(iced::Radians(angle.to_radians())).add_stop(0.0, a).add_stop(1.0, b).into(),
        ),
    });
    container::Style { background: Some(bg), ..Default::default() }
}

pub fn titlebar(_: &Theme) -> container::Style {
    container::Style {
        background: Some(Background::Color(surface(0.2))),
        border: Border { color: white(0.05), width: 1.0, radius: 0.0.into() },
        ..Default::default()
    }
}

pub fn avatar_placeholder(_: &Theme) -> container::Style {
    container::Style {
        background: Some(Background::Color(white(0.08))),
        border: rounded(4.0),
        ..Default::default()
    }
}

pub fn profile_chip(_: &Theme, status: button::Status) -> button::Style {
    let hovered = matches!(status, button::Status::Hovered | button::Status::Pressed);
    button::Style {
        background: Some(Background::Color(white(if hovered { 0.10 } else { 0.05 }))),
        text_color: TEXT,
        border: Border { color: white(0.08), width: 1.0, radius: rad(8.0) },
        ..Default::default()
    }
}

pub fn win_button(close: bool) -> impl Fn(&Theme, button::Status) -> button::Style {
    move |_, status| {
        let hovered = matches!(status, button::Status::Hovered | button::Status::Pressed);
        let bg = if !hovered {
            None
        } else if close {
            Some(Background::Color(Color::from_rgb(1.0, 0.2, 0.2))) // --red
        } else {
            Some(Background::Color(white(0.10)))
        };
        button::Style { background: bg, text_color: TEXT, border: rounded(6.0), ..Default::default() }
    }
}

const LAUNCH_BG: Color = Color::from_rgb(0.902, 0.902, 0.902); // #e6e6e6
pub const LAUNCH_TEXT: Color = Color::from_rgb(0.102, 0.102, 0.102); // #1a1a1a

/// The big LAUNCH button. `joined` squares the right edge so it sits flush against the arrow.
pub fn launch_button(state: LaunchState, joined: bool) -> impl Fn(&Theme, button::Status) -> button::Style {
    move |_, status| {
        let radius = if joined {
            border::Radius { top_left: r(8.0), bottom_left: r(8.0), top_right: 0.0, bottom_right: 0.0 }
        } else {
            rad(8.0)
        };
        let base = match state {
            LaunchState::Ready => LAUNCH_BG,
            _ => Color { a: 0.55, ..LAUNCH_BG },
        };
        let hovered = state == LaunchState::Ready && matches!(status, button::Status::Hovered);
        let bg = if hovered { Color::WHITE } else { base };
        button::Style {
            background: Some(Background::Color(bg)),
            text_color: LAUNCH_TEXT,
            border: Border { radius, ..Default::default() },
            ..Default::default()
        }
    }
}

pub fn arrow_button(_: &Theme, status: button::Status) -> button::Style {
    let bg = if matches!(status, button::Status::Hovered) { Color::WHITE } else { LAUNCH_BG };
    button::Style {
        background: Some(Background::Color(bg)),
        text_color: LAUNCH_TEXT,
        border: Border {
            radius: border::Radius { top_left: 0.0, bottom_left: 0.0, top_right: r(8.0), bottom_right: r(8.0) },
            ..Default::default()
        },
        ..Default::default()
    }
}

pub fn dropdown(_: &Theme) -> container::Style {
    container::Style {
        background: Some(Background::Color(Color { r: 0.059, g: 0.063, b: 0.078, a: 0.95 })),
        border: Border { color: white(0.1), width: 1.0, radius: rad(8.0) },
        ..Default::default()
    }
}

pub fn dropdown_item(selected: bool) -> impl Fn(&Theme, button::Status) -> button::Style {
    move |_, status| {
        let hovered = matches!(status, button::Status::Hovered | button::Status::Pressed);
        button::Style {
            background: if selected || hovered { Some(Background::Color(white(0.08))) } else { None },
            text_color: TEXT,
            border: rounded(6.0),
            ..Default::default()
        }
    }
}

/// Picks one of the shipped background images for an instance, stable per instance id.
pub fn background_for(instance_id: &str) -> Option<iced::widget::image::Handle> {
    let dir = crate::resource_dir().join("assets/backround");
    let mut files: Vec<_> = std::fs::read_dir(dir)
        .ok()?
        .flatten()
        .map(|e| e.path())
        .filter(|p| p.extension().map_or(false, |x| x == "png"))
        .collect();
    files.sort();
    if files.is_empty() {
        return None;
    }
    let hash = instance_id.bytes().fold(0usize, |h, b| h.wrapping_mul(31).wrapping_add(b as usize));
    // Decode once and shrink to about window size: the shipped PNGs are larger than the window, and the
    // decoded RGBA is what sits in memory.
    let img = image::open(&files[hash % files.len()]).ok()?;
    let img = if img.width() > 1280 { img.resize(1280, u32::MAX, image::imageops::FilterType::Triangle) } else { img };
    let rgba = img.into_rgba8();
    Some(iced::widget::image::Handle::from_rgba(rgba.width(), rgba.height(), rgba.into_raw()))
}

pub const BRAND_SOFT: Color = Color { r: 0.851, g: 0.604, b: 0.306, a: 0.14 };
pub const BRAND_LINE: Color = Color { r: 0.851, g: 0.604, b: 0.306, a: 0.45 };
const ACCENT: Color = Color::from_rgb(0.173, 0.173, 0.173); // #2c2c2c
const ACCENT_HOVER: Color = Color::from_rgb(0.239, 0.239, 0.239); // #3d3d3d

/// `.lx-btn` (and `.primary` when `primary`).
pub fn lx_button(primary: bool) -> impl Fn(&Theme, button::Status) -> button::Style {
    move |_, status| {
        let hovered = matches!(status, button::Status::Hovered | button::Status::Pressed);
        let (bg, fg, line) = if primary {
            let b = if hovered { brand_hover() } else { brand() };
            (b, brand_ink(), Color::TRANSPARENT)
        } else {
            (if hovered { ACCENT_HOVER } else { ACCENT }, TEXT, white(0.07))
        };
        button::Style {
            background: Some(Background::Color(bg)),
            text_color: fg,
            border: Border { color: line, width: 1.0, radius: rad(9.0) },
            ..Default::default()
        }
    }
}

/// `.lx-search input` / `.lx-input`.
pub fn lx_input(_: &Theme, status: iced::widget::text_input::Status) -> iced::widget::text_input::Style {
    use iced::widget::text_input::{Status, Style};
    let focused = matches!(status, Status::Focused { .. });
    Style {
        background: Background::Color(Color { r: 0.0, g: 0.0, b: 0.0, a: if focused { 0.6 } else { 0.45 } }),
        border: Border { color: if focused { brand_line() } else { white(0.07) }, width: 1.0, radius: rad(9.0) },
        icon: TEXT_MUTED,
        placeholder: TEXT_MUTED,
        value: TEXT,
        selection: brand_line(),
    }
}

/// `.inst-card`.
pub fn inst_card(selected: bool, hovered: bool) -> impl Fn(&Theme) -> container::Style {
    move |_| container::Style {
        // Hover used to swap the surface for a 4.5%-white wash, which over a dark backdrop
        // reads as "the void" - the card lost its surface entirely. Keep a real surface and
        // lift it slightly instead.
        background: Some(Background::Color(if selected {
            brand_soft()
        } else if hovered {
            Color { r: 0.11, g: 0.115, b: 0.135, a: 0.55 }
        } else {
            surface(0.32)
        })),
        border: Border { color: if selected { brand_line() } else { white(0.07) }, width: 1.0, radius: rad(14.0) },
        ..Default::default()
    }
}

/// `.inst-badge`.
pub fn inst_badge(selected: bool) -> impl Fn(&Theme) -> container::Style {
    move |_| container::Style {
        background: Some(Background::Color(if selected { brand_soft() } else { white(0.06) })),
        border: Border { color: if selected { brand_line() } else { white(0.07) }, width: 1.0, radius: rad(11.0) },
        ..Default::default()
    }
}

/// `.inst-act`; `danger` tints red on hover.
pub fn inst_act(danger: bool) -> impl Fn(&Theme, button::Status) -> button::Style {
    move |_, status| {
        let hovered = matches!(status, button::Status::Hovered | button::Status::Pressed);
        let bg = if hovered && danger { Color { r: 1.0, g: 0.2, b: 0.2, a: 0.16 } } else if hovered { white(0.12) } else { white(0.05) };
        button::Style {
            background: Some(Background::Color(bg)),
            text_color: TEXT,
            border: Border { color: white(0.07), width: 1.0, radius: rad(8.0) },
            ..Default::default()
        }
    }
}

pub fn pick_list(_: &Theme, status: iced::widget::pick_list::Status) -> iced::widget::pick_list::Style {
    let hovered = !matches!(status, iced::widget::pick_list::Status::Active);
    iced::widget::pick_list::Style {
        text_color: TEXT,
        placeholder_color: TEXT_MUTED,
        handle_color: TEXT_MUTED,
        background: Background::Color(Color { r: 0.0, g: 0.0, b: 0.0, a: if hovered { 0.6 } else { 0.45 } }),
        border: Border { color: if hovered { brand_line() } else { white(0.07) }, width: 1.0, radius: rad(9.0) },
    }
}

pub fn pick_menu(_: &Theme) -> iced::overlay::menu::Style {
    iced::overlay::menu::Style {
        background: Background::Color(Color { r: 0.059, g: 0.063, b: 0.078, a: 0.98 }),
        border: Border { color: white(0.1), width: 1.0, radius: rad(8.0) },
        text_color: TEXT,
        selected_text_color: TEXT,
        selected_background: Background::Color(white(0.08)),
        shadow: Default::default(),
    }
}

/// Thin translucent scrollbar, like the custom `::-webkit-scrollbar` in styles.css.
pub fn scroll(theme: &Theme, status: iced::widget::scrollable::Status) -> iced::widget::scrollable::Style {
    use iced::widget::scrollable;
    let mut style = scrollable::default(theme, status);
    let hovered = matches!(
        status,
        scrollable::Status::Hovered { is_vertical_scrollbar_hovered: true, .. }
            | scrollable::Status::Dragged { .. }
    );
    let thumb = Background::Color(white(if hovered { 0.28 } else { 0.15 }));
    style.vertical_rail.background = None;
    style.vertical_rail.border = Border::default();
    style.vertical_rail.scroller.background = thumb;
    style.vertical_rail.scroller.border = rounded(8.0);
    style.horizontal_rail.background = None;
    style.horizontal_rail.scroller.background = thumb;
    style.horizontal_rail.scroller.border = rounded(8.0);
    style
}

/// `.lx-btn.ghost`.
pub fn lx_button_ghost(_: &Theme, status: button::Status) -> button::Style {
    let hovered = matches!(status, button::Status::Hovered | button::Status::Pressed);
    button::Style {
        background: if hovered { Some(Background::Color(white(0.05))) } else { None },
        text_color: TEXT,
        border: Border { color: white(0.07), width: 1.0, radius: rad(9.0) },
        ..Default::default()
    }
}

pub fn settings_list(_: &Theme) -> container::Style {
    container::Style {
        background: Some(Background::Color(surface(0.3))),
        border: Border { color: white(0.05), width: 1.0, radius: rad(8.0) },
        ..Default::default()
    }
}

pub fn flat(color: Color) -> impl Fn(&Theme) -> container::Style {
    move |_| container::Style { background: Some(Background::Color(color)), ..Default::default() }
}

pub fn account_row(selected: bool, hovered: bool) -> impl Fn(&Theme, button::Status) -> button::Style {
    move |_, status| {
        let h = hovered || matches!(status, button::Status::Hovered);
        button::Style {
            background: if selected { Some(Background::Color(white(0.12))) } else if h { Some(Background::Color(white(0.04))) } else { None },
            text_color: TEXT,
            border: Border::default(),
            ..Default::default()
        }
    }
}

/// The small outlined action buttons beside the account list.
pub fn outline_button(_: &Theme, status: button::Status) -> button::Style {
    let hovered = matches!(status, button::Status::Hovered | button::Status::Pressed);
    button::Style {
        background: if hovered { Some(Background::Color(white(0.06))) } else { None },
        text_color: TEXT,
        border: Border { color: white(0.2), width: 1.0, radius: rad(4.0) },
        ..Default::default()
    }
}

pub fn set_active_button(enabled: bool) -> impl Fn(&Theme, button::Status) -> button::Style {
    move |_, _| button::Style {
        background: Some(Background::Color(white(if enabled { 0.15 } else { 0.03 }))),
        text_color: if enabled { TEXT } else { white(0.3) },
        border: Border { color: white(if enabled { 0.25 } else { 0.08 }), width: 1.0, radius: rad(4.0) },
        ..Default::default()
    }
}

pub fn remove_button(enabled: bool) -> impl Fn(&Theme, button::Status) -> button::Style {
    move |_, _| button::Style {
        background: Some(Background::Color(if enabled { Color { r: 0.937, g: 0.267, b: 0.267, a: 0.2 } } else { white(0.03) })),
        text_color: if enabled { Color::from_rgb(0.937, 0.267, 0.267) } else { white(0.2) },
        border: Border {
            color: if enabled { Color { r: 0.937, g: 0.267, b: 0.267, a: 0.5 } } else { white(0.08) },
            width: 1.0,
            radius: rad(4.0),
        },
        ..Default::default()
    }
}

pub fn modal_card(_: &Theme) -> container::Style {
    container::Style {
        background: Some(Background::Color(Color::from_rgb(0.102, 0.106, 0.122))), // #1a1b1f
        border: Border { color: white(0.1), width: 1.0, radius: rad(12.0) },
        ..Default::default()
    }
}

pub fn plain_icon_button(_: &Theme, status: button::Status) -> button::Style {
    let hovered = matches!(status, button::Status::Hovered | button::Status::Pressed);
    button::Style {
        background: if hovered { Some(Background::Color(white(0.08))) } else { None },
        text_color: TEXT,
        border: rounded(6.0),
        ..Default::default()
    }
}

pub const GREEN: Color = Color::from_rgb(0.290, 0.871, 0.502); // #4ade80
pub const RED_SOFT: Color = Color::from_rgb(0.973, 0.443, 0.443); // #f87171

/// `.lx` settings card: translucent panel with 12px radius.
pub fn setting_card(_: &Theme) -> container::Style {
    container::Style {
        background: Some(Background::Color(surface(0.3))),
        border: Border { color: white(0.05), width: 1.0, radius: rad(12.0) },
        ..Default::default()
    }
}

pub fn big_input(_: &Theme, status: iced::widget::text_input::Status) -> iced::widget::text_input::Style {
    use iced::widget::text_input::{Status, Style};
    Style {
        background: Background::Color(Color { r: 0.0, g: 0.0, b: 0.0, a: 0.5 }),
        border: Border {
            color: if matches!(status, Status::Focused { .. }) { white(0.3) } else { white(0.1) },
            width: 1.0,
            radius: rad(8.0),
        },
        icon: TEXT_MUTED,
        placeholder: TEXT_MUTED,
        value: TEXT,
        selection: white(0.3),
    }
}

pub fn white_checkbox(_: &Theme, status: iced::widget::checkbox::Status) -> iced::widget::checkbox::Style {
    use iced::widget::checkbox::{Status, Style};
    let checked = matches!(status, Status::Active { is_checked: true } | Status::Hovered { is_checked: true } | Status::Disabled { is_checked: true });
    Style {
        background: Background::Color(if checked { Color::WHITE } else { white(0.1) }),
        icon_color: Color::BLACK,
        border: Border { color: if checked { Color::WHITE } else { white(0.3) }, width: 1.0, radius: rad(4.0) },
        text_color: Some(TEXT),
    }
}

pub fn white_slider(_: &Theme, _: iced::widget::slider::Status) -> iced::widget::slider::Style {
    use iced::widget::slider::{Handle, HandleShape, Rail, Style};
    Style {
        rail: Rail { backgrounds: (Background::Color(Color::WHITE), Background::Color(white(0.2))), width: 4.0, border: rounded(2.0) },
        handle: Handle { shape: HandleShape::Circle { radius: 8.0 }, background: Background::Color(Color::WHITE), border_width: 0.0, border_color: Color::TRANSPARENT },
    }
}

pub fn log_box(_: &Theme) -> container::Style {
    container::Style {
        background: Some(Background::Color(Color::from_rgb(0.043, 0.043, 0.051))), // #0b0b0d
        border: Border { color: white(0.07), width: 1.0, radius: rad(12.0) },
        ..Default::default()
    }
}

pub fn soft_button(danger: bool) -> impl Fn(&Theme, button::Status) -> button::Style {
    move |_, status| {
        let hovered = matches!(status, button::Status::Hovered | button::Status::Pressed);
        let base = if danger { Color { r: 0.937, g: 0.267, b: 0.267, a: if hovered { 0.25 } else { 0.15 } } } else { white(if hovered { 0.16 } else { 0.10 }) };
        button::Style {
            background: Some(Background::Color(base)),
            text_color: if danger { Color::from_rgb(0.937, 0.267, 0.267) } else { TEXT },
            border: rounded(8.0),
            ..Default::default()
        }
    }
}

pub const SEMIBOLD: Font = Font { weight: Weight::Semibold, ..Font::with_name("Noto Sans") };
const VIOLET: Color = Color::from_rgb(0.655, 0.545, 0.980); // #a78bfa

pub fn new_instance_card(_: &Theme) -> container::Style {
    container::Style {
        background: Some(Background::Color(Color::from_rgb(0.071, 0.071, 0.086))),
        border: Border { color: white(0.08), width: 1.0, radius: rad(14.0) },
        shadow: iced::Shadow { color: Color { a: 0.6, ..Color::BLACK }, offset: iced::Vector::new(0.0, 24.0), blur_radius: 80.0 },
        ..Default::default()
    }
}

pub fn flat_card(bg: Color) -> impl Fn(&Theme) -> container::Style {
    move |_| container::Style {
        background: Some(Background::Color(bg)),
        border: Border { color: white(0.05), width: 1.0, radius: rad(8.0) },
        ..Default::default()
    }
}

pub fn modal_input(_: &Theme, status: iced::widget::text_input::Status) -> iced::widget::text_input::Style {
    use iced::widget::text_input::{Status, Style};
    Style {
        background: Background::Color(white(0.05)),
        border: Border { color: if matches!(status, Status::Focused { .. }) { white(0.3) } else { white(0.08) }, width: 1.0, radius: rad(6.0) },
        icon: TEXT_MUTED,
        placeholder: TEXT_MUTED,
        value: TEXT,
        selection: white(0.3),
    }
}

pub fn bare_input(_: &Theme, _: iced::widget::text_input::Status) -> iced::widget::text_input::Style {
    iced::widget::text_input::Style {
        background: Background::Color(Color::TRANSPARENT),
        border: Border::default(),
        icon: TEXT_MUTED,
        placeholder: TEXT_MUTED,
        value: TEXT,
        selection: white(0.3),
    }
}

pub fn modal_nav(active: bool) -> impl Fn(&Theme, button::Status) -> button::Style {
    move |_, status| {
        let hovered = matches!(status, button::Status::Hovered | button::Status::Pressed);
        button::Style {
            background: if active { Some(Background::Color(white(0.10))) } else if hovered { Some(Background::Color(white(0.05))) } else { None },
            text_color: if active || hovered { TEXT } else { TEXT_MUTED },
            border: rounded(6.0),
            ..Default::default()
        }
    }
}

pub fn version_row(selected: bool) -> impl Fn(&Theme, button::Status) -> button::Style {
    move |_, status| {
        let hovered = matches!(status, button::Status::Hovered | button::Status::Pressed);
        button::Style {
            background: if selected { Some(Background::Color(Color { r: 0.655, g: 0.545, b: 0.980, a: 0.12 })) } else if hovered { Some(Background::Color(white(0.05))) } else { None },
            text_color: TEXT,
            ..Default::default()
        }
    }
}

pub fn version_row_card(_: &Theme, status: button::Status) -> button::Style {
    let hovered = matches!(status, button::Status::Hovered | button::Status::Pressed);
    button::Style {
        background: Some(Background::Color(white(if hovered { 0.06 } else { 0.03 }))),
        text_color: TEXT,
        border: Border { color: white(0.06), width: 1.0, radius: rad(8.0) },
        ..Default::default()
    }
}

pub fn content_card(selected: bool) -> impl Fn(&Theme, button::Status) -> button::Style {
    move |_, status| {
        let hovered = matches!(status, button::Status::Hovered | button::Status::Pressed);
        button::Style {
            background: Some(Background::Color(if selected { brand_soft() } else if hovered { white(0.06) } else { surface(0.32) })),
            text_color: TEXT,
            border: Border { color: if selected { brand_line() } else { white(0.07) }, width: 1.0, radius: rad(12.0) },
            ..Default::default()
        }
    }
}

pub fn version_box(_: &Theme) -> container::Style {
    container::Style {
        background: Some(Background::Color(Color { r: 0.0, g: 0.0, b: 0.0, a: 0.2 })),
        border: Border { color: white(0.08), width: 1.0, radius: rad(8.0) },
        ..Default::default()
    }
}

pub fn chip_brand(_: &Theme) -> container::Style {
    container::Style {
        background: Some(Background::Color(brand_soft())),
        border: Border { color: brand_line(), width: 1.0, radius: border::radius(999) },
        ..Default::default()
    }
}

pub fn white_button(_: &Theme, status: button::Status) -> button::Style {
    let hovered = matches!(status, button::Status::Hovered | button::Status::Pressed);
    button::Style {
        background: Some(Background::Color(if hovered { Color::from_rgb(0.9, 0.9, 0.9) } else { Color::WHITE })),
        text_color: Color::BLACK,
        border: rounded(8.0),
        ..Default::default()
    }
}

pub fn modal_ok(enabled: bool) -> impl Fn(&Theme, button::Status) -> button::Style {
    move |_, status| {
        let hovered = enabled && matches!(status, button::Status::Hovered | button::Status::Pressed);
        button::Style {
            background: Some(Background::Color(if hovered { Color::from_rgb(0.545, 0.361, 0.965) } else { VIOLET })),
            text_color: Color { a: if enabled { 1.0 } else { 0.3 }, ..Color::WHITE },
            border: rounded(6.0),
            ..Default::default()
        }
    }
}

pub fn modal_cancel(_: &Theme, status: button::Status) -> button::Style {
    let hovered = matches!(status, button::Status::Hovered | button::Status::Pressed);
    button::Style {
        background: if hovered { Some(Background::Color(white(0.05))) } else { None },
        text_color: if hovered { TEXT } else { TEXT_MUTED },
        border: Border { color: white(0.1), width: 1.0, radius: rad(6.0) },
        ..Default::default()
    }
}

pub fn violet_checkbox(_: &Theme, status: iced::widget::checkbox::Status) -> iced::widget::checkbox::Style {
    use iced::widget::checkbox::{Status, Style};
    let checked = matches!(status, Status::Active { is_checked: true } | Status::Hovered { is_checked: true } | Status::Disabled { is_checked: true });
    Style {
        background: Background::Color(if checked { VIOLET } else { white(0.1) }),
        icon_color: Color::BLACK,
        border: Border { color: if checked { VIOLET } else { white(0.3) }, width: 1.0, radius: rad(4.0) },
        text_color: Some(TEXT),
    }
}

pub fn violet_radio(_: &Theme, status: iced::widget::radio::Status) -> iced::widget::radio::Style {
    use iced::widget::radio::{Status, Style};
    let selected = matches!(status, Status::Active { is_selected: true } | Status::Hovered { is_selected: true });
    Style {
        background: Background::Color(white(0.05)),
        dot_color: VIOLET,
        border_width: 1.0,
        border_color: if selected { VIOLET } else { white(0.3) },
        text_color: Some(TEXT),
    }
}

pub fn flat_pill(bg: Color) -> impl Fn(&Theme) -> container::Style {
    move |_| container::Style { background: Some(Background::Color(bg)), border: border::rounded(999), ..Default::default() }
}

pub fn progress_card(_: &Theme) -> container::Style {
    container::Style {
        background: Some(Background::Color(Color { r: 0.059, g: 0.059, b: 0.078, a: 0.92 })),
        border: Border { color: white(0.1), width: 1.0, radius: rad(12.0) },
        shadow: iced::Shadow { color: Color { a: 0.4, ..Color::BLACK }, offset: iced::Vector::new(0.0, 8.0), blur_radius: 32.0 },
        ..Default::default()
    }
}

pub fn progress(_: &Theme) -> iced::widget::progress_bar::Style {
    iced::widget::progress_bar::Style {
        background: Background::Color(white(0.1)),
        bar: Background::Gradient(iced::gradient::Linear::new(std::f32::consts::FRAC_PI_2).add_stop(0.0, Color::from_rgb(0.655, 0.545, 0.980)).add_stop(1.0, Color::from_rgb(0.506, 0.549, 0.973)).into()),
        border: rounded(3.0),
    }
}

/// Chromium's default (accent-coloured) checkbox, which the web manager used for the mod toggles.
pub fn blue_checkbox(_: &Theme, status: iced::widget::checkbox::Status) -> iced::widget::checkbox::Style {
    use iced::widget::checkbox::{Status, Style};
    let checked = matches!(status, Status::Active { is_checked: true } | Status::Hovered { is_checked: true } | Status::Disabled { is_checked: true });
    let blue = Color::from_rgb(0.0, 0.459, 1.0);
    Style {
        background: Background::Color(if checked { blue } else { Color::WHITE }),
        icon_color: Color::WHITE,
        border: Border { color: if checked { blue } else { Color::from_rgb(0.46, 0.46, 0.46) }, width: 1.0, radius: rad(3.0) },
        text_color: Some(TEXT),
    }
}

pub fn swatch(c: Color, selected: bool) -> impl Fn(&Theme, button::Status) -> button::Style {
    move |_, status| {
        let hovered = matches!(status, button::Status::Hovered | button::Status::Pressed);
        button::Style {
            background: Some(Background::Color(c)),
            border: Border {
                color: if selected { Color::WHITE } else { white(if hovered { 0.5 } else { 0.15 }) },
                width: if selected { 2.0 } else { 1.0 },
                radius: border::radius(999),
            },
            ..Default::default()
        }
    }
}

pub fn segment_track(_: &Theme) -> container::Style {
    container::Style {
        background: Some(Background::Color(Color { a: 0.35, ..Color::BLACK })),
        border: Border { color: white(0.07), width: 1.0, radius: rad(9.0) },
        ..Default::default()
    }
}

pub fn segment(active: bool) -> impl Fn(&Theme, button::Status) -> button::Style {
    move |_, status| {
        let hovered = matches!(status, button::Status::Hovered | button::Status::Pressed);
        button::Style {
            background: if active {
                Some(Background::Color(brand()))
            } else if hovered {
                Some(Background::Color(white(0.06)))
            } else {
                None
            },
            text_color: if active { brand_ink() } else if hovered { TEXT } else { TEXT_MUTED },
            border: rounded(7.0),
            ..Default::default()
        }
    }
}

pub fn accent_slider(_: &Theme, _: iced::widget::slider::Status) -> iced::widget::slider::Style {
    use iced::widget::slider::{Handle, HandleShape, Rail, Style};
    Style {
        rail: Rail { backgrounds: (Background::Color(brand()), Background::Color(white(0.15))), width: 4.0, border: border::rounded(2) },
        handle: Handle { shape: HandleShape::Circle { radius: 7.0 }, background: Background::Color(Color::WHITE), border_width: 2.0, border_color: brand() },
    }
}
