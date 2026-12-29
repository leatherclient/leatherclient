//! Settings tab: sub-nav plus the Accounts panel (list, Microsoft / offline sign-in, remove).
use crate::{icons, theme, Message};
use iced::widget::{button, column, container, image, mouse_area, row, scrollable, slider, space, text, text_input, toggler};
use iced::{Alignment, Color, Element, Fill, Length};
use leather_core::{Account, Appearance, LauncherSettings};
use std::collections::HashMap;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub enum SubTab {
    #[default]
    Accounts,
    Java,
    Launcher,
    Logs,
    Beta,
    PublicDev,
    Instances,
    Updates,
}

impl SubTab {
    pub const ALL: [SubTab; 8] = [
        SubTab::Accounts,
        SubTab::Java,
        SubTab::Launcher,
        SubTab::Logs,
        SubTab::Beta,
        SubTab::PublicDev,
        SubTab::Instances,
        SubTab::Updates,
    ];

    fn icon(self, color: Color) -> iced::widget::svg::Svg<'static> {
        match self {
            SubTab::Accounts => icons::user(20.0, color),
            SubTab::Java => icons::package(20.0, color),
            SubTab::Launcher => icons::sliders(20.0, color),
            SubTab::Logs => icons::terminal(20.0, color),
            SubTab::Beta => icons::flask(20.0, color),
            SubTab::PublicDev => icons::code(20.0, color),
            SubTab::Instances => icons::layers(20.0, color),
            SubTab::Updates => icons::download(20.0, color),
        }
    }

    fn label(self) -> &'static str {
        match self {
            SubTab::Accounts => "Accounts",
            SubTab::Java => "Java",
            SubTab::Launcher => "Launcher",
            SubTab::Logs => "Logs",
            SubTab::Beta => "Beta",
            SubTab::PublicDev => "Public Dev",
            SubTab::Instances => "Instances",
            SubTab::Updates => "Updates",
        }
    }
}

pub struct View<'a> {
    pub sub: SubTab,
    pub accounts: &'a [Account],
    pub active: Option<&'a str>,
    pub selected: Option<&'a str>,
    pub avatars: &'a HashMap<String, image::Handle>,
    pub polling_msa: bool,
    pub prefs: &'a LauncherSettings,
    pub saved: bool,
    pub log_text: &'a str,
    pub log_path: &'a str,
    pub launcher_dir: &'a str,
    pub updates: &'a UpdateState,
    pub gpu_available: bool,
    pub gpu_error: &'a str,
    pub skin: &'a crate::skin::State,
    pub network_signed_in: bool,
    pub linked: Option<&'a (String, String)>,
}

#[derive(Debug, Clone, Default)]
pub struct UpdateState {
    pub checking: bool,
    pub installing: bool,
    pub status: String,
    pub available: Option<leather_core::updater::Update>,
}

#[derive(Debug, Clone)]
pub enum Edit {
    Memory(u32),
    CommitMemory,
    JavaArgs(String),
    CloseOnPlay(bool),
    Hacker(bool),
    StartMaximized(bool),
    ModsPage(bool),
    Logging(bool),
    DiscordOverlay(bool),
    GpuRendering(bool),
    OpenManagerOnLaunch(bool),
    EmbeddedManager(bool),
    DisableManagerOverview(bool),
    ShowHomeNews(bool),
    ManagerHeaderBottom(bool),
    /// A new look, saved right away (clicks, typing).
    Look(Appearance),
    /// A new look while a slider is dragged; saved by `CommitMemory` on release.
    LookLive(Appearance),
}

fn card<'a>(content: impl Into<Element<'a, Message>>, pad: impl Into<iced::Padding>) -> Element<'a, Message> {
    let pad: iced::Padding = pad.into();
    // Compact density trims card padding by about a third.
    let k = if theme::compact() { 0.6 } else { 1.0 };
    let pad = iced::Padding { top: pad.top * k, right: pad.right * k, bottom: pad.bottom * k, left: pad.left * k };
    container(content.into()).padding(pad).width(Fill).style(theme::setting_card).into()
}

/// The on/off switch every boolean setting uses. `None` shows it read-only.
pub fn switch<'a>(on: bool, msg: Option<fn(bool) -> Message>) -> Element<'a, Message> {
    let t = toggler(on).size(20).style(theme::switch);
    match msg {
        Some(f) => t.on_toggle(f).into(),
        None => t.into(),
    }
}

/// Title + blurb on the left, switch on the right.
fn switch_line<'a>(title: &'a str, blurb: &'a str, sw: Element<'a, Message>) -> Element<'a, Message> {
    row![
        column![text(title).size(16).font(theme::BOLD).color(theme::TEXT), text(blurb).size(13).color(theme::TEXT_MUTED)]
            .spacing(2)
            .width(Fill),
        sw,
    ]
    .spacing(16)
    .align_y(Alignment::Center)
    .into()
}

fn toggle_row<'a>(title: &'a str, blurb: &'a str, on: bool, edit: fn(bool) -> Edit) -> Element<'a, Message> {
    card(switch_line(title, blurb, toggler(on).on_toggle(move |v| Message::Edit(edit(v))).size(20).style(theme::switch).into()), [20, 28])
}

fn saved_indicator<'a>(saved: bool) -> Element<'a, Message> {
    text("Saved").size(14).color(Color { a: if saved { 1.0 } else { 0.0 }, ..theme::GREEN }).into()
}

fn java_page<'a>(v: &View<'a>) -> Element<'a, Message> {
    let gb = v.prefs.max_memory_mb as f32 / 1024.0;
    column![
        card(
            column![
                text("Java Path").size(20).color(theme::TEXT),
                text_input("Auto-detect (Leave empty for default)", "").size(16).padding([12, 16]).style(theme::big_input),
            ]
            .spacing(16),
            32,
        ),
        card(
            column![
                row![
                    text("Allocated RAM").size(20).color(theme::TEXT),
                    space::horizontal(),
                    text(format!("{gb:.1} GB")).size(22).font(theme::BOLD).color(theme::TEXT),
                ]
                .align_y(Alignment::Center),
                text("4–6 GB suits most modded setups. More is not faster - oversized heaps make garbage collection pauses worse.")
                    .size(13)
                    .color(theme::TEXT_MUTED),
                space::vertical().height(4),
                slider(1024..=16384u32, v.prefs.max_memory_mb, |m| Message::Edit(Edit::Memory(m)))
                    .step(512u32)
                    .on_release(Message::Edit(Edit::CommitMemory))
                    .style(theme::white_slider),
                row![
                    text("1 GB").size(12).color(theme::TEXT_MUTED),
                    space::horizontal(),
                    text("16 GB").size(12).color(theme::TEXT_MUTED),
                ],
            ]
            .spacing(8),
            32,
        ),
        card(
            column![
                text("JVM Arguments").size(20).color(theme::TEXT),
                text_input("-XX:+UseG1GC -XX:MaxGCPauseMillis=50", &v.prefs.java_args)
                    .on_input(|t| Message::Edit(Edit::JavaArgs(t)))
                    .size(15)
                    .font(theme::MONO)
                    .padding([12, 16])
                    .style(theme::big_input),
                text("Added before -Xmx. Leave empty unless you know what you're changing.").size(13).color(theme::TEXT_MUTED),
            ]
            .spacing(12),
            32,
        ),
        toggle_row("Hacker mode", "Become mrrobot", v.prefs.hacker_mode, Edit::Hacker),
        saved_indicator(v.saved),
    ]
    .spacing(24)
    .into()
}


