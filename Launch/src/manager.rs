//! Instance Manager window: log, version, mods, resource packs and shaderpacks for one instance.
use crate::{icons, smooth_scroll, theme, Message};
use iced::widget::{button, checkbox, column, container, image, mouse_area, row, scrollable, space, stack, text, text_input};
use iced::{window, Alignment, Color, ContentFit, Element, Fill, Length};
use leather_core::modrinth::{Hit, ModUpdate};
use leather_core::{Instance, ModInfo};
use std::collections::{HashMap, HashSet};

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

/// Shorten a long file/display name for a card row, ending in "..".
pub(crate) fn elide(s: &str, max_chars: usize) -> String {
    if s.chars().count() <= max_chars {
        return s.to_string();
    }
    let mut out: String = s.chars().take(max_chars.saturating_sub(2)).collect();
    out.push_str("..");
    out
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub enum Tab {
    Logs,
    #[default]
    Overview,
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
    pub installed_projects: HashSet<String>,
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
    pub embedded: bool,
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
    /// Entrance progress for the inline notice.
    pub notice_anim: crate::anim::Ease,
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
            embedded: true,
            instance_id,
            tab: Tab::Overview,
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
            notice_anim: Default::default(),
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
    // per-kind file lists
    Select(Kind, String),
    Filter(Kind, String),
    ToggleBrowse(Kind),
    ToggleEnabled(String),
    Remove(Kind),
    AddFile(Kind),
    FilePicked(Kind, Option<String>),
    Query(Kind, String),
    Results(Kind, u64, Result<Vec<Hit>, String>, HashSet<String>),
    Retry(Kind),
    EnableSelected,
    DisableSelected,
    Icon(Kind, String, Option<image::Handle>),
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
    Meta(Kind, Vec<(String, FileMeta)>),
    LaunchResult(Result<(), String>),
    Close,
    Noop,
}


fn nav<'a>(win: window::Id, label: &'a str, tab: Tab, current: Tab) -> Element<'a, Message> {
    let on = tab == current;
    let line = container(space::horizontal().height(2)).width(Fill).style(theme::flat(if on { theme::brand() } else { Color::TRANSPARENT }));
    button(
        column![
            text(label).size(14).font(if on { theme::BOLD } else { theme::MEDIUM }).color(if on { theme::TEXT } else { theme::TEXT_MUTED }).wrapping(iced::widget::text::Wrapping::None),
            line,
        ]
        .spacing(8)
        .align_x(Alignment::Center)
        .width(Length::Shrink),
    )
    .padding([8, 12])
    .width(Length::Shrink)
    .style(theme::plain_icon_button)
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

fn list_box<'a>(content: Element<'a, Message>) -> Element<'a, Message> {
    container(content).width(Fill).height(Fill).style(theme::panel).clip(true).into()
}

pub(crate) fn card_grid<'a>(cards: Vec<Element<'a, Message>>) -> Element<'a, Message> {
    let mut grid = column![].spacing(12).width(Fill);
    let mut it = cards.into_iter();
    while let Some(first) = it.next() {
        let mut r = row![first].spacing(12).width(Fill);
        for _ in 0..2 {
            r = r.push(it.next().unwrap_or_else(|| space::horizontal().width(Fill).into()));
        }
        grid = grid.push(r);
    }
    grid.into()
}

pub(crate) fn browser_card<'a>(
    hit: &'a Hit,
    icon: Option<&'a image::Handle>,
    installed: bool,
    downloading: Option<&str>,
    install: Option<Message>,
) -> Element<'a, Message> {
    let icon: Element<'a, Message> = match icon {
        Some(h) => image(h.clone()).width(40).height(40).content_fit(ContentFit::Cover).border_radius(8).into(),
        None => container(icons::package(20.0, Color { a: 0.5, ..Color::WHITE })).center(40).style(theme::flat(Color { a: 0.1, ..Color::WHITE })).into(),
    };
    let label = if downloading == Some(hit.project_id.as_str()) {
        "Installing..."
    } else if installed {
        "Installed"
    } else {
        "Install"
    };
    let b = lx(label, Look::Ghost, false, install);
    let title = elide(hit.title.as_str(), 18);
    let desc: String = hit.description.chars().take(110).collect();
    container(
        column![
            row![
                icon,
                container(text(title).size(14).font(theme::SEMIBOLD).color(theme::TEXT).wrapping(iced::widget::text::Wrapping::None))
                    .width(Fill)
                    .clip(true),
                b,
            ]
            .spacing(10)
            .align_y(Alignment::Center)
            .width(Fill),
            text(desc).size(12).color(theme::TEXT_MUTED),
        ]
        .spacing(10),
    )
    .padding(14)
    .width(Fill)
    .height(Length::Fixed(128.0))
    .style(theme::inst_card(false, false))
    .clip(true)
    .into()
}

