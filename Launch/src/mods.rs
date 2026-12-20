//! Mods tab: a mod manager for one instance. Installed mods (icon, name, version from the jar) with
//! enable switches and delete, a Modrinth browser with one-click install, and the update picker.
//! The list/browser/update state is the Instance Manager's own (`manager::Files`, `manager::Updates`),
//! and both screens run the same `leather_core` calls.
use crate::manager::{meta_key, Files, Updates};
use crate::{icons, smooth_scroll, theme, Message};
use iced::widget::{button, checkbox, column, container, image, pick_list, row, scrollable, space, stack, text, text_input, toggler};
use iced::{Alignment, Color, ContentFit, Element, Fill, Length};
use leather_core::modrinth::{Hit, ModUpdate};
use leather_core::{Instance, ModInfo};

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub enum Pane {
    #[default]
    Installed,
    Browse,
}

const MODS_PAGE_STEP: usize = 100;

pub struct State {
    pub target: Option<String>,
    pub pane: Pane,
    pub files: Files,
    pub checking: bool,
    pub updates: Option<Updates>,
    /// (message, is_error) shown above the list.
    pub status: Option<(String, bool)>,
    pub page_limit: usize,
}

impl Default for State {
    fn default() -> Self {
        Self {
            target: None,
            pane: Pane::default(),
            files: Files::default(),
            checking: false,
            updates: None,
            status: None,
            page_limit: MODS_PAGE_STEP,
        }
    }
}

impl State {
    pub fn reset_page(&mut self) {
        self.page_limit = MODS_PAGE_STEP;
    }

    pub fn show_more(&mut self) {
        self.page_limit = self.page_limit.saturating_add(MODS_PAGE_STEP);
    }
}

#[derive(Debug, Clone)]
pub enum Msg {
    Target(Choice),
    Pane(Pane),
    Filter(String),
    ShowMore,
    Query(String),
    Results(u64, Result<Vec<Hit>, String>),
    Retry,
    Icon(String, Option<image::Handle>),
    Published(String, Vec<String>),
    Install(String),
    Installed(String, Result<(), String>),
    Meta(String, Vec<(String, crate::manager::FileMeta)>),
    Toggle(String),
    AskDelete(String),
    Delete(String),
    AddFile,
    FilePicked(Option<String>),
    OpenFolder,
    CheckUpdates,
    UpdatesFound(Result<Vec<ModUpdate>, String>),
    ToggleUpdate(String),
    ToggleAllUpdates(bool),
    CancelUpdates,
    ApplyUpdates,
    UpdatesApplied(usize, Vec<String>),
    DismissStatus,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Choice {
    pub id: String,
    pub label: String,
}

impl std::fmt::Display for Choice {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.write_str(&self.label)
    }
}

fn loader_name(l: &str) -> &str {
    match l {
        "leather" => "Leather (Fabric)",
        "fabric" => "Fabric",
        "neoforge" => "NeoForge",
        "forge" => "Forge",
        other => other,
    }
}

fn m(msg: Msg) -> Message {
    Message::Mods(msg)
}

fn empty_panel<'a>(title: &'a str, blurb: String) -> Element<'a, Message> {
    container(
        column![
            icons::package(54.0, Color { a: 0.5, ..theme::TEXT_MUTED }),
            text(title).size(19).font(theme::BOLD).color(theme::TEXT),
            text(blurb).size(14).color(theme::TEXT_MUTED).align_x(Alignment::Center),
            space::vertical().height(14),
            button(text("Go to Instances").size(14).font(theme::BOLD))
                .padding([9, 15])
                .style(theme::lx_button(true))
                .on_press(Message::TabSelected(crate::Tab::Instances)),
        ]
        .spacing(6)
        .align_x(Alignment::Center)
        .max_width(420),
    )
    .center(Fill)
    .style(theme::panel)
    .into()
}