const ACCENTS: [&str; 8] = ["#d99a4e", "#ef6b4a", "#e86a9a", "#a78bfa", "#5aa9f0", "#2dd4bf", "#9bd44a", "#c8ccd4"];
const BACKGROUNDS: [&str; 6] = ["#0d0e11", "#15171d", "#0f1722", "#1a1206", "#160f1f", "#0e1a14"];
const PANELS: [&str; 6] = ["#101114", "#1a1b1f", "#0f1722", "#1a1206", "#160f1f", "#0e1a14"];

fn look(a: Appearance) -> Message {
    Message::Edit(Edit::Look(a))
}

fn section<'a>(title: &'a str, blurb: &'a str) -> Element<'a, Message> {
    column![
        text(title).size(20).font(theme::BOLD).color(theme::TEXT),
        text(blurb).size(13).color(theme::TEXT_MUTED),
    ]
    .spacing(2)
    .into()
}

fn label<'a>(s: &'a str) -> iced::widget::Text<'a> {
    text(s).size(14).font(theme::MEDIUM).color(theme::TEXT).width(Length::Fixed(140.0))
}

/// One labelled setting line inside a card.
fn line<'a>(name: &'a str, control: impl Into<Element<'a, Message>>) -> Element<'a, Message> {
    row![label(name), control.into()].spacing(12).align_y(Alignment::Center).into()
}

fn divider<'a>() -> Element<'a, Message> {
    container(space::horizontal().height(1)).width(Fill).style(theme::flat(Color { a: 0.06, ..theme::TEXT })).into()
}

/// Preset swatches plus a hex field. `get`/`put` read and write the colour field being edited.
fn color_picker<'a>(a: &Appearance, presets: &'static [&'static str], get: fn(&Appearance) -> &String, put: fn(&mut Appearance, String)) -> Element<'a, Message> {
    let current = get(a).trim().to_ascii_lowercase();
    let mut swatches = row![].spacing(6).align_y(Alignment::Center);
    for hex in presets {
        let c = theme::parse_hex(hex).unwrap_or(Color::BLACK);
        let mut next = a.clone();
        put(&mut next, hex.to_string());
        swatches = swatches.push(
            button(space::horizontal().width(0))
                .width(22)
                .height(22)
                .padding(0)
                .style(theme::swatch(c, current == *hex))
                .on_press(look(next)),
        );
    }
    let base = a.clone();
    let field = text_input("#rrggbb", get(a))
        .on_input(move |t| {
            let mut n = base.clone();
            put(&mut n, t.chars().filter(|c| *c == '#' || c.is_ascii_hexdigit()).take(7).collect());
            look(n)
        })
        .size(13)
        .font(theme::MONO)
        .padding([5, 8])
        .width(Length::Fixed(88.0))
        .style(theme::lx_input);
    let valid = theme::parse_hex(get(a)).is_some();
    let mut r = row![swatches, field].spacing(12).align_y(Alignment::Center);
    if !valid {
        r = r.push(text("Invalid").size(12).color(theme::RED_SOFT));
    }
    r.into()
}

/// A slider row. `set` writes the value; dragging previews live and saves on release.
fn look_slider<'a>(a: &Appearance, name: &'a str, range: std::ops::RangeInclusive<f32>, step: f32, value: f32, shown: String, set: fn(&mut Appearance, f32)) -> Element<'a, Message> {
    let base = a.clone();
    let s = slider(range, value, move |x| {
        let mut n = base.clone();
        set(&mut n, x);
        Message::Edit(Edit::LookLive(n))
    })
    .step(step)
    .on_release(Message::Edit(Edit::CommitMemory))
    .style(theme::accent_slider);
    row![label(name), s.width(Fill), text(shown).size(13).color(theme::TEXT_MUTED).width(Length::Fixed(48.0)).align_x(Alignment::End)]
        .spacing(12)
        .align_y(Alignment::Center)
        .into()
}

/// A small segmented control over string options.
fn segmented<'a>(a: &Appearance, options: &'static [(&'static str, &'static str)], current: &str, put: fn(&mut Appearance, String)) -> Element<'a, Message> {
    let mut r = row![].spacing(4);
    for (value, title) in options {
        let mut next = a.clone();
        put(&mut next, value.to_string());
        let on = current == *value;
        r = r.push(button(text(*title).size(13).font(theme::MEDIUM)).padding([5, 12]).style(theme::segment(on)).on_press(look(next)));
    }
    container(r).padding(3).style(theme::segment_track).into()
}

fn look_switch<'a>(a: &Appearance, on: bool, put: fn(&mut Appearance, bool)) -> Element<'a, Message> {
    let base = a.clone();
    toggler(on)
        .on_toggle(move |b| {
            let mut n = base.clone();
            put(&mut n, b);
            look(n)
        })
        .size(20)
        .style(theme::switch)
        .into()
}

fn reset_button<'a>(label: &'static str, msg: Message) -> Element<'a, Message> {
    button(text(label).size(13).font(theme::MEDIUM)).padding([6, 14]).style(theme::lx_button_ghost).on_press(msg).into()
}

