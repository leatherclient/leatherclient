//! Instance Manager window: log, version, mods, resource packs and shaderpacks for one instance.
use crate::{icons, smooth_scroll, theme, Message};
use iced::widget::{button, checkbox, column, container, image, mouse_area, row, scrollable, space, stack, text, text_input};
use iced::{window, Alignment, Color, ContentFit, Element, Fill, Length};
use leather_core::modrinth::{Hit, ModUpdate};
use leather_core::{Instance, ModInfo};
use std::collections::HashMap;

/// Maximum log lines retained in memory per manager window.
pub const MAX_LOG_LINES: usize = 5_000;
/// Maximum matching log lines turned into widgets per frame (the tail is what users watch).
const VISIBLE_LOG_CAP: usize = 500;

/// Zero-allocation ASCII case-insensitive substring check.
fn contains_icase(haystack: &str, needle: &str) -> bool {
    if needle.is_empty() {
        return true;
    }
    let h = haystack.as_bytes();
    let n = needle.as_bytes();
    if n.len() > h.len() {
        return false;
    }
    h.windows(n.len()).any(|w| w.eq_ignore_ascii_case(n))
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub enum Tab {
    Logs,
    #[default]
    Version,
    Mods,
    ResourcePacks,
    Shaders,
}

/// Which instance folder / Modrinth project type a browser works on.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Kind {
    Mods,
    ResourcePacks,
    Shaders,
}

impl Kind {
    pub fn folder(self) -> &'static str {
        match self {
            Kind::Mods => "mods",
            Kind::ResourcePacks => "resourcepacks",
            Kind::Shaders => "shaderpacks",
        }
    }
    pub fn project_type(self) -> &'static str {
        match self {
            Kind::Mods => "mod",
            Kind::ResourcePacks => "resourcepack",
            Kind::Shaders => "shader",
        }
    }
    fn title(self) -> &'static str {
        match self {
            Kind::Mods => "Mods",
            Kind::ResourcePacks => "Resource Packs",
            Kind::Shaders => "Shaderpacks",
        }
    }
    fn placeholder(self) -> &'static str {
        match self {
            Kind::Mods => "Search Modrinth...",
            Kind::ResourcePacks => "Search Resource Packs on Modrinth...",
            Kind::Shaders => "Search Shaderpacks on Modrinth (e.g. Complementary, BSL)...",
        }
    }
}

/// Name, version and icon read from inside a mod jar (see `leather_core::modmeta`).
#[derive(Debug, Clone, Default)]
pub struct FileMeta {
    pub name: Option<String>,
    pub version: Option<String>,
    pub icon: Option<image::Handle>,
}

impl From<leather_core::modmeta::ModMeta> for FileMeta {
    fn from(m: leather_core::modmeta::ModMeta) -> Self {
        Self { name: m.name, version: m.version, icon: m.icon.map(image::Handle::from_bytes) }
    }
}

/// Metadata is keyed by the enabled filename, so toggling a mod doesn't re-read its jar.
pub fn meta_key(filename: &str) -> &str {
    filename.strip_suffix(".disabled").unwrap_or(filename)
}

/// One installed-files list plus its Modrinth browser (the three tabs share this).
#[derive(Default)]
pub struct Files {
    pub installed: Vec<ModInfo>,
    pub selected: Option<String>,
    pub browsing: bool,
    pub filter: String,
    pub query: String,
    pub seq: u64,
    pub results: Vec<Hit>,
    pub searching: bool,
    pub error: Option<String>,
    pub downloading: Option<String>,
    pub icons: HashMap<String, image::Handle>,
    pub published: HashMap<String, Vec<String>>,
    pub meta: HashMap<String, FileMeta>,
}

/// The update picker: every mod with a newer version, ticked by default.
pub struct Updates {
    pub items: Vec<(ModUpdate, bool)>,
    pub filter: String,
    pub applying: bool,
}

pub struct State {
    pub window: window::Id,
    pub instance_id: String,
    pub tab: Tab,
    pub logs: Vec<String>,
    pub log_search: String,
    pub follow: bool,
    pub wrap: bool,
    pub color: bool,
    pub copied: bool,
    pub running: bool,
    pub launching: bool,
    pub installing: bool,
    pub progress: f32,
    /// Latest launch/install step ("Downloading Java 21... 40%"), shown while busy.
    pub step: Option<String>,
    /// Eased progress / shimmer while launching or installing.
    pub anim: crate::anim::Progress,
    pub notice: Option<String>,
    pub error: Option<String>,
    pub update_status: Option<String>,
    pub checking_updates: bool,
    /// Results of "Check for Updates", shown in place of the installed list until cancelled or applied.
    pub updates: Option<Updates>,
    pub mods: Files,
    pub packs: Files,
    pub shaders: Files,
}