fn hint<'a>(t: String) -> Element<'a, Message> {
    container(text(t).size(14).color(theme::TEXT_MUTED).align_x(Alignment::Center))
        .padding(iced::Padding { top: 40.0, ..Default::default() })
        .center_x(Fill)
        .into()
}

fn btn<'a>(label: impl Into<String>, primary: bool, msg: Option<Message>) -> Element<'a, Message> {
    let b = button(text(label.into()).size(13).font(theme::BOLD)).padding([8, 13]);
    let b = if primary { b.style(theme::lx_button(true)) } else { b.style(theme::lx_button_ghost) };
    match msg {
        Some(x) => b.on_press(x).into(),
        None => b.into(),
    }
}

fn search<'a>(placeholder: &'a str, value: &'a str, on: fn(String) -> Msg, width: Length) -> Element<'a, Message> {
    stack![
        text_input(placeholder, value)
            .on_input(move |q| m(on(q)))
            .size(14)
            .padding(iced::Padding { top: 9.0, right: 13.0, bottom: 9.0, left: 34.0 })
            .width(width)
            .style(theme::lx_input),
        container(icons::search(15.0, theme::TEXT_MUTED)).padding([0, 11]).height(Fill).align_y(Alignment::Center),
    ]
    .into()
}

fn scroll<'a>(content: Element<'a, Message>) -> Element<'a, Message> {
    smooth_scroll::smooth(
        scrollable(container(content).padding(iced::Padding { right: 12.0, ..Default::default() }))
            .direction(scrollable::Direction::Vertical(scrollable::Scrollbar::new().width(8).scroller_width(6).margin(0)))
            .style(theme::scroll)
            .width(Fill)
            .height(Fill),
    )
}

fn contains_icase(haystack: &str, needle: &str) -> bool {
    if needle.is_empty() {
        return true;
    }
    if haystack.is_ascii() && needle.is_ascii() {
        let nb = needle.as_bytes();
        haystack.as_bytes().windows(nb.len()).any(|w| w.eq_ignore_ascii_case(nb))
    } else {
        haystack.to_lowercase().contains(&needle.to_lowercase())
    }
}

fn cmp_icase(a: &str, b: &str) -> std::cmp::Ordering {
    let (ab, bb) = (a.as_bytes(), b.as_bytes());
    let len = ab.len().min(bb.len());
    let mut i = 0;
    while i < len {
        let ca = ab[i].to_ascii_lowercase();
        let cb = bb[i].to_ascii_lowercase();
        if ca != cb {
            return ca.cmp(&cb);
        }
        i += 1;
    }
    ab.len().cmp(&bb.len())
}

fn row_style(_: &iced::Theme) -> container::Style {
    container::Style {
        background: Some(iced::Background::Color(Color { a: 0.03, ..Color::WHITE })),
        border: iced::Border { color: Color { a: 0.06, ..Color::WHITE }, width: 1.0, radius: iced::border::radius(8) },
        ..Default::default()
    }
}

fn tab_button<'a>(label: String, on: bool, msg: Message) -> Element<'a, Message> {
    button(text(label).size(13).font(theme::BOLD))
        .padding([8, 14])
        .style(move |_, status| {
            let hover = matches!(status, button::Status::Hovered | button::Status::Pressed);
            button::Style {
                background: Some(iced::Background::Color(Color { a: if on { 0.12 } else if hover { 0.06 } else { 0.0 }, ..Color::WHITE })),
                text_color: if on { theme::TEXT } else { theme::TEXT_MUTED },
                border: iced::border::rounded(7),
                ..Default::default()
            }
        })
        .on_press(msg)
        .into()
}

fn size_label(bytes: u64) -> String {
    if bytes >= 1024 * 1024 {
        format!("{:.1} MB", bytes as f64 / (1024.0 * 1024.0))
    } else {
        format!("{} KB", (bytes / 1024).max(1))
    }
}