fn launcher_page<'a>(v: &View<'a>) -> Element<'a, Message> {
    let a = &v.prefs.appearance;
    let gap = theme::dense(14.0, 10.0);

    let behaviour = card(
        column![
            switch_line(
                "Hide launcher while playing",
                "Minimises the launcher when the game starts and brings it back when it closes.",
                switch(v.prefs.close_launcher_on_play, Some(|b| Message::Edit(Edit::CloseOnPlay(b)))),
            ),
            divider(),
            switch_line(
                "Embedded Instance Manager",
                "Open the Instance Manager inside the main window. Turn off to open it in its own window.",
                switch(v.prefs.embedded_instance_manager, Some(|b| Message::Edit(Edit::EmbeddedManager(b)))),
            ),
            divider(),
            switch_line(
                "Disable Overview tab",
                "Hides the Overview tab in the Instance Manager.",
                switch(v.prefs.disable_instance_manager_overview, Some(|b| Message::Edit(Edit::DisableManagerOverview(b)))),
            ),
            divider(),
            switch_line(
                "Show news on home screen",
                "Show the two latest news cards in the bottom-left corner of the Play screen.",
                switch(v.prefs.show_home_news, Some(|b| Message::Edit(Edit::ShowHomeNews(b)))),
            ),
            divider(),
            switch_line(
                "Instance header at bottom",
                "Move the instance name and Launch buttons to the bottom of the Instance Manager.",
                switch(v.prefs.instance_manager_header_bottom, Some(|b| Message::Edit(Edit::ManagerHeaderBottom(b)))),
            ),
            divider(),
            switch_line(
                "Open Instance Manager when launching",
                "Playing from the Instances list also opens that instance's manager window.",
                switch(v.prefs.open_manager_on_launch, Some(|b| Message::Edit(Edit::OpenManagerOnLaunch(b)))),
            ),
            divider(),
            switch_line(
                "Start maximized",
                "Open the launcher maximized. Applies next time it starts.",
                switch(v.prefs.start_maximized, Some(|b| Message::Edit(Edit::StartMaximized(b)))),
            ),
            divider(),
            switch_line(
                "Mods page",
                "Show the Modrinth Mods tab in the sidebar.",
                switch(v.prefs.mods_page_enabled, Some(|b| Message::Edit(Edit::ModsPage(b)))),
            ),
        ]
        .spacing(gap),
        [20, 28],
    );

    // Reset keeps the in-game overrides; the in-game reset keeps the launcher look.
    let launcher_reset = {
        let d = Appearance::default();
        let mut n = a.clone();
        n.accent = d.accent;
        n.background = d.background;
        n.background_color = d.background_color;
        n.gradient_to = d.gradient_to;
        n.gradient_angle = d.gradient_angle;
        n.surface_opacity = d.surface_opacity;
        n.roundness = d.roundness;
        n.ui_scale = d.ui_scale;
        n.density = d.density;
        n.sidebar = d.sidebar;
        n.animations = d.animations;
        look(n)
    };
    let gradient = a.background == "gradient";
    let mut bg = column![line(
        "Background",
        segmented(a, &[("solid", "Solid"), ("gradient", "Gradient")], if gradient { "gradient" } else { "solid" }, |a, s| a.background = s),
    )]
    .spacing(gap);
    bg = bg.push(line(if gradient { "From" } else { "Colour" }, color_picker(a, &BACKGROUNDS, |a| &a.background_color, |a, s| a.background_color = s)));
    if gradient {
        bg = bg.push(line("To", color_picker(a, &BACKGROUNDS, |a| &a.gradient_to, |a, s| a.gradient_to = s)));
        bg = bg.push(look_slider(a, "Angle", 0.0..=360.0, 15.0, a.gradient_angle as f32, format!("{}°", a.gradient_angle), |a, x| a.gradient_angle = x.round() as u32));
    }

    let appearance = card(
        column![
            row![section("Launcher look", "Changes apply instantly."), space::horizontal(), reset_button("Reset to default", launcher_reset)]
                .align_y(Alignment::Center),
            line("Accent colour", color_picker(a, &ACCENTS, |a| &a.accent, |a, s| a.accent = s)),
            divider(),
            bg,
            divider(),
            look_slider(a, "Panel opacity", 0.0..=2.0, 0.05, a.surface_opacity, format!("{:.0}%", a.surface_opacity * 100.0), |a, x| a.surface_opacity = x),
            look_slider(a, "Corner roundness", 0.0..=2.0, 0.05, a.roundness, format!("{:.0}%", a.roundness * 100.0), |a, x| a.roundness = x),
            look_slider(a, "Text size", 0.85..=1.25, 0.05, a.ui_scale, format!("{:.0}%", a.ui_scale * 100.0), |a, x| a.ui_scale = x),
            divider(),
            line("Density", segmented(a, &[("comfortable", "Comfortable"), ("compact", "Compact")], if a.density == "compact" { "compact" } else { "comfortable" }, |a, s| a.density = s)),
            line("Sidebar", segmented(a, &[("full", "Normal"), ("compact", "Compact")], if a.sidebar == "compact" { "compact" } else { "full" }, |a, s| a.sidebar = s)),
            line("Animations", look_switch(a, a.animations, |a, b| a.animations = b)),
        ]
        .spacing(gap),
        [20, 28],
    );

    column![behaviour, appearance, companion_card(a, gap), saved_indicator(v.saved)].spacing(16).into()
}

fn companion_card<'a>(a: &Appearance, gap: f32) -> Element<'a, Message> {
    let companion_reset = {
        let d = Appearance::default();
        let mut n = a.clone();
        n.companion_match = d.companion_match;
        n.companion_accent = d.companion_accent;
        n.companion_panel = d.companion_panel;
        n.companion_opacity = d.companion_opacity;
        n.companion_radius = d.companion_radius;
        n.companion_backdrop = d.companion_backdrop;
        n.companion_animations = d.companion_animations;
        n.companion_font_scale = d.companion_font_scale;
        look(n)
    };
    let mut controls = column![
        switch_line(
            "Match launcher theme",
            "In-game menus use the launcher's accent, panels and corners.",
            look_switch(a, a.companion_match, |a, b| a.companion_match = b),
        ),
        line("Menu backdrop", look_switch(a, a.companion_backdrop, |a, b| a.companion_backdrop = b)),
    ]
    .spacing(gap)
    .width(Fill);
    if !a.companion_match {
        controls = controls
            .push(divider())
            .push(column![label("Accent colour"), color_picker(a, &ACCENTS, |a| &a.companion_accent, |a, s| a.companion_accent = s)].spacing(6))
            .push(column![label("Panel colour"), color_picker(a, &PANELS, |a| &a.companion_panel, |a, s| a.companion_panel = s)].spacing(6))
            .push(look_slider(a, "Panel opacity", 0.0..=1.0, 0.05, a.companion_opacity, format!("{:.0}%", a.companion_opacity * 100.0), |a, x| a.companion_opacity = x))
            .push(look_slider(a, "Corner radius", 0.0..=16.0, 1.0, a.companion_radius as f32, format!("{}px", a.companion_radius), |a, x| a.companion_radius = x.round() as u32))
            .push(look_slider(a, "Font scale", 0.8..=1.3, 0.05, a.companion_font_scale, format!("{:.0}%", a.companion_font_scale * 100.0), |a, x| a.companion_font_scale = x))
            .push(line("Animations", look_switch(a, a.companion_animations, |a, b| a.companion_animations = b)));
    }
    card(
        column![
            row![section("In-game (Companion mod)", "Applied when a Leather instance launches."), space::horizontal(), reset_button("Reset", companion_reset)]
                .align_y(Alignment::Center),
            row![controls, companion_preview(&a.companion_theme())].spacing(20).align_y(Alignment::Start),
        ]
        .spacing(gap),
        [20, 28],
    )
}