fn empty_msg<'a>(t: &'static str) -> Element<'a, Message> {
    container(text(t).size(14).color(theme::TEXT_MUTED)).padding(iced::Padding { top: 40.0, ..Default::default() }).center_x(Fill).into()
}

fn loader_label(loader: &str) -> &'static str {
    match loader {
        "leather" => "Leather Client",
        "fabric" => "Fabric",
        "neoforge" => "NeoForge",
        _ => "Vanilla",
    }
}

pub fn view<'a>(s: &'a State, inst: Option<&'a Instance>, show_overview: bool, header_bottom: bool) -> Element<'a, Message> {
    let win = s.window;
    let Some(inst) = inst else {
        return container(text("Instance not found.").color(theme::TEXT_MUTED)).center(Fill).into();
    };
    let active_tab = if !show_overview && s.tab == Tab::Overview { Tab::Logs } else { s.tab };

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

    let heading = column![
        text(inst.name.clone()).size(30).font(theme::EXTRA_BOLD).color(theme::TEXT),
        row![
            text(format!("Minecraft {}", inst.version)).size(14).color(theme::TEXT_MUTED),
            text("·").size(14).color(theme::TEXT_MUTED),
            text(loader_label(&inst.mod_loader)).size(14).color(theme::TEXT_MUTED),
        ]
        .spacing(8),
    ]
    .spacing(6);

    let mut header_col = column![].spacing(10);
    if s.embedded {
        header_col = header_col.push(
            button(row![icons::chevron_left(14.0, theme::TEXT_MUTED), text("Back to Instances").size(13).color(theme::TEXT_MUTED)].spacing(4).align_y(Alignment::Center))
                .padding([4, 6])
                .style(theme::plain_icon_button)
                .on_press(Message::TabSelected(crate::Tab::Instances)),
        );
    }
    header_col = header_col.push(
        row![
            heading.width(Fill),
            row![
                lx("Open .minecraft", Look::Ghost, false, Some(Message::Manager(win, Msg::OpenFolder(None)))),
                primary,
            ]
            .spacing(8)
            .align_y(Alignment::Center),
        ]
        .spacing(16)
        .align_y(Alignment::Center),
    );
    if let Some(e) = &s.error {
        header_col = header_col.push(text(e.as_str()).size(13).color(theme::RED_SOFT));
    } else if let Some(n) = &s.notice {
        let t = s.notice_anim.eased();
        let el: Element<'a, Message> = text(n.as_str()).size(13).color(Color { a: t, ..theme::GREEN }).into();
        header_col = header_col.push(crate::anim::slide_in(t, 16.0, el));
    }
    let header: Element<'a, Message> = if header_bottom {
        column![
            container(space::horizontal().height(1)).width(Fill).style(theme::flat(Color { a: 0.07, ..Color::WHITE })),
            container(header_col).padding(iced::Padding { top: 12.0, left: 24.0, right: 24.0, bottom: 16.0 }),
        ]
        .into()
    } else {
        container(header_col).padding(iced::Padding { top: 16.0, left: 24.0, right: 24.0, bottom: 6.0 }).into()
    };

    let mut nav_items = row![].spacing(4);
    if show_overview {
        nav_items = nav_items.push(nav(win, "Overview", Tab::Overview, active_tab));
    }
    nav_items = nav_items
        .push(nav(win, "Minecraft Log", Tab::Logs, active_tab))
        .push(nav(win, "Mods", Tab::Mods, active_tab))
        .push(nav(win, "Resource Packs", Tab::ResourcePacks, active_tab))
        .push(nav(win, "Shaderpacks", Tab::Shaders, active_tab));

    let nav_bar = column![
        container(nav_items)
            .width(Fill)
            .padding([4, 24]),
        container(space::horizontal().height(1)).width(Fill).style(theme::flat(Color { a: 0.07, ..Color::WHITE })),
    ];

    let content: Element<'a, Message> = match active_tab {
        Tab::Logs => logs_tab(s),
        Tab::Overview => overview_tab(s, inst),
        Tab::Mods => files_tab(s, inst, Kind::Mods, show_overview),
        Tab::ResourcePacks => files_tab(s, inst, Kind::ResourcePacks, show_overview),
        Tab::Shaders => files_tab(s, inst, Kind::Shaders, show_overview),
    };

    let body = container(content)
        .padding(iced::Padding {
            top: 20.0,
            left: 24.0,
            right: 24.0,
            bottom: if header_bottom { 12.0 } else { 20.0 },
        })
        .width(Fill)
        .height(Fill);
    let layout = if header_bottom {
        column![nav_bar, body, header].height(Fill)
    } else {
        column![header, nav_bar, body].height(Fill)
    };
    container(layout)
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
        space::horizontal(),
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
        toolbar,
        container(smooth_scroll::smooth(sc)).padding(16).width(Fill).height(Fill).style(theme::log_box),
        search_box("Search", &s.log_search, move |t| Message::Manager(win, Msg::LogSearch(t)), Fill),
    ]
    .spacing(12)
    .height(Fill)
    .into()
}