pub fn view<'a>(s: &'a State, instances: &'a [Instance]) -> Element<'a, Message> {
    let target = s.target.as_ref().and_then(|id| instances.iter().find(|i| &i.id == id));
    let f = &s.files;
    let enabled = f.installed.iter().filter(|x| x.enabled).count();

    let sub = match target {
        Some(t) => format!("{} · {} · {} · {} installed, {} enabled", t.name, t.version, loader_name(&t.mod_loader), f.installed.len(), enabled),
        None => "Create an instance first - mods install into an instance".to_string(),
    };
    let title = column![text("Mods").size(30).font(theme::BOLD).color(theme::TEXT), text(sub).size(13).color(theme::TEXT_MUTED)].spacing(4);

    let mut toolbar = row![].spacing(10).align_y(Alignment::Center);
    if !instances.is_empty() {
        let label = |i: &Instance| format!("{} - {}", i.name, i.version);
        let choices: Vec<Choice> = instances.iter().map(|i| Choice { id: i.id.clone(), label: label(i) }).collect();
        let selected = target.map(|t| Choice { id: t.id.clone(), label: label(t) });
        toolbar = toolbar.push(pick_list(choices, selected, |c| m(Msg::Target(c))).padding([9, 13]).text_size(14).style(theme::pick_list).menu_style(theme::pick_menu));
    }
    let head = row![title, space::horizontal(), toolbar].spacing(24).align_y(Alignment::End);

    let body: Element<'a, Message> = match target {
        None => empty_panel("No instance selected", "Mods are installed into an instance, so create or import one first.".into()),
        Some(t) if t.mod_loader == "none" => empty_panel(
            "No Mod Loader Installed",
            format!("{} runs vanilla, so it cannot load mods. Install Fabric or NeoForge from the Instance Manager.", t.name),
        ),
        Some(t) => {
            let busy = s.checking || s.updates.is_some();
            let tabs = row![
                tab_button(format!("Installed ({})", f.installed.len()), s.pane == Pane::Installed && !busy, m(Msg::Pane(Pane::Installed))),
                tab_button("Browse Modrinth".into(), s.pane == Pane::Browse && !busy, m(Msg::Pane(Pane::Browse))),
            ]
            .spacing(4);
            let actions = row![
                btn(if s.checking { "Checking..." } else { "Check for Updates" }, false, (!busy).then(|| m(Msg::CheckUpdates))),
                btn("Add File", false, Some(m(Msg::AddFile))),
                btn("Open Folder", false, Some(m(Msg::OpenFolder))),
            ]
            .spacing(8);
            let bar = row![tabs, space::horizontal(), actions].align_y(Alignment::Center);

            let list = if let Some(u) = &s.updates {
                update_picker(u)
            } else if s.checking {
                hint("Checking Modrinth for updates...".into())
            } else if s.pane == Pane::Browse {
                browser(s, t)
            } else {
                installed(s)
            };

            let mut col = column![bar].spacing(14);
            if let Some((msg, err)) = &s.status {
                col = col.push(
                    container(
                        row![
                            text(msg.as_str()).size(13).color(if *err { theme::RED_SOFT } else { theme::GREEN }).width(Fill),
                            button(icons::x(14.0, theme::TEXT_MUTED)).padding(4).style(theme::plain_icon_button).on_press(m(Msg::DismissStatus)),
                        ]
                        .align_y(Alignment::Center),
                    )
                    .padding([8, 12])
                    .style(row_style),
                );
            }
            container(col.push(container(list).height(Fill)).height(Fill)).padding(16).width(Fill).height(Fill).style(theme::panel).into()
        }
    };

    container(column![head, space::vertical().height(24), body].height(Fill)).padding([32, 40]).width(Fill).height(Fill).into()
}