/// A mock of Leather Companion's menu in the resolved in-game theme.
fn companion_preview<'a>(t: &leather_core::CompanionTheme) -> Element<'a, Message> {
    let accent = theme::parse_hex(&t.accent).unwrap_or(theme::BRAND);
    let panel = theme::parse_hex(&t.panel).unwrap_or(Color::BLACK);
    let (op, rad, fs) = (t.opacity, t.radius as f32, t.font_scale);
    let module = container(
        row![
            column![
                text("Keystrokes").size(13.0 * fs).font(theme::BOLD).color(theme::TEXT),
                text("Shows WASD and clicks").size(10.5 * fs).color(theme::TEXT_MUTED),
            ]
            .spacing(2)
            .width(Fill),
            toggler(true).size(16).style(move |_, _| iced::widget::toggler::Style {
                background: iced::Background::Color(accent),
                background_border_width: 0.0,
                background_border_color: Color::TRANSPARENT,
                foreground: iced::Background::Color(theme::ink_on(accent)),
                foreground_border_width: 0.0,
                foreground_border_color: Color::TRANSPARENT,
                text_color: None,
                border_radius: None,
                padding_ratio: 0.12,
            }),
        ]
        .spacing(8)
        .align_y(Alignment::Center),
    )
    .padding(10)
    .style(move |_| container::Style {
        background: Some(iced::Background::Color(Color { a: 0.06, ..Color::WHITE })),
        border: iced::Border { color: Color { a: 0.08, ..Color::WHITE }, width: 1.0, radius: (rad * 0.75).into() },
        ..Default::default()
    });
    let tab = |name: &'static str, on: bool| {
        container(text(name).size(11.0 * fs).font(theme::MEDIUM).color(if on { theme::ink_on(accent) } else { theme::TEXT_MUTED }))
            .padding([3, 8])
            .style(move |_| container::Style {
                background: on.then_some(iced::Background::Color(accent)),
                border: iced::border::rounded(rad * 0.6),
                ..Default::default()
            })
    };
    let menu = container(
        column![
            row![text("Leather").size(15.0 * fs).font(theme::EXTRA_BOLD).color(accent), space::horizontal(), text("ESC").size(10).color(theme::TEXT_MUTED)]
                .align_y(Alignment::Center),
            row![tab("Modules", true), tab("HUD", false), tab("Cosmetics", false)].spacing(4),
            module,
        ]
        .spacing(10),
    )
    .padding(12)
    .width(Fill)
    .style(move |_| container::Style {
        background: Some(iced::Background::Color(Color { a: op, ..panel })),
        border: iced::Border { color: Color { a: 0.1, ..Color::WHITE }, width: 1.0, radius: rad.into() },
        ..Default::default()
    });
    let backdrop = t.backdrop;
    column![
        text("Preview").size(12).font(theme::MEDIUM).color(theme::TEXT_MUTED),
        container(menu).padding(14).width(Fill).style(move |_| container::Style {
            // A stand-in for the game world behind the menu, dimmed when the backdrop is on.
            background: Some(iced::Background::Gradient(
                iced::gradient::Linear::new(iced::Radians(2.4))
                    .add_stop(0.0, if backdrop { Color::from_rgb(0.10, 0.14, 0.18) } else { Color::from_rgb(0.32, 0.52, 0.72) })
                    .add_stop(1.0, if backdrop { Color::from_rgb(0.08, 0.11, 0.07) } else { Color::from_rgb(0.30, 0.50, 0.24) })
                    .into(),
            )),
            border: iced::border::rounded(8),
            ..Default::default()
        }),
    ]
    .spacing(6)
    .width(Length::Fixed(240.0))
    .into()
}

fn logs_page<'a>(v: &View<'a>) -> Element<'a, Message> {
    let btn = |label: &'static str, msg: Message, danger: bool| {
        button(text(label).size(14).font(theme::BOLD)).padding([8, 16]).style(theme::soft_button(danger)).on_press(msg)
    };
    let placeholder = if v.prefs.logging_enabled {
        "No entries yet. Logging starts with the next launcher action."
    } else {
        "Logging is off. Enable it above, then reproduce the problem and come back here."
    };
    let shown = if v.log_text.is_empty() { placeholder } else { v.log_text };
    column![
        toggle_row(
            "Enable launcher logs",
            "Writes launcher and sign-in events to a file so we can diagnose problems. Off by default; nothing is recorded while disabled.",
            v.prefs.logging_enabled,
            Edit::Logging,
        ),
        card(
            row![
                text(if v.log_path.is_empty() { "logs/launcher.log" } else { v.log_path })
                    .size(12)
                    .font(theme::MONO)
                    .color(theme::TEXT_MUTED)
                    .width(Fill),
                btn("Refresh", Message::RefreshLogs, false),
                btn("Open folder", Message::OpenLogFolder, false),
                btn("Clear", Message::ClearLogs, true),
            ]
            .spacing(12)
            .align_y(Alignment::Center),
            [16, 20],
        ),
        container(
            crate::smooth_scroll::smooth(
                scrollable(text(shown).size(12).font(theme::MONO).color(Color::from_rgb(0.812, 0.824, 0.839)).width(Fill))
                    .direction(scrollable::Direction::Vertical(scrollable::Scrollbar::new().width(8).scroller_width(6).margin(0)))
                    .style(theme::scroll)
                    .width(Fill)
                    .height(Fill),
            )
        )
        .padding(16)
        .width(Fill)
        .height(Fill)
        .style(theme::log_box),
    ]
    .spacing(16)
    .height(Fill)
    .into()
}

fn note<'a>(content: impl Into<Element<'a, Message>>, tint: Option<Color>) -> Element<'a, Message> {
    container(content.into())
        .padding([14, 18])
        .width(Fill)
        .style(move |_| container::Style {
            border: iced::Border { color: tint.unwrap_or(Color { a: 0.08, ..Color::WHITE }), width: 1.0, radius: iced::border::radius(8) },
            ..Default::default()
        })
        .into()
}

fn beta_page<'a>(v: &View<'a>) -> Element<'a, Message> {
    let windows = cfg!(target_os = "windows");
    let blurb = if windows { "Launch Minecraft in borderless windowed mode for Discord's overlay." } else { "Windows-only feature." };
    let toggle = switch(v.prefs.discord_overlay_enabled, windows.then_some((|b| Message::Edit(Edit::DiscordOverlay(b))) as fn(bool) -> Message));
    column![
        card(switch_line("Enforce Discord Overlay", blurb, toggle), [20, 28]),
        note(text("If the overlay still does not appear, open Discord Settings > Registered Games and register the Minecraft process.").size(13).color(theme::TEXT_MUTED), None),
    ]
    .spacing(12)
    .into()
}