fn playtime_label(secs: u64) -> String {
    let mins = secs / 60;
    if mins < 60 {
        format!("{mins}m")
    } else if mins < 1440 {
        format!("{}h {}m", mins / 60, mins % 60)
    } else {
        format!("{}d {}h", mins / 1440, (mins % 1440) / 60)
    }
}

fn overview_tab<'a>(s: &'a State, inst: &'a Instance) -> Element<'a, Message> {
    let last_played = crate::instances::time_ago(inst.last_played.as_deref(), chrono::Utc::now());

    let stat_card = |icon: iced::widget::svg::Svg<'a>, label: &'static str, value: String, highlight: bool| -> Element<'a, Message> {
        container(
            column![
                row![
                    container(icon).center(36).style(theme::inst_badge(highlight)),
                    text(label.to_uppercase()).size(11).font(theme::SEMIBOLD).color(theme::TEXT_MUTED),
                ]
                .spacing(10)
                .align_y(Alignment::Center),
                text(value).size(21).font(theme::BOLD).color(theme::TEXT),
            ]
            .spacing(14),
        )
        .padding(16)
        .width(Fill)
        .style(theme::inst_card(highlight, false))
        .into()
    };
    let accent = theme::brand();
    let row_a = row![
        stat_card(icons::play(17.0, accent), "Playtime", playtime_label(inst.playtime_secs), true),
        stat_card(icons::refresh(17.0, theme::TEXT_MUTED), "Last played", last_played, false),
        stat_card(icons::compass(17.0, theme::TEXT_MUTED), "Created", inst.created.clone(), false),
    ]
    .spacing(14);
    let row_b = row![
        stat_card(icons::package(17.0, theme::TEXT_MUTED), "Mods", format!("{} installed", s.mods.installed.len()), false),
        stat_card(icons::image(17.0, theme::TEXT_MUTED), "Resource Packs", format!("{} installed", s.packs.installed.len()), false),
        stat_card(icons::sun(17.0, theme::TEXT_MUTED), "Shaderpacks", format!("{} installed", s.shaders.installed.len()), false),
    ]
    .spacing(14);

    column![row_a, row_b].spacing(14).into()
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

fn files_tab<'a>(s: &'a State, inst: &'a Instance, k: Kind, show_overview: bool) -> Element<'a, Message> {
    let win = s.window;
    if k == Kind::Mods && inst.mod_loader == "none" {
        let mut col = column![
            icons::package(54.0, Color { a: 0.5, ..theme::TEXT_MUTED }),
            text("No Mod Loader Installed").size(19).font(theme::BOLD).color(theme::TEXT),
            text("You must install Fabric or NeoForge to use mods.").size(14).color(theme::TEXT_MUTED),
        ]
        .spacing(6)
        .align_x(Alignment::Center);
        if show_overview {
            col = col.push(space::vertical().height(14));
            col = col.push(lx("Go to Overview Tab", Look::Primary, false, Some(Message::Manager(win, Msg::Tab(Tab::Overview)))));
        }
        return container(col)
        .center(Fill)
        .style(theme::panel)
        .into();
    }

    if k == Kind::Mods {
        if let Some(u) = &s.updates {
            return update_picker(s, u);
        }
        if s.checking_updates {
            return list_box(empty_msg("Checking Modrinth for updates..."));
        }
    }
    if s.files(k).browsing {
        return browser(s, k);
    }
    installed(s, k)
}

