//! "New Instance" dialog: Custom, Leather Client, Import File, Import to Leather, Modrinth Packs.
// People say this breaks, but I can't reproduce it so uhhhhhh
use crate::{icons, theme, Message};
use iced::widget::{button, checkbox, column, container, image, mouse_area, pick_list, radio, row, scrollable, space, text, text_input};
use iced::{Alignment, Color, Element, Fill, Length};
use leather_core::modrinth::Hit;
use leather_core::{LauncherImportCandidate, VersionListEntry, LEATHER_VERSIONS};
use std::collections::HashMap;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub enum Tab {
    #[default]
    Custom,
    Leather,
    Import,
    ImportLeather,
    Modrinth,
}

#[derive(Debug, Clone)]
pub enum Pending {
    File(String),
    Modrinth(String),
}

pub struct State {
    pub tab: Tab,
    pub name: String,
    pub versions: Vec<VersionListEntry>,
    pub loading_versions: bool,
    pub version_search: String,
    pub filter_releases: bool,
    pub filter_snapshots: bool,
    pub selected_version: String,
    pub loader: String,
    pub include_companion: bool,
    pub leather_dropdown: bool,
    /// Supported Leather versions, refreshed from the CDN manifest when the dialog opens.
    pub leather_versions: Vec<(String, String)>,
    // Modrinth packs
    pub pack_query: String,
    pub pack_seq: u64,
    pub pack_results: Vec<Hit>,
    pub pack_searching: bool,
    pub pack_error: Option<String>,
    pub pack_installing: Option<String>,
    pub pack_icons: HashMap<String, image::Handle>,
    // Import to Leather
    pub import_source: String,
    pub import_version: String,
    pub import_candidates: Vec<LauncherImportCandidate>,
    pub import_scanning: bool,
    pub import_folder: String,
    pub import_name: String,
    pub import_placeholder: String,
    pub import_busy: bool,
    pub import_error: String,
    pub busy_message: Option<String>,
}

impl Default for State {
    fn default() -> Self {
        Self {
            tab: Tab::Leather,
            name: String::new(),
            versions: Vec::new(),
            loading_versions: false,
            version_search: String::new(),
            filter_releases: true,
            filter_snapshots: false,
            selected_version: LEATHER_VERSIONS.first().map(|(v, _)| v.to_string()).unwrap_or_default(),
            loader: "none".into(),
            include_companion: true,
            leather_dropdown: false,
            leather_versions: LEATHER_VERSIONS.iter().map(|(v, l)| (v.to_string(), l.to_string())).collect(),
            pack_query: String::new(),
            pack_seq: 0,
            pack_results: Vec::new(),
            pack_searching: false,
            pack_error: None,
            pack_installing: None,
            pack_icons: HashMap::new(),
            import_source: "Dawn".into(),
            import_version: "1.21.1".into(),
            import_candidates: Vec::new(),
            import_scanning: false,
            import_folder: String::new(),
            import_name: String::new(),
            import_placeholder: "Dawn imported to Leather".into(),
            import_busy: false,
            import_error: String::new(),
            busy_message: None,
        }
    }
}

#[derive(Debug, Clone)]
pub enum Msg {
    Tab(Tab),
    Name(String),
    VersionsLoaded(Result<Vec<VersionListEntry>, String>),
    RefreshVersions,
    VersionSearch(String),
    Releases(bool),
    Snapshots(bool),
    SelectVersion(String),
    Loader(String),
    IncludeCompanion(bool),
    ToggleLeatherDropdown,
    LeatherVersionsLoaded(Result<Vec<(String, String)>, String>),
    PickLeatherVersion(String),
    Create,
    Created(Result<leather_core::Instance, String>),
    Close,
    // Modrinth packs
    PackQuery(String),
    PackSearch,
    PackResults(u64, Result<Vec<Hit>, String>),
    PackIcon(String, Option<image::Handle>),
    InstallPack(String),
    // File import
    BrowsePack,
    PackFilePicked(Option<String>),
    PackInstalled(Result<leather_core::Instance, String>),
    ApprovedUntrusted(bool),
    // Import to Leather
    ImportSource(String),
    ImportVersion(String),
    Candidates(Vec<LauncherImportCandidate>),
    PickCandidate(String),
    ImportFolder(String),
    ImportName(String),
    BrowseFolder,
    FolderPicked(Option<String>),
    RunImport,
    Imported(Result<leather_core::Instance, String>),
}