fn public_dev_page<'a>(v: &View<'a>) -> Element<'a, Message> {
    let blurb = "Draw the launcher on your GPU (wgpu) for smoother scrolling and animations. Turn off to use CPU rendering (tiny-skia) for lower RAM usage. Restarts the launcher.";
    let toggle = switch(v.prefs.gpu_rendering, v.gpu_available.then_some((|b| Message::Edit(Edit::GpuRendering(b))) as fn(bool) -> Message));
    let mut col = column![card(switch_line("GPU rendering", blurb, toggle), [20, 28])]
    .spacing(12);
    if !v.gpu_error.is_empty() {
        col = col.push(note(text(v.gpu_error).size(13).color(Color::from_rgb(0.988, 0.647, 0.647)), Some(Color { r: 0.937, g: 0.267, b: 0.267, a: 0.4 })));
    }
    col.push(note(
        text("Public Dev features are still being tested. If the launcher opens blank after turning this on, start it with LEATHER_SOFTWARE_RENDERING=1 and turn it back off.").size(13).color(theme::TEXT_MUTED),
        None,
    ))
    .into()
}

fn updates_page<'a>(v: &View<'a>) -> Element<'a, Message> {
    if std::env::var_os("FLATPAK_ID").is_some() {
        return card(
            column![
                text("Updates are managed by Flatpak").size(20).color(theme::TEXT),
                text("Use your software center or `flatpak update` to install new Leather Client releases.").color(theme::TEXT_MUTED),
            ]
            .spacing(8),
            32,
        );
    }
    let u = v.updates;
    let check = {
        let b = button(
            row![
                icons::refresh(16.0, if u.checking { theme::TEXT_MUTED } else { Color::BLACK }),
                text(if u.checking { "Checking..." } else { "Check for Updates" }).size(14).font(theme::SEMIBOLD),
            ]
            .spacing(8)
            .align_y(Alignment::Center),
        )
        .padding([8, 16])
        .style(move |_, _| button::Style {
            background: Some(iced::Background::Color(if u.checking { Color { a: 0.1, ..Color::WHITE } } else { Color::WHITE })),
            text_color: if u.checking { theme::TEXT_MUTED } else { Color::BLACK },
            border: iced::border::rounded(6),
            ..Default::default()
        });
        if u.checking || u.installing { b } else { b.on_press(Message::CheckUpdate) }
    };
    let mut client = column![row![
        column![
            text("Client Updates").size(20).color(theme::TEXT),
            row![text("Current Version: ").size(14).color(theme::TEXT_MUTED), text(format!("v{}", env!("CARGO_PKG_VERSION"))).size(14).font(theme::BOLD).color(Color::from_rgb(0.655, 0.545, 0.980))],
        ]
        .spacing(4)
        .width(Fill),
        check,
    ]
    .align_y(Alignment::Center)]
    .spacing(16);
    if !u.status.is_empty() {
        client = client.push(container(text(u.status.as_str()).size(14).color(theme::TEXT)).padding([12, 16]).width(Fill).style(theme::flat_card(Color { a: 0.05, ..Color::WHITE })));
    }
    if let Some(up) = &u.available {
        let install = button(text(if u.installing { "Installing..." } else { "Install Update & Restart" }).size(14).font(theme::BOLD).color(Color::BLACK))
            .padding([10, 20])
            .style(|_, _| button::Style {
                background: Some(iced::Background::Color(Color::from_rgb(0.655, 0.545, 0.980))),
                text_color: Color::BLACK,
                border: iced::border::rounded(6),
                ..Default::default()
            });
        let install = if u.installing { install } else { install.on_press(Message::InstallUpdate) };
        client = client.push(
            container(
                column![
                    text(format!("New Version Available: v{}", up.version.trim_start_matches('v'))).size(18).color(Color::from_rgb(0.769, 0.710, 0.992)),
                    text(up.notes.as_str()).size(14).color(theme::TEXT_MUTED),
                    install,
                ]
                .spacing(10),
            )
            .padding(20)
            .width(Fill)
            .style(|_| container::Style {
                background: Some(iced::Background::Color(Color { r: 0.655, g: 0.545, b: 0.980, a: 0.1 })),
                border: iced::Border { color: Color { r: 0.655, g: 0.545, b: 0.980, a: 0.3 }, width: 1.0, radius: iced::border::radius(10) },
                ..Default::default()
            }),
        );
    }
    column![
        card(client, 32),
        card(
            row![
                column![
                    text("Auto-Update Launcher").size(20).color(theme::TEXT),
                    text("Automatically download and install new launcher updates on startup.").color(theme::TEXT_MUTED),
                ]
                .spacing(8)
                .width(Fill),
                switch(true, None),
            ]
            .align_y(Alignment::Center),
            32,
        ),
    ]
    .spacing(24)
    .into()
}

fn instances_page<'a>(v: &View<'a>) -> Element<'a, Message> {
    card(
        column![
            text("Instance Storage Folder").size(20).color(theme::TEXT),
            row![
                text_input("", &format!("{}/instances", v.launcher_dir)).size(16).padding([12, 16]).style(theme::big_input).width(Fill),
                button(text("Browse").size(14).font(theme::BOLD)).padding([12, 24]).style(theme::soft_button(false)),
            ]
            .spacing(12),
        ]
        .spacing(16),
        32,
    )
}

fn sub_nav<'a>(current: SubTab) -> Element<'a, Message> {
    let tabs = SubTab::ALL.iter().fold(column![].spacing(theme::dense(8.0, 4.0)), |c, tab| {
        let on = *tab == current;
        c.push(
            button(
                row![
                    tab.icon(if on { theme::TEXT } else { theme::TEXT_MUTED }),
                    text(tab.label()).size(16).font(if on { theme::BOLD } else { theme::REGULAR }),
                ]
                .spacing(12)
                .align_y(Alignment::Center),
            )
            .width(Fill)
                .padding(iced::Padding { top: theme::dense(12.0, 8.0), bottom: theme::dense(12.0, 8.0), left: 16.0, right: 16.0 })
                .style(theme::nav_item(on))
                .on_press(Message::SettingsTab(*tab)),
        )
    });
    container(tabs).width(Length::Fixed(180.0)).into()
}

fn back_home_button<'a>(tab: crate::Tab) -> Element<'a, Message> {
    button(
        row![icons::chevron_left(16.0, theme::TEXT_MUTED), text("Back to Home").size(14).font(theme::MEDIUM)]
            .spacing(8)
            .align_y(Alignment::Center),
    )
    .padding([8, 12])
    .style(theme::outline_button)
    .on_press(Message::TabSelected(tab))
    .into()
}

fn relogin_button<'a>() -> Element<'a, Message> {
    button(icons::refresh(15.0, theme::TEXT))
        .padding(6)
        .style(theme::plain_icon_button)
        .on_press(Message::StartMicrosoft)
        .into()
}