impl State {
    pub fn new(window: window::Id, instance_id: String) -> Self {
        Self {
            window,
            instance_id,
            tab: Tab::Version,
            logs: Vec::new(),
            log_search: String::new(),
            follow: true,
            wrap: true,
            color: true,
            copied: false,
            running: false,
            launching: false,
            installing: false,
            progress: 0.0,
            step: None,
            anim: Default::default(),
            notice: None,
            error: None,
            update_status: None,
            checking_updates: false,
            updates: None,
            mods: Files::default(),
            packs: Files::default(),
            shaders: Files::default(),
        }
    }

    pub fn files(&self, k: Kind) -> &Files {
        match k {
            Kind::Mods => &self.mods,
            Kind::ResourcePacks => &self.packs,
            Kind::Shaders => &self.shaders,
        }
    }

    pub fn files_mut(&mut self, k: Kind) -> &mut Files {
        match k {
            Kind::Mods => &mut self.mods,
            Kind::ResourcePacks => &mut self.packs,
            Kind::Shaders => &mut self.shaders,
        }
    }
}

#[derive(Debug, Clone)]
pub enum Msg {
    Tab(Tab),
    Launch,
    Kill,
    OpenFolder(Option<&'static str>),
    LogSearch(String),
    Follow(bool),
    Wrap(bool),
    Color(bool),
    CopyLogs,
    CopiedReset,
    ClearLogs,
    OpenLogFolder,
    ChangeLoader(&'static str),
    // per-kind file lists
    Select(Kind, String),
    Filter(Kind, String),
    ToggleBrowse(Kind),
    ToggleEnabled(String),
    Remove(Kind),
    AddFile(Kind),
    FilePicked(Kind, Option<String>),
    Query(Kind, String),
    Results(Kind, u64, Result<Vec<Hit>, String>),
    Retry(Kind),
    EnableSelected,
    DisableSelected,
    Icon(Kind, String, Option<image::Handle>),
    Published(Kind, String, Vec<String>),
    Install(Kind, String),
    Installed(Kind, String, Result<(), String>),
    CheckUpdates,
    UpdatesFound(Result<Vec<ModUpdate>, String>),
    ToggleUpdate(String),
    ToggleAllUpdates(bool),
    UpdateFilter(String),
    CancelUpdates,
    ApplyUpdates,
    UpdatesApplied(usize, Vec<String>),
    ModMeta(Vec<(String, FileMeta)>),
    LaunchResult(Result<(), String>),
    DismissNotice,
    DismissError,
    Noop,
}


fn nav<'a>(win: window::Id, label: &'a str, icon: iced::widget::svg::Svg<'a>, tab: Tab, current: Tab) -> Element<'a, Message> {
    let on = tab == current;
    button(row![icon, text(label).size(14).font(theme::MEDIUM).wrapping(iced::widget::text::Wrapping::None)].spacing(10).align_y(Alignment::Center))
        .width(Fill)
        .padding([11, 14])
        .style(theme::modal_nav(on))
        .on_press(Message::Manager(win, Msg::Tab(tab)))
        .into()
}

#[derive(Clone, Copy, PartialEq, Eq)]
enum Look {
    Primary,
    Ghost,
}

/// `.lx-btn` (38px, 14px/600). `full` stretches it across a sidebar column.
fn lx<'a>(label: impl Into<String>, look: Look, full: bool, msg: Option<Message>) -> Element<'a, Message> {
    let enabled = msg.is_some();
    let ink = if look == Look::Primary { Color::from_rgb(0.102, 0.071, 0.024) } else { theme::TEXT };
    let mut t = text(label.into()).size(14).font(theme::BOLD).color(Color { a: if enabled { 1.0 } else { 0.45 }, ..ink });
    if full {
        t = t.center().width(Fill);
    }
    let b = button(t)
        .padding([9, 15])
        .height(38)
        .style(if look == Look::Primary { Box::new(theme::lx_button(true)) as Box<dyn Fn(&iced::Theme, button::Status) -> button::Style> } else { Box::new(theme::lx_button_ghost) });
    let b = if full { b.width(Fill) } else { b };
    match msg {
        Some(m) => b.on_press(m).into(),
        None => b.into(),
    }
}

fn scroll_box<'a>(content: Element<'a, Message>) -> Element<'a, Message> {
    smooth_scroll::smooth(
        scrollable(content)
            .direction(scrollable::Direction::Vertical(scrollable::Scrollbar::new().width(8).scroller_width(6).margin(0)))
            .style(theme::scroll)
            .width(Fill)
            .height(Fill),
    )
}