/// A `pick_list` row that carries a stable value next to its label.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Opt {
    pub value: String,
    pub label: String,
}

impl std::fmt::Display for Opt {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.write_str(&self.label)
    }
}

fn label_text<'a>(s: &'a str) -> Element<'a, Message> {
    text(s.to_uppercase()).size(12).font(theme::BOLD).color(theme::TEXT_MUTED).into()
}

fn field_input<'a>(placeholder: &'a str, value: &'a str, on_input: impl Fn(String) -> Message + 'a) -> Element<'a, Message> {
    text_input(placeholder, value).on_input(on_input).size(14).padding([10, 14]).style(theme::modal_input).into()
}

fn nav<'a>(label: &'a str, icon: iced::widget::svg::Svg<'a>, tab: Tab, current: Tab) -> Element<'a, Message> {
    let active = tab == current;
    button(row![icon, text(label).size(14).font(theme::MEDIUM).wrapping(iced::widget::text::Wrapping::None)].spacing(10).align_y(Alignment::Center))
        .width(Fill)
        .padding([10, 12])
        .style(theme::modal_nav(active))
        .on_press(Message::NewInstance(Msg::Tab(tab)))
        .into()
}

fn divider<'a>() -> Element<'a, Message> {
    container(space::horizontal().height(1)).width(Fill).style(theme::flat(Color { a: 0.06, ..Color::WHITE })).into()
}

fn custom_tab<'a>(s: &'a State) -> Element<'a, Message> {
    let q = s.version_search.to_lowercase();
    let rows = s
        .versions
        .iter()
        .filter(|v| match v.version_type.as_str() {
            "release" => s.filter_releases,
            "snapshot" => s.filter_snapshots,
            _ => s.filter_snapshots,
        })
        .filter(|v| q.is_empty() || v.id.to_lowercase().contains(&q))
        .map(|v| {
            let on = s.selected_version == v.id;
            button(row![
                text(v.id.as_str()).size(13).color(if on { Color::from_rgb(0.769, 0.710, 0.992) } else { theme::TEXT }).width(Fill),
                text(v.version_type.as_str()).size(11).color(theme::TEXT_MUTED).width(80),
            ])
            .width(Fill)
            .padding([8, 14])
            .style(theme::version_row(on))
            .on_press(Message::NewInstance(Msg::SelectVersion(v.id.clone())))
            .into()
        });
    let list: Element<'a, Message> = if s.loading_versions {
        container(text("Loading versions...").size(13).color(theme::TEXT_MUTED)).padding(24).center_x(Fill).into()
    } else {
        scrollable(column(rows))
            .direction(scrollable::Direction::Vertical(scrollable::Scrollbar::new().width(8).scroller_width(6).margin(0)))
            .style(theme::scroll)
            .height(Fill)
            .into()
    };
    let header = container(row![
        text("VERSION").size(11).font(theme::BOLD).color(theme::TEXT_MUTED).width(Fill),
        text("TYPE").size(11).font(theme::BOLD).color(theme::TEXT_MUTED).width(80),
    ])
    .padding([8, 14])
    .width(Fill)
    .style(theme::flat(Color { a: 0.05, ..Color::WHITE }));
    let search = container(
        row![
            icons::search(14.0, theme::TEXT_MUTED),
            text_input("Search version...", &s.version_search).on_input(|t| Message::NewInstance(Msg::VersionSearch(t))).size(13).padding(0).style(theme::bare_input),
        ]
        .spacing(8)
        .align_y(Alignment::Center),
    )
    .padding([10, 14])
    .width(Fill)
    .style(theme::flat(Color { a: 0.03, ..Color::WHITE }));
    let listbox = container(column![header, container(list).height(Fill), search])
        .width(Fill)
        .height(Fill)
        .style(theme::version_box);

    let loader_ids: [&'static str; 4] = ["none", "fabric", "forge", "neoforge"];
    let current: Option<&'static str> = loader_ids.iter().copied().find(|l| *l == s.loader);
    let loaders = loader_ids.iter().copied().fold(column![].spacing(10), |c, l| {
        let name = if l == "none" { "None".to_string() } else { format!("{}{}", &l[..1].to_uppercase(), &l[1..]) };
        c.push(radio(name, l, current, |v| Message::NewInstance(Msg::Loader(v.to_string()))).size(14).text_size(13).style(theme::violet_radio))
    });
    let side = column![
        column![
            label_text("Filter"),
            checkbox(s.filter_releases).label("Releases").on_toggle(|v| Message::NewInstance(Msg::Releases(v))).size(14).text_size(13).style(theme::violet_checkbox),
            checkbox(s.filter_snapshots).label("Snapshots").on_toggle(|v| Message::NewInstance(Msg::Snapshots(v))).size(14).text_size(13).style(theme::violet_checkbox),
            button(text("Refresh").size(12).center().width(Fill)).width(Fill).padding(8).style(theme::soft_button(false)).on_press(Message::NewInstance(Msg::RefreshVersions)),
        ]
        .spacing(10),
        column![label_text("Mod Loader"), loaders].spacing(10),
    ]
    .spacing(20)
    .width(200);
    row![listbox, side].spacing(16).height(Fill).into()
}