fn installed<'a>(s: &'a State, k: Kind) -> Element<'a, Message> {
    let win = s.window;
    let f = s.files(k);
    let shown = filtered(f, &f.filter);
    let selected = f.selected.as_ref().and_then(|n| f.installed.iter().find(|x| &x.filename == n));
    let busy = k == Kind::Mods && (s.updates.is_some() || s.checking_updates);

    let mut toolbar = row![search_box(
        match k {
            Kind::Mods => "Search installed mods",
            Kind::ResourcePacks => "Search installed resource packs",
            Kind::Shaders => "Search installed shaderpacks",
        },
        &f.filter,
        move |t| Message::Manager(win, Msg::Filter(k, t)),
        Fill,
    )]
    .spacing(8)
    .align_y(Alignment::Center);
    if k == Kind::Mods {
        toolbar = toolbar.push(lx(if s.checking_updates { "Checking..." } else { "Check for Updates" }, Look::Ghost, false, (!busy).then(|| Message::Manager(win, Msg::CheckUpdates))));
    }
    toolbar = toolbar
        .push(lx("Add File", Look::Ghost, false, Some(Message::Manager(win, Msg::AddFile(k)))))
        .push(lx("Remove", Look::Ghost, false, selected.is_some().then(|| Message::Manager(win, Msg::Remove(k)))))
        .push(lx("View Folder", Look::Ghost, false, Some(Message::Manager(win, Msg::OpenFolder(Some(k.folder()))))))
        .push(lx(
            match k {
                Kind::Mods => "Download Mods",
                Kind::ResourcePacks => "Download Resource Packs",
                Kind::Shaders => "Download Shaders",
            },
            Look::Primary,
            false,
            (!busy).then(|| Message::Manager(win, Msg::ToggleBrowse(k))),
        ));

    let body: Element<'a, Message> = if shown.is_empty() {
        list_box(empty_msg(match k {
            Kind::Mods => "No mods installed yet.",
            Kind::ResourcePacks => "No resource packs installed yet.",
            Kind::Shaders => "No shaderpacks installed yet.",
        }))
    } else {
        let cards: Vec<Element<'a, Message>> = shown
            .into_iter()
            .map(|item| {
                let on = f.selected.as_deref() == Some(item.filename.as_str());
                let content: Element<'a, Message> = if k == Kind::Mods {
                    let meta = f.meta.get(meta_key(&item.filename));
                    let display = elide(meta.and_then(|x| x.name.as_deref()).unwrap_or(item.name.as_str()), 20);
                    let ver = elide(meta.and_then(|x| x.version.as_deref()).unwrap_or("Local File"), 18);
                    let icon: Element<'a, Message> = match meta.and_then(|x| x.icon.as_ref()) {
                        Some(h) => image(h.clone()).width(40).height(40).content_fit(ContentFit::Cover).border_radius(8).into(),
                        None => container(icons::package(18.0, Color::from_rgb(0.659, 0.333, 0.969))).center(40).style(theme::inst_badge(false)).into(),
                    };
                    let n = item.filename.clone();
                    row![
                        icon,
                        container(column![
                            text(display).size(14).font(theme::SEMIBOLD).color(Color { a: if item.enabled { 1.0 } else { 0.5 }, ..theme::TEXT }).wrapping(iced::widget::text::Wrapping::None),
                            text(ver).size(12).color(theme::TEXT_MUTED).wrapping(iced::widget::text::Wrapping::None),
                        ]
                        .spacing(2))
                        .width(Fill)
                        .clip(true),
                        checkbox(item.enabled)
                            .on_toggle(move |_| Message::Manager(win, Msg::ToggleEnabled(n.clone())))
                            .size(14)
                            .style(theme::blue_checkbox),
                    ]
                    .spacing(10)
                    .align_y(Alignment::Center)
                    .width(Fill)
                    .into()
                } else {
                    let icon: Element<'a, Message> = match f.meta.get(meta_key(&item.filename)).and_then(|x| x.icon.as_ref()) {
                        Some(h) => image(h.clone()).width(40).height(40).content_fit(ContentFit::Cover).border_radius(8).into(),
                        None => container(if k == Kind::Shaders { icons::sun(18.0, theme::TEXT_MUTED) } else { icons::image(18.0, theme::TEXT_MUTED) })
                            .center(40)
                            .style(theme::inst_badge(false))
                            .into(),
                    };
                    let display = elide(item.name.as_str(), 20);
                    row![
                        icon,
                        container(column![
                            text(display).size(14).font(theme::SEMIBOLD).color(Color { a: if item.enabled { 1.0 } else { 0.6 }, ..theme::TEXT }).wrapping(iced::widget::text::Wrapping::None),
                            text(if k == Kind::ResourcePacks { "Resource Pack" } else { "Shader Pack" }).size(12).color(theme::TEXT_MUTED),
                        ]
                        .spacing(2))
                        .width(Fill)
                        .clip(true),
                    ]
                    .spacing(10)
                    .align_y(Alignment::Center)
                    .width(Fill)
                    .into()
                };
                button(content)
                    .width(Fill)
                    .padding(14)
                    .style(theme::content_card(on))
                    .on_press(Message::Manager(win, Msg::Select(k, item.filename.clone())))
                    .into()
            })
            .collect();
        scroll_box(container(card_grid(cards)).padding(iced::Padding { right: 12.0, ..Default::default() }).into())
    };

    let mut col = column![toolbar].spacing(14);
    if k == Kind::Mods {
        if let Some(u) = &s.update_status {
            col = col.push(text(u.as_str()).size(13).font(theme::SEMIBOLD).color(Color::from_rgb(0.29, 0.871, 0.502)));
        }
    }
    col.push(body).height(Fill).into()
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
            let title = elide(x.title.as_str(), 34);
            let current = elide(x.current.as_str(), 18);
            let latest = elide(x.latest.as_str(), 18);
            let ver = |t: String, c: Color| text(t).size(13).color(c).width(150).wrapping(iced::widget::text::Wrapping::None);
            button(row![
                container(checkbox(*on).on_toggle(toggle).size(14).style(theme::blue_checkbox)).width(40).center_x(40),
                row![icons::package(14.0, Color::from_rgb(0.659, 0.333, 0.969)), text(title).size(13).color(theme::TEXT)].spacing(8).align_y(Alignment::Center).width(Fill),
                ver(current, theme::TEXT_MUTED),
                ver(latest, theme::GREEN),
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
    let toolbar = row![
        search_box(k.placeholder(), &f.query, move |t| Message::Manager(win, Msg::Query(k, t)), Fill),
        lx("Add File", Look::Ghost, false, Some(Message::Manager(win, Msg::AddFile(k)))),
        lx("View Folder", Look::Ghost, false, Some(Message::Manager(win, Msg::OpenFolder(Some(k.folder()))))),
        lx("Back to Installed", Look::Ghost, false, Some(Message::Manager(win, Msg::ToggleBrowse(k)))),
    ]
    .spacing(8)
    .align_y(Alignment::Center);

    let body: Element<'a, Message> = if f.searching {
        list_box(empty_msg("Searching Modrinth..."))
    } else if let Some(e) = &f.error {
        list_box(
            container(column![text(e.as_str()).color(theme::TEXT_MUTED), lx("Retry", Look::Ghost, false, Some(Message::Manager(win, Msg::Retry(k))))].spacing(12).align_x(Alignment::Center))
                .padding(iced::Padding { top: 40.0, ..Default::default() })
                .center_x(Fill)
                .into(),
        )
    } else if f.results.is_empty() {
        list_box(empty_msg(match k {
            Kind::Mods => "No mods found.",
            Kind::ResourcePacks => "No resource packs found.",
            Kind::Shaders => "No shaders found.",
        }))
    } else {
        let cards: Vec<Element<'a, Message>> = f
            .results
            .iter()
            .map(|hit| {
                let installed = f.installed_projects.contains(&hit.project_id);
                let install = (f.downloading.is_none() && !installed).then(|| Message::Manager(win, Msg::Install(k, hit.project_id.clone())));
                browser_card(hit, f.icons.get(&hit.project_id), installed, f.downloading.as_deref(), install)
            })
            .collect();
        scroll_box(container(card_grid(cards)).padding(iced::Padding { right: 12.0, ..Default::default() }).into())
    };

    column![toolbar, body].spacing(14).height(Fill).into()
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