fn search_box<'a>(placeholder: &'a str, value: &'a str, on_input: impl Fn(String) -> Message + 'a, width: Length) -> Element<'a, Message> {
    stack![
        text_input(placeholder, value)
            .on_input(on_input)
            .size(14)
            .padding(iced::Padding { top: 9.0, right: 13.0, bottom: 9.0, left: 34.0 })
            .width(width)
            .style(theme::lx_input),
        container(icons::search(15.0, theme::TEXT_MUTED)).padding([0, 11]).height(Fill).align_y(Alignment::Center),
    ]
    .into()
}

fn title<'a>(t: String) -> Element<'a, Message> {
    text(t).size(20).font(theme::BOLD).color(theme::TEXT).into()
}

fn list_header<'a>(cols: Vec<(&'static str, Option<f32>, bool)>) -> Element<'a, Message> {
    container(row(cols.into_iter().map(|(t, w, center)| {
        let c = text(t.to_uppercase()).size(11).font(theme::SEMIBOLD).color(theme::TEXT_MUTED);
        match (w, center) {
            (Some(w), true) => container(c).width(w).center_x(w).into(),
            (Some(w), false) => c.width(w).into(),
            (None, _) => c.width(Fill).into(),
        }
    })))
    .padding([8, 14])
    .width(Fill)
    .style(header_style)
    .into()
}

fn header_style(_: &iced::Theme) -> container::Style {
    container::Style {
        background: Some(iced::Background::Color(Color { a: 0.05, ..Color::WHITE })),
        border: iced::Border { color: Color { a: 0.08, ..Color::WHITE }, width: 1.0, radius: 0.0.into() },
        ..Default::default()
    }
}

/// The thin top-bordered bar under a list (search, and the update picker's buttons).
fn bottom_bar(_: &iced::Theme) -> container::Style {
    container::Style { border: iced::Border { color: Color { a: 0.08, ..Color::WHITE }, width: 1.0, radius: 0.0.into() }, ..Default::default() }
}

/// `.prism-layout`: list container on the left, 200px action column on the right.
fn prism<'a>(list: Element<'a, Message>, actions: Element<'a, Message>) -> Element<'a, Message> {
    row![list, container(actions).width(200).height(Fill)].spacing(16).height(Fill).into()
}

fn group<'a>(items: Vec<Element<'a, Message>>) -> Element<'a, Message> {
    column(items).spacing(10).into()
}

fn actions<'a>(groups: Vec<Element<'a, Message>>) -> Element<'a, Message> {
    column(groups).spacing(20).into()
}

fn list_box<'a>(content: Element<'a, Message>) -> Element<'a, Message> {
    container(content).width(Fill).height(Fill).style(theme::version_box).clip(true).into()
}

fn empty_msg<'a>(t: &'static str) -> Element<'a, Message> {
    container(text(t).size(14).color(theme::TEXT_MUTED)).padding(iced::Padding { top: 40.0, ..Default::default() }).center_x(Fill).into()
}