fn avatar<'a>(acc: &Account, avatars: &'a HashMap<String, image::Handle>) -> Element<'a, Message> {
    match avatars.get(&acc.id) {
        Some(h) => image(h.clone()).width(24).height(24).into(),
        None => container(space::horizontal()).width(24).height(24).style(theme::avatar_placeholder).into(),
    }
}

fn accounts_panel<'a>(v: &View<'a>) -> Element<'a, Message> {
    let header = container(
        row![
            space::horizontal().width(40),
            text("Username").size(14).font(theme::BOLD).width(Fill),
            text("Type").size(14).font(theme::BOLD).width(100),
            text("Status").size(14).font(theme::BOLD).width(100),
        ],
    )
    .padding([8, 12])
    .width(Fill)
    .style(theme::flat(Color { a: 0.05, ..theme::TEXT }));

    let mut rows = column![];
    for acc in v.accounts {
        let is_selected = v.selected == Some(acc.id.as_str());
        let is_active = v.active == Some(acc.id.as_str());
        let expired = acc.needs_relogin;
        let fade = if expired { 0.45 } else { 1.0 };

        let mut name = row![text(acc.username.clone())
            .size(16)
            .font(if is_selected || is_active { theme::BOLD } else { theme::REGULAR })
            .color(Color { a: fade, ..theme::TEXT })]
        .spacing(8)
        .align_y(Alignment::Center);
        if is_active {
            name = name.push(
                container(text("Active").size(10).font(theme::BOLD).color(Color::BLACK))
                    .padding([2, 6])
                    .style(|_| container::Style {
                        background: Some(iced::Background::Color(Color::WHITE)),
                        border: iced::border::rounded(4),
                        ..Default::default()
                    }),
            );
        }

        let mut line = row![
            container(avatar(acc, v.avatars)).width(40).center_x(40),
            container(name).width(Fill),
            text(if acc.account_type == "msa" { "MSA" } else { "Offline" })
                .size(13)
                .color(Color { a: fade, ..theme::TEXT_MUTED })
                .width(100),
            text(if expired { "Expired" } else { "Ready" })
                .size(13)
                .color(if expired { theme::RED_SOFT } else { theme::GREEN })
                .width(100),
        ]
        .align_y(Alignment::Center);
        if expired {
            line = line.push(relogin_button());
        }

        rows = rows.push(
            button(line)
                .width(Fill)
                .padding([8, 12])
                .style(theme::account_row(is_selected, false))
                .on_press(if expired { Message::StartMicrosoft } else { Message::SelectAccount(acc.id.clone()) }),
        );
        rows = rows.push(container(space::horizontal().height(1)).width(Fill).style(theme::flat(Color { a: 0.05, ..theme::TEXT })));
    }
    let list: Element<'a, Message> = if v.accounts.is_empty() {
        container(text("No accounts added.").color(theme::TEXT_MUTED)).padding(32).center_x(Fill).into()
    } else {
        crate::smooth_scroll::smooth(
            scrollable(rows)
                .direction(scrollable::Direction::Vertical(scrollable::Scrollbar::new().width(8).scroller_width(6).margin(0)))
                .style(theme::scroll)
                .height(Fill),
        )
    };
    let left = container(column![header, list]).width(Fill).height(Fill).style(theme::settings_list).clip(true);

    let small = |label: &'static str, msg: Option<Message>| {
        let b = button(text(label).size(13).font(theme::MEDIUM).center().width(Fill))
            .width(Fill)
            .padding(8)
            .style(theme::outline_button);
        match msg {
            Some(m) => b.on_press(m),
            None => b,
        }
    };

    let can_set_active = v.selected.is_some() && v.selected != v.active;
    let set_active = button(
        text(if v.selected.is_some() && v.selected == v.active { "Active" } else { "Set Active" })
            .size(13)
            .font(theme::BOLD)
            .center()
            .width(Fill),
    )
    .width(Fill)
    .padding([8, 12])
    .style(theme::set_active_button(can_set_active));
    let set_active = match (can_set_active, v.selected) {
        (true, Some(id)) => set_active.on_press(Message::SetActiveAccount(id.to_string())),
        _ => set_active,
    };
    let remove = button(text("Remove").size(13).font(theme::BOLD).center().width(Fill))
        .width(Fill)
        .padding([8, 12])
        .style(theme::remove_button(v.selected.is_some()));
    let remove = match v.selected {
        Some(id) => remove.on_press(Message::RemoveAccount(id.to_string())),
        None => remove,
    };

    // Offline/cracked accounts bind their custom skin to the linked Leather Network identity, so
    // changing it only makes sense while signed in with Discord as that same identity. Online
    // accounts upload straight to Mojang and don't need Leather Network.
    let can_change_skin = match v.active.and_then(|id| v.accounts.iter().find(|a| a.id == id)) {
        Some(a) if a.account_type == "msa" || a.account_type == "microsoft" => true,
        Some(a) => {
            v.network_signed_in
                && v.linked.map_or(false, |(name, ty)| {
                    name.eq_ignore_ascii_case(&a.username) && (ty == "cracked" || ty == "offline")
                })
        }
        None => false,
    };
    let change_skin = {
        let b = button(text("Change skin").size(13).font(theme::BOLD).center().width(Fill))
            .width(Fill)
            .padding([8, 12])
            .style(theme::set_active_button(can_change_skin));
        if can_change_skin {
            b.on_press(Message::Skin(crate::skin::Msg::Open))
        } else {
            b
        }
    };

    let mut right_col = column![
        container(
            column![
                small(
                    if v.polling_msa { "Waiting..." } else { "Add Microsoft" },
                    if v.polling_msa { None } else { Some(Message::StartMicrosoft) }
                ),
                small("Add Offline", Some(Message::AddOfflinePrompt)),
            ]
            .spacing(8)
        )
        .padding(4),
        container(space::horizontal().height(1)).width(Fill).style(theme::flat(Color { a: 0.1, ..theme::TEXT })),
        set_active,
        change_skin,
        remove,
    ]
    .spacing(8)
    .width(160);
    if !v.skin.notice.is_empty() {
        let c = if v.skin.notice_ok { theme::GREEN } else { theme::RED_SOFT };
        right_col = right_col.push(text(v.skin.notice.as_str()).size(11).color(c).width(Fill));
    }

    row![left, right_col].spacing(16).height(Fill).into()
}