fn installed<'a>(s: &'a State) -> Element<'a, Message> {
    let f = &s.files;
    let q = f.filter.trim();
    let display = |x: &'a ModInfo| f.meta.get(meta_key(&x.filename)).and_then(|mm| mm.name.as_deref()).unwrap_or(x.name.as_str());
    let mut shown: Vec<(&'a ModInfo, &'a str)> = f
        .installed
        .iter()
        .filter_map(|x| {
            let name = display(x);
            if q.is_empty() || contains_icase(&x.filename, q) || contains_icase(name, q) {
                Some((x, name))
            } else {
                None
            }
        })
        .collect();
    shown.sort_by(|a, b| cmp_icase(a.1, b.1));

    let list: Element<'a, Message> = if f.installed.is_empty() {
        hint("No mods installed yet. Browse Modrinth to add some.".into())
    } else if shown.is_empty() {
        hint(format!("No installed mods match “{}”.", f.filter))
    } else {
        let total = shown.len();
        let take = total.min(s.page_limit.max(MODS_PAGE_STEP));
        let mut col = column(shown.into_iter().take(take).map(|(x, name)| mod_row(f, x, name))).spacing(6);
        if total > take {
            let remaining = total - take;
            col = col.push(
                container(
                    button(text(format!("Show more ({remaining} remaining)")).size(13).font(theme::SEMIBOLD))
                        .padding([9, 16])
                        .style(theme::lx_button_ghost)
                        .on_press(m(Msg::ShowMore)),
                )
                .padding([8, 0])
                .center_x(Fill),
            );
        }
        scroll(col.into())
    };
    column![search("Search installed mods", &f.filter, Msg::Filter, Fill), list].spacing(12).height(Fill).into()
}

fn mod_row<'a>(f: &'a Files, x: &'a ModInfo, name: &'a str) -> Element<'a, Message> {
    let meta = f.meta.get(meta_key(&x.filename));
    let fade = if x.enabled { 1.0 } else { 0.45 };
    let icon: Element<'a, Message> = match meta.and_then(|mm| mm.icon.clone()) {
        Some(h) => image(h).width(36).height(36).content_fit(ContentFit::Contain).opacity(fade).into(),
        None => container(icons::package(18.0, Color { a: 0.5 * fade, ..Color::WHITE })).center(36).style(theme::flat(Color { a: 0.08, ..Color::WHITE })).into(),
    };
    let version = meta.and_then(|mm| mm.version.as_deref()).unwrap_or("Unknown version");
    let file = x.filename.clone();
    container(
        row![
            icon,
            column![
                text(name).size(14).font(theme::SEMIBOLD).color(Color { a: fade, ..theme::TEXT }).wrapping(iced::widget::text::Wrapping::None),
                text(format!("{version} · {}", meta_key(&x.filename))).size(12).color(theme::TEXT_MUTED).wrapping(iced::widget::text::Wrapping::None),
            ]
            .spacing(2)
            .width(Fill),
            text(size_label(x.size)).size(12).color(theme::TEXT_MUTED),
            toggler(x.enabled).on_toggle({
                let file = file.clone();
                move |_| m(Msg::Toggle(file.clone()))
            })
            .size(18)
            .style(theme::switch),
            button(icons::trash(15.0, theme::RED_SOFT)).padding(7).style(theme::plain_icon_button).on_press(m(Msg::AskDelete(file))),
        ]
        .spacing(14)
        .align_y(Alignment::Center),
    )
    .padding([10, 14])
    .width(Fill)
    .clip(true)
    .style(row_style)
    .into()
}

fn browser<'a>(s: &'a State, t: &'a Instance) -> Element<'a, Message> {
    let f = &s.files;
    let list: Element<'a, Message> = if f.searching {
        hint("Searching Modrinth...".into())
    } else if let Some(err) = &f.error {
        container(column![text(err.as_str()).color(theme::TEXT_MUTED), btn("Retry", false, Some(m(Msg::Retry)))].spacing(12).align_x(Alignment::Center))
            .padding(iced::Padding { top: 40.0, ..Default::default() })
            .center_x(Fill)
            .into()
    } else if f.results.is_empty() {
        hint(if f.query.is_empty() { "No mods found.".to_string() } else { format!("No mods found for “{}” on {}.", f.query, t.version) })
    } else {
        let names: Vec<&str> = f.installed.iter().map(|x| x.filename.as_str()).collect();
        scroll(
            column(f.results.iter().map(|hit| {
                let published = f.published.get(&hit.project_id).map(Vec::as_slice).unwrap_or(&[]);
                let installed = leather_core::modrinth::has_installed_file(&names, published);
                result_row(hit, f.icons.get(&hit.project_id), installed, f.downloading.as_deref())
            }))
            .spacing(8)
            .into(),
        )
    };
    column![search("Search Modrinth...", &f.query, Msg::Query, Fill), list].spacing(12).height(Fill).into()
}