pub fn view<'a>(s: &'a State, inst: Option<&'a Instance>) -> Element<'a, Message> {
    let win = s.window;
    let Some(inst) = inst else {
        return container(text("Instance not found.").color(theme::TEXT_MUTED)).center(Fill).into();
    };

    let sidebar = container(
        column![
            nav(win, "Minecraft Log", icons::terminal(16.0, theme::TEXT), Tab::Logs, s.tab),
            nav(win, "Version", icons::layers(16.0, theme::TEXT), Tab::Version, s.tab),
            nav(win, "Mods", icons::package(16.0, theme::TEXT), Tab::Mods, s.tab),
            nav(win, "Resource Packs", icons::image(16.0, theme::TEXT), Tab::ResourcePacks, s.tab),
            nav(win, "Shaderpacks", icons::sun(16.0, theme::TEXT), Tab::Shaders, s.tab),
        ]
        .spacing(6),
    )
    .width(200)
    .height(Fill)
    .padding([20, 14])
    .style(|_| container::Style {
        border: iced::Border { color: Color { a: 0.05, ..Color::WHITE }, width: 1.0, radius: 0.0.into() },
        ..Default::default()
    });

    let content: Element<'a, Message> = match s.tab {
        Tab::Logs => logs_tab(s),
        Tab::Version => version_tab(s, inst),
        Tab::Mods => files_tab(s, inst, Kind::Mods),
        Tab::ResourcePacks => files_tab(s, inst, Kind::ResourcePacks),
        Tab::Shaders => files_tab(s, inst, Kind::Shaders),
    };

    let primary: Element<'a, Message> = if s.running {
        let b = button(text("Kill").size(14).font(theme::BOLD).color(Color::from_rgb(1.0, 0.333, 0.333)))
            .padding([9, 15])
            .height(38)
            .style(|_, _| button::Style {
                background: Some(iced::Background::Color(Color::from_rgb(0.173, 0.173, 0.173))),
                text_color: Color::from_rgb(1.0, 0.333, 0.333),
                border: iced::Border { color: Color { r: 1.0, g: 0.333, b: 0.333, a: 0.4 }, width: 1.0, radius: iced::border::radius(9) },
                ..Default::default()
            });
        b.on_press(Message::Manager(win, Msg::Kill)).into()
    } else {
        let label = if s.installing {
            format!("Installing {}%", s.anim.shown.round() as u32)
        } else if s.launching {
            format!("Launching{}", crate::anim::dots(&s.anim))
        } else {
            "Launch".to_string()
        };
        lx(label, Look::Primary, false, (!s.launching && !s.installing).then(|| Message::Manager(win, Msg::Launch)))
    };

    let mut status = row![].spacing(12).align_y(Alignment::Center);
    if let Some(e) = &s.error {
        status = status.push(text(e.as_str()).size(13).color(theme::RED_SOFT));
    } else if let Some(n) = &s.notice {
        status = status.push(text(n.as_str()).size(13).color(theme::GREEN));
    }

    let bottom = container(
        row![
            status,
            space::horizontal(),
            row![primary, lx("Close", Look::Ghost, false, Some(Message::Close(win)))].spacing(8).align_y(Alignment::Center),
        ]
        .spacing(12)
        .align_y(Alignment::Center),
    )
    .padding([12, 20])
    .width(Fill)
    .style(|_| container::Style {
        background: Some(iced::Background::Color(Color::from_rgb(0.033, 0.036, 0.045))),
        border: iced::Border { color: Color { a: 0.06, ..Color::WHITE }, width: 1.0, radius: 0.0.into() },
        ..Default::default()
    });

    container(
        column![
            row![sidebar, container(content).padding(24).width(Fill).height(Fill)].height(Fill),
            bottom,
        ]
        .height(Fill),
    )
    .width(Fill)
    .height(Fill)
    .style(|_| container::Style {
        background: Some(iced::Background::Color(Color::from_rgb(0.043, 0.047, 0.059))),
        border: iced::Border { color: Color { a: 0.05, ..Color::WHITE }, width: 1.0, radius: 0.0.into() },
        ..Default::default()
    })
    .into()
}

fn check<'a>(win: window::Id, label: &'static str, on: bool, f: fn(bool) -> Msg) -> Element<'a, Message> {
    checkbox(on).label(label).on_toggle(move |v| Message::Manager(win, f(v))).size(14).text_size(13).style(theme::violet_checkbox).into()
}

fn logs_tab<'a>(s: &'a State) -> Element<'a, Message> {
    let win = s.window;
    let q = s.log_search.trim();
    let (total_visible, tail_start, matching_tail): (usize, usize, Vec<&'a String>) = if q.is_empty() {
        let total = s.logs.len();
        let start = total.saturating_sub(VISIBLE_LOG_CAP);
        (total, start, s.logs[start..].iter().collect())
    } else {
        let matched: Vec<&'a String> = s.logs.iter().filter(|l| contains_icase(l, q)).collect();
        let total = matched.len();
        let start = total.saturating_sub(VISIBLE_LOG_CAP);
        (total, start, matched[start..].to_vec())
    };
    let toolbar = row![
        check(win, "Keep updating", s.follow, Msg::Follow),
        check(win, "Wrap lines", s.wrap, Msg::Wrap),
        check(win, "Color lines", s.color, Msg::Color),
        lx(if s.copied { "Copied" } else { "Copy" }, Look::Ghost, false, Some(Message::Manager(win, Msg::CopyLogs))),
        lx("Clear", Look::Ghost, false, Some(Message::Manager(win, Msg::ClearLogs))),
    ]
    .spacing(14)
    .align_y(Alignment::Center);

    let lines: Element<'a, Message> = if matching_tail.is_empty() {
        text("No logs yet...").color(theme::TEXT_MUTED).into()
    } else {
        let mut items: Vec<Element<'a, Message>> = Vec::with_capacity(matching_tail.len() + 1);
        if tail_start > 0 {
            items.push(
                text(format!("... showing latest {} of {} matching lines (use Copy or Search to view earlier lines) ...", matching_tail.len(), total_visible))
                    .size(12)
                    .font(theme::MONO)
                    .color(theme::TEXT_MUTED)
                    .into(),
            );
        }
        for l in matching_tail {
            let red = s.color && l.contains("[ERROR]");
            let t = text(l.as_str()).size(13).font(theme::MONO).color(if red { Color::from_rgb(1.0, 0.333, 0.333) } else { Color { a: 0.7, ..Color::WHITE } });
            items.push(if s.wrap { t.into() } else { t.wrapping(iced::widget::text::Wrapping::None).into() });
        }
        column(items).into()
    };
    let mut sc = scrollable(container(lines).padding(iced::Padding { right: 12.0, ..Default::default() }))
        .direction(scrollable::Direction::Vertical(scrollable::Scrollbar::new().width(8).scroller_width(6).margin(0)))
        .style(theme::scroll)
        .width(Fill)
        .height(Fill);
    if s.follow {
        sc = sc.anchor_bottom();
    }
    column![
        row![title("Minecraft Log".into()), space::horizontal(), toolbar].align_y(Alignment::Center),
        space::vertical().height(12),
        container(smooth_scroll::smooth(sc)).padding(16).width(Fill).height(Fill).style(|_| container::Style {
            background: Some(iced::Background::Color(Color::from_rgb(0.031, 0.033, 0.040))),
            border: iced::Border { color: Color { a: 0.05, ..Color::WHITE }, width: 1.0, radius: iced::border::radius(8) },
            ..Default::default()
        }),
        space::vertical().height(8),
        search_box("Search", &s.log_search, move |t| Message::Manager(win, Msg::LogSearch(t)), Fill),
    ]
    .height(Fill)
    .into()
}