pub fn view<'a>(v: View<'a>) -> Element<'a, Message> {
    let body: Element<'a, Message> = match v.sub {
        SubTab::Accounts => accounts_panel(&v),
        SubTab::Java => crate::smooth_scroll::smooth(
            scrollable(java_page(&v)).direction(scrollable::Direction::Vertical(scrollable::Scrollbar::new().width(8).scroller_width(6).margin(0))).style(theme::scroll).height(Fill),
        ),
        SubTab::Launcher => crate::smooth_scroll::smooth(
            scrollable(container(launcher_page(&v)).padding(iced::Padding { right: 14.0, ..Default::default() }))
                .direction(scrollable::Direction::Vertical(scrollable::Scrollbar::new().width(8).scroller_width(6).margin(0)))
                .style(theme::scroll)
                .height(Fill),
        ),
        SubTab::Logs => logs_page(&v),
        SubTab::Instances => instances_page(&v),
        SubTab::Beta => beta_page(&v),
        SubTab::PublicDev => public_dev_page(&v),
        SubTab::Updates => updates_page(&v),
    };
    container(
        column![
            row![back_home_button(crate::Tab::Play), text("Settings").size(32).font(theme::BOLD).color(theme::TEXT)]
                .spacing(16)
                .align_y(Alignment::Center),
            space::vertical().height(theme::dense(24.0, 12.0)),
            row![sub_nav(v.sub), body].spacing(24).height(Fill),
        ]
        .height(Fill),
    )
    .padding(theme::dense(40.0, 24.0))
    .width(Fill)
    .height(Fill)
    .into()
}

/// Centered dialog on a dimmed backdrop; swallows clicks so the page underneath stays inert.
/// Clicking the backdrop emits `dismiss` when set.
pub fn modal<'a>(content: impl Into<Element<'a, Message>>, dismiss: Option<Message>) -> Element<'a, Message> {
    let backdrop = container(space::horizontal())
        .width(Fill)
        .height(Fill)
        .style(theme::flat(Color { a: 0.8, ..Color::BLACK }));
    let mut backdrop = mouse_area(backdrop);
    if let Some(msg) = dismiss {
        backdrop = backdrop.on_press(msg);
    }
    let card = iced::widget::opaque(container(container(content.into()).style(theme::modal_card).padding(32).max_width(640)));
    iced::widget::opaque(iced::widget::stack![backdrop, container(card).center(Fill)])
}

pub fn msa_modal<'a>(code: &'a leather_core::DeviceCodeResponse, copied: bool) -> Element<'a, Message> {
    modal(
        column![
            text("Microsoft Login").size(24).font(theme::BOLD).color(theme::TEXT),
            text(code.message.as_str()).size(16).color(theme::TEXT_MUTED).align_x(Alignment::Center),
            container(
                row![
                    text(code.user_code.as_str()).size(32).font(theme::BOLD).color(theme::TEXT),
                    button(if copied { icons::check_circle(18.0, theme::GREEN) } else { icons::copy(18.0, theme::TEXT) })
                        .padding(6)
                        .style(theme::plain_icon_button)
                        .on_press(Message::CopyCode(code.user_code.clone())),
                ]
                .spacing(14)
                .align_y(Alignment::Center)
            )
            .padding(16)
            .center_x(Fill)
            .style(theme::flat(Color { a: 0.5, ..Color::BLACK })),
            button(text(format!("Click here to open {}", code.verification_uri)).size(14).color(theme::GREEN))
                .padding(0)
                .style(|_, _| button::Style::default())
                .on_press(Message::OpenUrl(code.verification_uri.clone())),
            text("Waiting for you to complete login in your browser...").size(14).color(theme::TEXT_MUTED),
            button(text("Cancel").size(14))
                .padding([8, 24])
                .style(theme::outline_button)
                .on_press(Message::CancelMicrosoft),
        ]
        .spacing(20)
        .align_x(Alignment::Center),
        Some(Message::CancelMicrosoft),
    )
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum PromptAction {
    AddOffline,
    DeleteNetworkAccount,
}

pub struct Prompt {
    pub action: PromptAction,
    pub must_match: Option<&'static str>,
    pub title: &'static str,
    pub message: &'static str,
    pub placeholder: &'static str,
    pub confirm_label: &'static str,
    pub text: String,
}

pub fn prompt_modal<'a>(p: &'a Prompt) -> Element<'a, Message> {
    modal(
        column![
            text(p.title).size(20).font(theme::BOLD).color(theme::TEXT),
            text(p.message).size(14).color(theme::TEXT_MUTED),
            text_input(p.placeholder, &p.text)
                .on_input(Message::PromptChanged)
                .on_submit(Message::PromptConfirm)
                .size(14)
                .padding([9, 13])
                .style(theme::lx_input),
            row![
                button(text("Cancel").size(14)).padding([8, 20]).style(theme::outline_button).on_press(Message::PromptCancel),
                {
                    let ok = p.must_match.map_or(true, |m| p.text.trim() == m);
                    let b = button(text(p.confirm_label).size(14).font(theme::BOLD)).padding([8, 20]).style(theme::lx_button(true));
                    if ok { b.on_press(Message::PromptConfirm) } else { b }
                },
            ]
            .spacing(10),
        ]
        .spacing(14)
        .width(380),
        Some(Message::PromptCancel),
    )
}


pub fn confirm_modal<'a>(message: &'a str, yes_label: &'a str) -> Element<'a, Message> {
    modal(
        column![
            text(message).size(16).color(theme::TEXT),
            row![
                button(text("Cancel").size(14)).padding([8, 20]).style(theme::outline_button).on_press(Message::ConfirmNo),
                button(text(yes_label).size(14).font(theme::BOLD))
                    .padding([8, 20])
                    .style(theme::remove_button(true))
                    .on_press(Message::ConfirmYes),
            ]
            .spacing(10),
        ]
        .spacing(18)
        .width(380),
        Some(Message::ConfirmNo),
    )
}

pub fn notice_modal<'a>(message: &'a str) -> Element<'a, Message> {
    modal(
        column![
            text(message).size(16).color(theme::TEXT),
            row![space::horizontal(), button(text("OK").size(14).font(theme::BOLD)).padding([8, 24]).style(theme::lx_button(true)).on_press(Message::DismissNotice)],
        ]
        .spacing(18)
        .width(380),
        Some(Message::DismissNotice),
    )
}

static LEATHERTRUST_ICON: std::sync::OnceLock<iced::widget::image::Handle> = std::sync::OnceLock::new();