fn leather_tab<'a>(s: &'a State) -> Element<'a, Message> {
    let current = s.leather_versions.iter().find(|(v, _)| *v == s.selected_version).map(|(_, l)| l.as_str()).unwrap_or("Select Version");
    let head = button(
        row![
            row![icons::package(16.0, theme::TEXT), text(current).size(14)].spacing(12).align_y(Alignment::Center),
            space::horizontal(),
            container(text("Leather Client").size(11).font(theme::BOLD).color(theme::BRAND)).padding([2, 8]).style(theme::chip_brand),
            text(if s.leather_dropdown { "▲" } else { "▼" }).size(12).color(theme::TEXT_MUTED),
        ]
        .spacing(8)
        .align_y(Alignment::Center),
    )
    .width(Fill)
    .padding([12, 14])
    .style(theme::version_row_card)
    .on_press(Message::NewInstance(Msg::ToggleLeatherDropdown));
    let mut col = column![label_text("Leather Client Version"), head].spacing(8);
    if s.leather_dropdown {
        let items = s.leather_versions.iter().fold(column![], |c, (v, l)| {
            let on = s.selected_version == *v;
            c.push(
                button(row![icons::package(16.0, if on { Color::from_rgb(0.655, 0.545, 0.980) } else { theme::TEXT_MUTED }), text(l.clone()).size(14).color(if on { theme::TEXT } else { theme::TEXT_MUTED })].spacing(12).align_y(Alignment::Center))
                    .width(Fill)
                    .padding([12, 16])
                    .style(theme::dropdown_item(on))
                    .on_press(Message::NewInstance(Msg::PickLeatherVersion(v.clone()))),
            )
        });
        let items = scrollable(items)
            .direction(scrollable::Direction::Vertical(scrollable::Scrollbar::new().width(8).scroller_width(6).margin(0)))
            .style(theme::scroll)
            .height(Length::Shrink);
        col = col.push(container(items).max_height(260.0).style(theme::modal_card).clip(true));
    }
    col.push(text("Leather Client includes custom PvP optimizations, HUD overlays, and performance mods. All other options are pre-configured.").size(13).color(theme::TEXT_MUTED)).into()
}

fn import_file_tab<'a>() -> Element<'a, Message> {
    container(
        column![
            icons::package(64.0, theme::TEXT_MUTED),
            text("Import Modpack File").size(24).color(theme::TEXT),
            text("Select a .zip or .mrpack file to extract and import into Leather Client.").size(14).color(theme::TEXT_MUTED).align_x(Alignment::Center),
            space::vertical().height(16),
            button(text("Browse Files...").size(16).font(theme::BOLD).color(Color::BLACK))
                .padding([16, 32])
                .style(theme::white_button)
                .on_press(Message::NewInstance(Msg::BrowsePack)),
        ]
        .spacing(16)
        .align_x(Alignment::Center)
        .max_width(420),
    )
    .center(Fill)
    .into()
}