fn version_tab<'a>(s: &'a State, inst: &'a Instance) -> Element<'a, Message> {
    let win = s.window;
    // Normal flat green dot (no glow).
    let dot = || container(space::horizontal().width(9).height(9)).style(theme::flat_pill(theme::GREEN));
    let row_of = |name: String, ver: String| -> Element<'a, Message> {
        container(row![
            row![dot(), text(name).size(13).color(theme::TEXT)].spacing(8).align_y(Alignment::Center).width(Fill),
            text(ver).size(13).color(theme::TEXT).width(80),
        ])
        .padding([8, 14])
        .width(Fill)
        .into()
    };
    let mut rows = column![row_of("LWJGL 3".into(), "3.3.3".into()), row_of("Minecraft".into(), inst.version.clone()), row_of("Intermediary Mappings".into(), inst.version.clone())];
    if inst.mod_loader != "none" {
        rows = rows.push(row_of(if inst.mod_loader == "neoforge" { "NeoForge Loader".into() } else { "Fabric Loader".into() }, "Latest".into()));
    }
    let list = list_box(column![list_header(vec![("Name", None, false), ("Version", Some(80.0), false)]), rows].into());

    let leather = inst.mod_loader == "leather";
    let loader_btn = |id: &'static str, label: &'static str| lx(label, if inst.mod_loader == id { Look::Primary } else { Look::Ghost }, true, (!leather).then(|| Message::Manager(win, Msg::ChangeLoader(id))));
    let mut loaders = vec![text("CHANGE LOADER").size(12).font(theme::SEMIBOLD).color(theme::TEXT_MUTED).into()];
    if leather {
        loaders.push(text("Leather Client already runs Fabric - switch loaders from a non-Leather instance instead.").size(12).color(Color { a: 0.6, ..Color::WHITE }).into());
    }
    loaders.push(loader_btn("none", "Vanilla"));
    loaders.push(loader_btn("fabric", "Fabric"));
    loaders.push(loader_btn("neoforge", "NeoForge"));
    let side = actions(vec![
        group(loaders),
        lx("Open .minecraft", Look::Ghost, true, Some(Message::Manager(win, Msg::OpenFolder(None)))),
    ]);
    column![title("Version".into()), space::vertical().height(12), prism(list, side)].height(Fill).into()
}

fn filtered<'a>(f: &'a Files, filter: &str) -> Vec<&'a ModInfo> {
    let q = filter.trim();
    if q.is_empty() {
        return f.installed.iter().collect();
    }
    f.installed
        .iter()
        .filter(|m| {
            contains_icase(&m.name, q)
                || contains_icase(&m.filename, q)
                || f.meta.get(meta_key(&m.filename)).and_then(|x| x.name.as_deref()).is_some_and(|n| contains_icase(n, q))
        })
        .collect()
}