pub fn security_notice_modal<'a>(
    notice: &'a leather_core::updater::SecurityNotice,
    installing: bool,
    err: Option<&'a str>,
) -> Element<'a, Message> {
    let icon_handle = LEATHERTRUST_ICON
        .get_or_init(|| iced::widget::image::Handle::from_bytes(include_bytes!("../assets/leathertrust.png").as_slice()))
        .clone();

    let modal_bg = Color::from_rgb(0.086, 0.086, 0.106);   // #16161b
    let header_bg = Color::from_rgb(0.071, 0.071, 0.086);  // #121216
    let inset_bg = Color::from_rgb(0.063, 0.063, 0.078);   // #101014
    let border_col = Color::from_rgba(1.0, 1.0, 1.0, 0.10);
    let border_soft = Color::from_rgba(1.0, 1.0, 1.0, 0.06);
    let action_red = Color::from_rgb(0.788, 0.165, 0.212); // #c92a36
    let action_hover = Color::from_rgb(0.863, 0.208, 0.259);
    let link_blue = Color::from_rgb(0.353, 0.663, 0.941);  // #5aa9f0

    let headline = "Please install this security update right now.";
    let body = "A security vulnerability was found in your version of Leather Client. Please install this update right now to keep your account and computer safe. Click the advisory link below to read the full details of what happened.";

    // Header bar: [Red Leather icon] LeatherTrust - Security Update  |  vX -> vY
    let mut header_row = row![
        iced::widget::image(icon_handle).width(26).height(26),
        row![
            text("LeatherTrust").size(16).font(theme::BOLD).color(theme::TEXT),
            text(" - Security Update").size(16).color(theme::TEXT_MUTED),
        ]
        .align_y(Alignment::Center),
        space::horizontal(),
    ]
    .spacing(12)
    .align_y(Alignment::Center);

    if !notice.min_safe_version.trim().is_empty() {
        let ver_label = format!("v{} -> v{}", env!("CARGO_PKG_VERSION"), notice.min_safe_version.trim_start_matches('v'));
        header_row = header_row.push(
            container(text(ver_label).size(12).color(theme::TEXT_MUTED))
                .padding([4, 10])
                .style(move |_| container::Style {
                    background: Some(inset_bg.into()),
                    border: iced::Border { color: border_col, width: 1.0, radius: 6.0.into() },
                    ..Default::default()
                }),
        );
    }

    let header = container(header_row)
        .padding([16, 24])
        .width(Fill)
        .style(move |_| container::Style {
            background: Some(header_bg.into()),
            ..Default::default()
        });

    let divider = container(space::horizontal())
        .width(Fill)
        .height(1)
        .style(move |_| container::Style {
            background: Some(border_col.into()),
            ..Default::default()
        });

    let severity = if notice.severity.trim().is_empty() {
        "Critical"
    } else {
        notice.severity.as_str()
    };
    let affected = if notice.affected.trim().is_empty() {
        if notice.min_safe_version.trim().is_empty() {
            "Current version".to_string()
        } else {
            format!("Leather Client < v{}", notice.min_safe_version.trim_start_matches('v'))
        }
    } else {
        notice.affected.clone()
    };

    let muted_body = Color::from_rgb(0.76, 0.76, 0.81);
    let details_col = column![
        row![
            text("• ").size(13).color(theme::TEXT_MUTED),
            text("Severity: ").size(13).font(theme::BOLD).color(theme::TEXT),
            text(severity).size(13).color(muted_body),
        ],
        row![
            text("• ").size(13).color(theme::TEXT_MUTED),
            text("Affected: ").size(13).font(theme::BOLD).color(theme::TEXT),
            text(affected).size(13).color(muted_body),
        ],
        row![
            text("• ").size(13).color(theme::TEXT_MUTED),
            text("Your data: ").size(13).font(theme::BOLD).color(theme::TEXT),
            text("Instances, worlds, and mods stay untouched.").size(13).color(muted_body),
        ],
    ]
    .spacing(7);

    let mut body_col = column![
        text(headline).size(20).font(theme::BOLD).color(theme::TEXT),
        text(body).size(14).color(Color::from_rgb(0.72, 0.72, 0.77)),
        details_col,
    ]
    .spacing(14)
    .padding([22, 24]);

    if let Some(e) = err {
        body_col = body_col.push(text(e).size(12).color(action_hover));
    }

    // Footer: Advisory: LT-2026-001 (always links to {api_base}/security/<id>)  |  Nah id win  |  Install Now
    let advisory_el: Element<'a, Message> = if !notice.advisory_id.trim().is_empty() {
        let id = notice.advisory_id.trim();
        let label = format!("{id} ↗");
        let url = format!("{}/security/{id}", leather_core::api_base());
        let link = button(text(label).size(12).color(link_blue))
            .padding(0)
            .style(|_, _| button::Style {
                background: None,
                text_color: Color::from_rgb(0.353, 0.663, 0.941),
                ..Default::default()
            })
            .on_press(Message::OpenUrl(url));
        row![
            text("Advisory:").size(12).color(theme::TEXT_MUTED),
            link,
        ]
        .spacing(6)
        .align_y(Alignment::Center)
        .into()
    } else {
        space::horizontal().width(0).into()
    };

    let install_label = if installing { "Installing..." } else { "Install Now" };
    let install_btn = {
        let b = button(text(install_label).size(13).font(theme::BOLD).color(Color::WHITE))
            .padding([10, 22])
            .style(move |_, status| {
                let bg = match status {
                    button::Status::Hovered => action_hover,
                    button::Status::Disabled => Color::from_rgb(0.48, 0.12, 0.15),
                    _ => action_red,
                };
                button::Style {
                    background: Some(bg.into()),
                    text_color: Color::WHITE,
                    border: iced::Border { color: Color::from_rgba(1.0, 1.0, 1.0, 0.08), width: 1.0, radius: 7.0.into() },
                    ..Default::default()
                }
            });
        if installing { b } else { b.on_press(Message::InstallSecurityUpdate) }
    };

    let dismiss_btn = button(text("Nah id win").size(13).color(theme::TEXT_MUTED))
        .padding([10, 18])
        .style(theme::outline_button);
    let dismiss_btn = if installing { dismiss_btn } else { dismiss_btn.on_press(Message::DismissSecurityNotice) };

    let footer_divider = container(space::horizontal())
        .width(Fill)
        .height(1)
        .style(move |_| container::Style {
            background: Some(border_soft.into()),
            ..Default::default()
        });

    let footer = container(
        row![advisory_el, space::horizontal(), dismiss_btn, install_btn]
            .spacing(10)
            .align_y(Alignment::Center),
    )
    .padding([14, 24])
    .width(Fill)
    .style(|_| container::Style {
        background: Some(Color::from_rgba(0.0, 0.0, 0.0, 0.16).into()),
        ..Default::default()
    });

    let card = iced::widget::opaque(
        container(column![header, divider, body_col, footer_divider, footer])
            .width(720)
            .style(move |_| container::Style {
                background: Some(modal_bg.into()),
                border: iced::Border { color: border_col, width: 1.0, radius: 10.0.into() },
                ..Default::default()
            }),
    );
    let backdrop = container(space::horizontal())
        .width(Fill)
        .height(Fill)
        .style(|_| container::Style {
            background: Some(Color::from_rgba(0.0, 0.0, 0.0, 0.76).into()),
            ..Default::default()
        });

    iced::widget::opaque(iced::widget::stack![backdrop, container(card).center(Fill)])
}