fn result_row<'a>(hit: &'a Hit, icon: Option<&'a image::Handle>, installed: bool, downloading: Option<&str>) -> Element<'a, Message> {
    let icon_el: Element<'a, Message> = match icon {
        Some(h) => image(h.clone()).width(40).height(40).content_fit(ContentFit::Cover).border_radius(6).into(),
        None => container(icons::package(20.0, Color { a: 0.5, ..Color::WHITE })).center(40).style(theme::flat(Color { a: 0.1, ..Color::WHITE })).into(),
    };
    let label = if downloading == Some(hit.project_id.as_str()) {
        "Installing..."
    } else if installed {
        "Installed"
    } else {
        "Install"
    };
    let install = btn(label, false, (downloading.is_none() && !installed).then(|| m(Msg::Install(hit.project_id.clone()))));
    let desc: &str = match hit.description.char_indices().nth(160) {
        Some((idx, _)) => &hit.description[..idx],
        None => hit.description.as_str(),
    };
    container(
        row![
            icon_el,
            column![text(hit.title.as_str()).size(14).font(theme::BOLD).color(theme::TEXT), text(desc).size(12).color(theme::TEXT_MUTED)].spacing(2).width(Fill),
            install,
        ]
        .spacing(12)
        .align_y(Alignment::Center),
    )
    .padding([12, 14])
    .width(Fill)
    .style(row_style)
    .into()
}

/// Every mod with a newer version, all ticked; nothing changes until "Update".
fn update_picker<'a>(u: &'a Updates) -> Element<'a, Message> {
    let all = u.items.iter().all(|(_, on)| *on);
    let chosen = u.items.iter().filter(|(_, on)| *on).count();
    let head = row![
        checkbox(all).on_toggle(|v| m(Msg::ToggleAllUpdates(v))).size(14).style(theme::blue_checkbox),
        text(format!("{} updates available", u.items.len())).size(14).font(theme::BOLD).color(theme::TEXT).width(Fill),
        btn("Cancel", false, (!u.applying).then(|| m(Msg::CancelUpdates))),
        btn(if u.applying { "Updating...".to_string() } else { format!("Update ({chosen})") }, true, (!u.applying && chosen > 0).then(|| m(Msg::ApplyUpdates))),
    ]
    .spacing(12)
    .align_y(Alignment::Center);
    let rows = column(u.items.iter().map(|(x, on)| {
        let file = x.filename.clone();
        container(
            row![
                checkbox(*on).on_toggle(move |_| m(Msg::ToggleUpdate(file.clone()))).size(14).style(theme::blue_checkbox),
                text(x.title.as_str()).size(13).color(theme::TEXT).width(Fill),
                text(x.current.as_str()).size(12).color(theme::TEXT_MUTED).width(150).wrapping(iced::widget::text::Wrapping::None),
                text("→").size(12).color(theme::TEXT_MUTED),
                text(x.latest.as_str()).size(12).color(theme::GREEN).width(150).wrapping(iced::widget::text::Wrapping::None),
            ]
            .spacing(12)
            .align_y(Alignment::Center),
        )
        .padding([9, 14])
        .width(Fill)
        .style(row_style)
        .into()
    }))
    .spacing(6);
    column![head, scroll(rows.into())].spacing(12).height(Fill).into()
}