fn files_tab<'a>(s: &'a State, inst: &'a Instance, k: Kind) -> Element<'a, Message> {
    let win = s.window;
    let f = s.files(k);
    let m = move |msg: Msg| Message::Manager(win, msg);
    let heading = format!("{} ({} installed)", k.title(), f.installed.len());

    if k == Kind::Mods && inst.mod_loader == "none" {
        return column![
            title(heading),
            container(
                column![
                    icons::package(54.0, Color { a: 0.5, ..theme::TEXT_MUTED }),
                    text("No Mod Loader Installed").size(19).font(theme::BOLD).color(theme::TEXT),
                    text("You must install Fabric or NeoForge to use mods.").size(14).color(theme::TEXT_MUTED),
                    space::vertical().height(14),
                    lx("Go to Versions Tab", Look::Primary, false, Some(m(Msg::Tab(Tab::Version)))),
                ]
                .spacing(6)
                .align_x(Alignment::Center),
            )
            .center(Fill)
            .style(theme::panel),
        ]
        .spacing(40)
        .height(Fill)
        .into();
    }

    let list: Element<'a, Message> = match (&s.updates, k) {
        (Some(u), Kind::Mods) => update_picker(s, u),
        (None, Kind::Mods) if s.checking_updates => list_box(empty_msg("Checking Modrinth for updates...")),
        _ if f.browsing => browser(s, k),
        _ => installed(s, k),
    };

    let browse_label = match (f.browsing, k) {
        (true, _) => "Back to Installed",
        (false, Kind::Mods) => "Download Mods",
        (false, Kind::ResourcePacks) => "Download Resource Packs",
        (false, Kind::Shaders) => "Download Shaders",
    };
    let busy = k == Kind::Mods && (s.updates.is_some() || s.checking_updates);
    let browse = lx(browse_label, if f.browsing { Look::Primary } else { Look::Ghost }, true, (!busy).then(|| m(Msg::ToggleBrowse(k))));
    let selected = f.selected.as_ref().and_then(|n| f.installed.iter().find(|x| &x.filename == n));
    let side = if k == Kind::Mods {
        actions(vec![
            group(vec![
                browse,
                lx(if s.checking_updates { "Checking..." } else { "Check for Updates" }, Look::Ghost, true, (!busy).then(|| m(Msg::CheckUpdates))),
            ]),
            group(vec![lx("Add File", Look::Ghost, true, Some(m(Msg::AddFile(k))))]),
            group(vec![
                lx("Remove", Look::Ghost, true, selected.is_some().then(|| m(Msg::Remove(k)))),
                lx("Enable", Look::Ghost, true, selected.filter(|x| !x.enabled).map(|_| m(Msg::EnableSelected))),
                lx("Disable", Look::Ghost, true, selected.filter(|x| x.enabled).map(|_| m(Msg::DisableSelected))),
            ]),
            lx("View Folder", Look::Ghost, true, Some(m(Msg::OpenFolder(Some(k.folder()))))),
        ])
    } else {
        actions(vec![
            group(vec![browse]),
            group(vec![lx("Add File", Look::Ghost, true, Some(m(Msg::AddFile(k))))]),
            group(vec![lx("Remove", Look::Ghost, true, f.selected.is_some().then(|| m(Msg::Remove(k))))]),
            lx("View Folder", Look::Ghost, true, Some(m(Msg::OpenFolder(Some(k.folder()))))),
        ])
    };
    let mut col = column![title(heading)].spacing(12);
    if k == Kind::Mods {
        if let Some(u) = &s.update_status {
            col = col.push(text(u.as_str()).size(13).font(theme::SEMIBOLD).color(Color::from_rgb(0.29, 0.871, 0.502)));
        }
    }
    col.push(prism(list, side)).height(Fill).into()
}