fn modrinth_tab<'a>(s: &'a State) -> Element<'a, Message> {
    let search = row![
        text_input("e.g. Fabulously Optimized, Cobblemon...", &s.pack_query)
            .on_input(|t| Message::NewInstance(Msg::PackQuery(t)))
            .on_submit(Message::NewInstance(Msg::PackSearch))
            .size(14)
            .padding([10, 16])
            .width(Fill)
            .style(theme::modal_input),
        button(text(if s.pack_searching { "Searching..." } else { "Search" }).size(14).font(theme::BOLD))
            .padding([10, 20])
            .style(theme::lx_button(true))
            .on_press(Message::NewInstance(Msg::PackSearch)),
    ]
    .spacing(12);

    let list: Element<'a, Message> = if let (Some(err), false) = (&s.pack_error, s.pack_searching) {
        container(
            column![
                text(err.as_str()).color(theme::TEXT_MUTED),
                button(text("Retry").size(14).font(theme::BOLD).color(Color::BLACK)).padding([8, 16]).style(theme::white_button).on_press(Message::NewInstance(Msg::PackSearch)),
            ]
            .spacing(12)
            .align_x(Alignment::Center),
        )
        .padding(iced::Padding { top: 40.0, ..Default::default() })
        .center_x(Fill)
        .into()
    } else if s.pack_results.is_empty() && !s.pack_searching {
        container(text(if s.pack_query.trim().is_empty() { "Search for Modrinth modpacks above to install with 1-click." } else { "No modpacks found." }).color(theme::TEXT_MUTED))
            .padding(iced::Padding { top: 40.0, ..Default::default() })
            .center_x(Fill)
            .into()
    } else {
        column(s.pack_results.iter().map(|hit| {
            let icon: Element<'a, Message> = match s.pack_icons.get(&hit.project_id) {
                Some(h) => image(h.clone()).width(40).height(40).into(),
                None => icons::package(40.0, theme::TEXT).into(),
            };
            let busy = s.pack_installing.as_deref() == Some(hit.project_id.as_str());
            let mut btn = button(text(if busy { "Installing..." } else { "Install" }).size(14).font(theme::BOLD).color(Color::BLACK)).padding([8, 16]).style(theme::white_button);
            if s.pack_installing.is_none() {
                btn = btn.on_press(Message::NewInstance(Msg::InstallPack(hit.project_id.clone())));
            }
            let desc: String = hit.description.chars().take(70).collect();
            container(
                row![
                    icon,
                    column![text(hit.title.as_str()).size(15).font(theme::BOLD).color(theme::TEXT), text(format!("{desc}...")).size(12).color(theme::TEXT_MUTED)].spacing(2).width(Fill),
                    btn,
                ]
                .spacing(12)
                .align_y(Alignment::Center),
            )
            .padding([12, 16])
            .width(Fill)
            .style(theme::flat_card(Color { a: 0.4, ..Color::BLACK }))
            .into()
        }))
        .spacing(12)
        .into()
    };
    column![
        text("Search Modrinth Modpacks").size(20).color(theme::TEXT),
        search,
        scrollable(container(list).padding(iced::Padding { right: 10.0, ..Default::default() }))
            .direction(scrollable::Direction::Vertical(scrollable::Scrollbar::new().width(8).scroller_width(6).margin(0)))
            .style(theme::scroll)
            .height(Fill),
    ]
    .spacing(12)
    .height(Fill)
    .into()
}

fn supported(c: &LauncherImportCandidate, versions: &[(String, String)]) -> bool {
    c.loader == "Fabric" && c.version.as_deref().map_or(false, |v| versions.iter().any(|(lv, _)| lv == v))
}

fn import_leather_tab<'a>(s: &'a State) -> Element<'a, Message> {
    let sources: Vec<String> = ["Dawn", "Feather", "Lunar", "Prism", "Other"].iter().map(|x| x.to_string()).collect();
    let versions: Vec<String> = s.leather_versions.iter().map(|(v, _)| v.clone()).collect();
    let picker = |p: iced::widget::PickList<'a, String, Vec<String>, String, Message>| p.padding([9, 13]).text_size(14).style(theme::pick_list).menu_style(theme::pick_menu).width(Fill);
    let top = row![
        column![text("Launcher").size(13).color(theme::TEXT_MUTED), picker(pick_list(sources, Some(s.import_source.clone()), |v| Message::NewInstance(Msg::ImportSource(v))))].spacing(6).width(Fill),
        column![text("Minecraft version").size(13).color(theme::TEXT_MUTED), picker(pick_list(versions, Some(s.import_version.clone()), |v| Message::NewInstance(Msg::ImportVersion(v))))].spacing(6).width(Fill),
    ]
    .spacing(12);

    let mut col = column![
        text("Copy a Dawn, Feather, or Lunar game folder into a new Leather instance. Your original files stay where they are. Fabric mods, worlds, settings, packs, and servers are copied; client specific mods are skipped.").size(13).color(theme::TEXT_MUTED),
        top,
    ]
    .spacing(14);

    let other = s.import_source == "Other";
    if !other && s.import_scanning {
        col = col.push(text(format!("Looking for {} instances…", s.import_source)).size(13).color(theme::TEXT_MUTED));
    }
    if !other && !s.import_scanning && !s.import_candidates.is_empty() {
        let opts: Vec<Opt> = s.import_candidates.iter().map(|c| Opt { value: c.path.clone(), label: format!("{} - {} - {}", c.name, c.version.clone().unwrap_or_else(|| "version unknown".into()), c.loader) }).collect();
        let sel = opts.iter().find(|o| o.value == s.import_folder).cloned();
        col = col.push(column![
            text("Instance").size(13).color(theme::TEXT_MUTED),
            pick_list(opts, sel, |o| Message::NewInstance(Msg::PickCandidate(o.value))).placeholder("Select an instance").width(Fill).padding([9, 13]).text_size(14).style(theme::pick_list).menu_style(theme::pick_menu),
        ].spacing(6));
    }
    if other || (!s.import_scanning && s.import_candidates.is_empty()) {
        col = col.push(column![
            text("Game folder").size(13).color(theme::TEXT_MUTED),
            row![
                field_input("Select the folder containing mods, saves, or options.txt", &s.import_folder, |t| Message::NewInstance(Msg::ImportFolder(t))),
                button(text("Browse").size(14)).padding([10, 16]).style(theme::soft_button(false)).on_press(Message::NewInstance(Msg::BrowseFolder)),
            ].spacing(8),
        ].spacing(6));
        if !other && !s.import_scanning {
            col = col.push(text("No local instances found. Browse to this launcher's game folder.").size(13).color(theme::TEXT_MUTED));
        }
    }
    let chosen = s.import_candidates.iter().find(|c| c.path == s.import_folder);
    if let Some(c) = chosen {
        if c.loader != "Fabric" {
            let why = if c.loader == "Unknown" { "Loader cannot be verified for this profile.".to_string() } else { format!("This is {}, not Fabric.", c.loader) };
            col = col.push(text(format!("{why} Use a normal non-Leather instance instead.")).size(13).color(theme::RED_SOFT));
        } else if !supported(c, &s.leather_versions) {
            col = col.push(text("This Minecraft version is not supported by Leather Companion.").size(13).color(theme::RED_SOFT));
        }
    }
    col = col.push(column![
        text("New Leather instance name").size(13).color(theme::TEXT_MUTED),
        field_input(&s.import_placeholder, &s.import_name, |t| Message::NewInstance(Msg::ImportName(t))),
    ].spacing(6));
    if !s.import_error.is_empty() {
        col = col.push(text(s.import_error.as_str()).size(13).color(theme::RED_SOFT));
    }
    let ok = !s.import_folder.trim().is_empty() && !s.import_busy && chosen.map_or(true, |c| supported(c, &s.leather_versions));
    let go = button(text(if s.import_busy { "Importing…" } else { "Import to Leather" }).size(14).font(theme::BOLD)).padding([9, 15]).style(theme::lx_button(true));
    col = col.push(if ok { go.on_press(Message::NewInstance(Msg::RunImport)) } else { go });
    scrollable(col).direction(scrollable::Direction::Vertical(scrollable::Scrollbar::new().width(8).scroller_width(6).margin(0))).style(theme::scroll).height(Fill).into()
}