fn installed<'a>(s: &'a State, k: Kind) -> Element<'a, Message> {
    let win = s.window;
    let f = s.files(k);
    let shown = filtered(f, if k == Kind::Mods { &f.filter } else { "" });
    let header = if k == Kind::Mods {
        list_header(vec![("Enable", Some(56.0), true), ("Name", None, false), ("Version", Some(100.0), false)])
    } else {
        list_header(vec![("Name", None, false), ("Type", Some(120.0), false)])
    };
    let rows: Element<'a, Message> = if shown.is_empty() {
        empty_msg(match k {
            Kind::Mods => "No mods installed yet.",
            Kind::ResourcePacks => "No resource packs installed yet.",
            Kind::Shaders => "No shaderpacks installed yet.",
        })
    } else {
        scroll_box(
            column(shown.into_iter().map(|item| {
                let on = f.selected.as_deref() == Some(item.filename.as_str());
                let line: Element<'a, Message> = if k == Kind::Mods {
                    let meta = f.meta.get(meta_key(&item.filename));
                    let display = meta.and_then(|x| x.name.as_deref()).unwrap_or(item.name.as_str());
                    let ver = meta.and_then(|x| x.version.as_deref()).unwrap_or("Local File");
                    let icon: Element<'a, Message> = match meta.and_then(|x| x.icon.as_ref()) {
                        Some(h) => image(h.clone()).width(18).height(18).content_fit(ContentFit::Cover).border_radius(4).into(),
                        None => icons::package(15.0, Color::from_rgb(0.659, 0.333, 0.969)).into(),
                    };
                    row![
                        container(checkbox(item.enabled).on_toggle({
                            let n = item.filename.clone();
                            move |_| Message::Manager(win, Msg::ToggleEnabled(n.clone()))
                        }).size(14).style(theme::blue_checkbox)).width(56).center_x(56),
                        row![icon, text(display).size(13).color(Color { a: if item.enabled { 1.0 } else { 0.5 }, ..theme::TEXT })].spacing(8).align_y(Alignment::Center).width(Fill),
                        text(ver).size(13).color(theme::TEXT_MUTED).width(100).wrapping(iced::widget::text::Wrapping::None),
                    ]
                    .align_y(Alignment::Center)
                    .into()
                } else {
                    row![
                        row![icons::image(18.0, theme::TEXT_MUTED), text(item.name.as_str()).size(13).font(theme::SEMIBOLD).color(theme::TEXT)].spacing(10).align_y(Alignment::Center).width(Fill),
                        text(if k == Kind::ResourcePacks { "Resource Pack" } else { "Shader Pack" }).size(13).color(theme::TEXT_MUTED).width(120),
                    ]
                    .align_y(Alignment::Center)
                    .into()
                };
                button(line)
                    .width(Fill)
                    .padding([8, 14])
                    .style(theme::version_row(on))
                    .on_press(Message::Manager(win, Msg::Select(k, item.filename.clone())))
                    .into()
            }))
            .into(),
        )
    };
    let mut col = column![header, container(rows).height(Fill)].height(Fill);
    if k == Kind::Mods {
        // Search sits in a bar under the table with a top border, like the original.
        col = col.push(
            container(search_box("Search installed mods", &f.filter, move |t| Message::Manager(win, Msg::Filter(Kind::Mods, t)), Fill))
                .padding(8)
                .width(Fill)
                .style(bottom_bar),
        );
    }
    list_box(col.into())
}

/// Replaces the installed list after "Check for Updates": every mod with a newer version, all ticked,
/// a search bar, and Cancel / Continue on the right. Nothing is installed until Continue.
fn update_picker<'a>(s: &'a State, u: &'a Updates) -> Element<'a, Message> {
    let win = s.window;
    let m = move |msg: Msg| Message::Manager(win, msg);
    let q = u.filter.trim();
    let all = u.items.iter().all(|(_, on)| *on);
    let chosen = u.items.iter().filter(|(_, on)| *on).count();
    let small = |t: &'static str, w: f32| text(t).size(11).font(theme::SEMIBOLD).color(theme::TEXT_MUTED).width(w);

    let header = container(row![
        container(checkbox(all).on_toggle(move |v| m(Msg::ToggleAllUpdates(v))).size(14).style(theme::blue_checkbox)).width(40).center_x(40),
        text(format!("{} UPDATES AVAILABLE", u.items.len())).size(11).font(theme::SEMIBOLD).color(theme::TEXT_MUTED).width(Fill),
        small("INSTALLED", 150.0),
        small("NEW", 150.0),
    ].align_y(Alignment::Center))
    .padding([8, 14])
    .width(Fill)
    .style(header_style);

    let shown: Vec<&(ModUpdate, bool)> = u.items.iter().filter(|(x, _)| q.is_empty() || contains_icase(&x.title, q) || contains_icase(&x.filename, q)).collect();
    let rows: Element<'a, Message> = if shown.is_empty() {
        empty_msg("No updates match your search.")
    } else {
        scroll_box(column(shown.into_iter().map(|(x, on)| {
            let file = x.filename.clone();
            let toggle = move |_| m(Msg::ToggleUpdate(file.clone()));
            let ver = |t: &'a str, c: Color| text(t).size(13).color(c).width(150).wrapping(iced::widget::text::Wrapping::None);
            button(row![
                container(checkbox(*on).on_toggle(toggle).size(14).style(theme::blue_checkbox)).width(40).center_x(40),
                row![icons::package(14.0, Color::from_rgb(0.659, 0.333, 0.969)), text(x.title.as_str()).size(13).color(theme::TEXT)].spacing(8).align_y(Alignment::Center).width(Fill),
                ver(x.current.as_str(), theme::TEXT_MUTED),
                ver(x.latest.as_str(), theme::GREEN),
            ].align_y(Alignment::Center))
            .width(Fill)
            .padding([8, 14])
            .style(theme::version_row(false))
            .on_press(m(Msg::ToggleUpdate(x.filename.clone())))
            .into()
        })).into())
    };

    let go = if u.applying { "Updating...".to_string() } else { format!("Continue ({chosen})") };
    let bar = container(row![
        search_box("Search updates", &u.filter, move |t| m(Msg::UpdateFilter(t)), Fill),
        lx("Cancel", Look::Ghost, false, (!u.applying).then(|| m(Msg::CancelUpdates))),
        lx(go, Look::Primary, false, (!u.applying && chosen > 0).then(|| m(Msg::ApplyUpdates))),
    ].spacing(8).align_y(Alignment::Center))
    .padding(8)
    .width(Fill)
    .style(bottom_bar);

    list_box(column![header, container(rows).height(Fill), bar].height(Fill).into())
}