pub fn view<'a>(s: &'a State) -> Element<'a, Message> {
    let header = container(
        row![
            text("New Instance").size(20).font(theme::SEMIBOLD).color(theme::TEXT),
            space::horizontal(),
            button(icons::x(18.0, theme::TEXT_MUTED)).padding(4).style(theme::plain_icon_button).on_press(Message::NewInstance(Msg::Close)),
        ]
        .align_y(Alignment::Center),
    )
    .padding([20, 24])
    .width(Fill);

    let sidebar = container(
        column![
            nav("Custom", icons::layers(18.0, theme::TEXT), Tab::Custom, s.tab),
            divider(),
            nav("Leather Client", icons::package(18.0, theme::TEXT), Tab::Leather, s.tab),
            divider(),
            nav("Import File", icons::download(18.0, theme::TEXT), Tab::Import, s.tab),
            nav("Import to Leather", icons::folder(18.0, theme::TEXT), Tab::ImportLeather, s.tab),
            divider(),
            nav("Modrinth Packs", icons::package(18.0, theme::TEXT), Tab::Modrinth, s.tab),
        ]
        .spacing(4),
    )
    .width(190)
    .height(Fill)
    .padding(12);

    let mut content = column![].spacing(20).height(Fill);
    if !matches!(s.tab, Tab::Import | Tab::ImportLeather | Tab::Modrinth) {
        content = content.push(
            column![
                label_text("Instance Name"),
                field_input(if s.tab == Tab::Leather { "My Leather Instance" } else { "My Instance" }, &s.name, |t| Message::NewInstance(Msg::Name(t))),
            ]
            .spacing(8),
        );
    }
    content = content.push(match s.tab {
        Tab::Custom => custom_tab(s),
        Tab::Leather => leather_tab(s),
        Tab::Import => import_file_tab(),
        Tab::ImportLeather => import_leather_tab(s),
        Tab::Modrinth => modrinth_tab(s),
    });

    let body = row![
        sidebar,
        container(space::vertical().width(1)).height(Fill).style(theme::flat(Color { a: 0.06, ..Color::WHITE })),
        container(content).padding([20, 24]).width(Fill).height(Fill),
    ]
    .height(Fill);

    let mut card = column![header, divider(), body].height(Fill);

    if s.tab == Tab::Custom && leather_core::is_companion_mod_available(&s.selected_version, &s.loader) {
        card = card.push(
            container(
                row![
                    column![
                        row![icons::package(16.0, Color::from_rgb(0.345, 0.396, 0.949)), text("Leather Companion Available!").font(theme::BOLD).color(Color::from_rgb(0.345, 0.396, 0.949))].spacing(8).align_y(Alignment::Center),
                        text(format!("A build of the Leather Companion Mod supports {} ({}).", s.selected_version, s.loader)).size(13).color(theme::TEXT_MUTED),
                    ]
                    .spacing(4)
                    .width(Fill),
                    container(checkbox(s.include_companion).label("Install Automatically").on_toggle(|v| Message::NewInstance(Msg::IncludeCompanion(v))).size(18).style(theme::violet_checkbox))
                        .padding([8, 16])
                        .style(theme::flat_card(Color { a: 0.3, ..Color::BLACK })),
                ]
                .align_y(Alignment::Center),
            )
            .padding([16, 24])
            .width(Fill)
            .style(theme::flat(Color { r: 0.345, g: 0.396, b: 0.949, a: 0.08 })),
        );
    }

    let creatable = !matches!(s.tab, Tab::Import | Tab::ImportLeather);
    let ok_enabled = !s.selected_version.is_empty();
    let create = button(text("Create").size(14).font(theme::SEMIBOLD)).padding([10, 28]).style(theme::modal_ok(ok_enabled));
    let mut footer = row![space::horizontal(), button(text("Cancel").size(14)).padding([10, 24]).style(theme::modal_cancel).on_press(Message::NewInstance(Msg::Close))].spacing(10);
    if creatable {
        footer = footer.push(if ok_enabled { create.on_press(Message::NewInstance(Msg::Create)) } else { create });
    }
    card = card.push(divider()).push(container(footer).padding([16, 24]));

    let mut panel: Element<'a, Message> = container(card).width(880).height(Length::Fixed(600.0)).style(theme::new_instance_card).clip(true).into();
    if s.leather_dropdown {
        // An open dropdown dismisses on any click inside the card that a control didn't consume.
        panel = mouse_area(panel).on_press(Message::NewInstance(Msg::ToggleLeatherDropdown)).into();
    }
    let backdrop = container(space::horizontal())
        .width(Fill)
        .height(Fill)
        .style(theme::flat(Color { a: 0.6, ..Color::BLACK }));
    let mut backdrop = mouse_area(backdrop);
    if s.busy_message.is_none() && !s.import_busy {
        backdrop = backdrop.on_press(Message::NewInstance(Msg::Close));
    }
    let mut out: Element<'a, Message> = iced::widget::stack![
        backdrop,
        container(iced::widget::opaque(panel)).center(Fill),
    ]
    .into();
    if let Some(msg) = &s.busy_message {
        out = iced::widget::stack![
            out,
            container(container(text(msg.as_str()).size(15).color(theme::TEXT)).padding(24).style(theme::modal_card)).center(Fill).style(theme::flat(Color { a: 0.5, ..Color::BLACK })),
        ]
        .into();
    }
    iced::widget::opaque(out)
}