fn browser<'a>(s: &'a State, k: Kind) -> Element<'a, Message> {
    let win = s.window;
    let f = s.files(k);
    let list: Element<'a, Message> = if f.searching {
        empty_msg("Searching Modrinth...")
    } else if let Some(e) = &f.error {
        container(column![text(e.as_str()).color(theme::TEXT_MUTED), lx("Retry", Look::Ghost, false, Some(Message::Manager(win, Msg::Retry(k))))].spacing(12).align_x(Alignment::Center))
            .padding(iced::Padding { top: 40.0, ..Default::default() })
            .center_x(Fill)
            .into()
    } else if f.results.is_empty() {
        empty_msg(match k { Kind::Mods => "No mods found.", Kind::ResourcePacks => "No resource packs found.", Kind::Shaders => "No shaders found." })
    } else {
        let names: Vec<&str> = f.installed.iter().map(|m| m.filename.as_str()).collect();
        column(f.results.iter().map(|hit| {
            let published = f.published.get(&hit.project_id).map(Vec::as_slice).unwrap_or(&[]);
            let installed = leather_core::modrinth::has_installed_file(&names, published);
            let icon: Element<'a, Message> = match f.icons.get(&hit.project_id) {
                Some(h) => image(h.clone()).width(40).height(40).content_fit(ContentFit::Cover).border_radius(6).into(),
                None => container(icons::package(20.0, Color { a: 0.5, ..Color::WHITE })).center(40).style(theme::flat(Color { a: 0.1, ..Color::WHITE })).into(),
            };
            let label = if f.downloading.as_deref() == Some(hit.project_id.as_str()) { "Installing..." } else if installed { "Installed" } else { "Install" };
            let b = lx(label, Look::Ghost, false, (f.downloading.is_none() && !installed).then(|| Message::Manager(win, Msg::Install(k, hit.project_id.clone()))));
            let desc: String = hit.description.chars().take(160).collect();
            container(row![
                icon,
                column![text(hit.title.as_str()).size(14).font(theme::SEMIBOLD).color(theme::TEXT), text(desc).size(12).color(theme::TEXT_MUTED)].spacing(2).width(Fill),
                b,
            ].spacing(12).align_y(Alignment::Center))
            .padding([12, 14])
            .width(Fill)
            .style(|_| container::Style {
                background: Some(iced::Background::Color(Color { a: 0.03, ..Color::WHITE })),
                border: iced::Border { color: Color { a: 0.06, ..Color::WHITE }, width: 1.0, radius: iced::border::radius(8) },
                ..Default::default()
            })
            .into()
        }))
        .spacing(8)
        .into()
    };
    container(column![
        search_box(k.placeholder(), &f.query, move |t| Message::Manager(win, Msg::Query(k, t)), Fill),
        scroll_box(container(list).padding(iced::Padding { right: 12.0, ..Default::default() }).into()),
    ].spacing(16).height(Fill))
    .padding(16)
    .height(Fill)
    .into()
}

/// Title bar: layers icon + "<name> - Settings" (+ a green "● Running" while the game is up).
pub fn titlebar<'a>(id: window::Id, name: String, running: bool) -> Element<'a, Message> {
    let mut left = row![icons::layers(18.0, theme::TEXT_MUTED), text(format!("{name} - Settings")).size(14).font(theme::SEMIBOLD).color(theme::TEXT)].spacing(8).align_y(Alignment::Center);
    if running {
        left = left.push(text("● Running").size(12).color(theme::GREEN));
    }
    let bar = container(row![left, space::horizontal(), crate::shell::window_controls(id)].align_y(Alignment::Center))
        .height(48)
        .width(Fill)
        .padding([0, 16])
        .align_y(Alignment::Center)
        .style(theme::titlebar);
    mouse_area(bar).on_press(Message::DragWindow(id)).into()
}
