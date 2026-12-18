//! Dev and Beta tabs: build tooling that only appears in dev / beta builds.
use crate::{icons, theme, Message};
use iced::widget::{button, column, container, pick_list, row, scrollable, space, text, text_input};
use iced::{Alignment, Color, Element, Fill};
use leather_core::{BetaSettings, DevInfo, DevSettings, Instance};

#[derive(Default)]
pub struct State {
    pub dev: Option<DevSettings>,
    pub info: Option<DevInfo>,
    pub beta: Option<BetaSettings>,
    pub target: Option<String>,
    pub status: Option<(String, bool)>,
    pub bundle_path: String,
    pub companion_path: String,
    pub bridge_path: String,
    pub log_file: String,
    pub busy: &'static str,
    #[cfg(feature = "dev")]
    pub diag_sheet: Option<(iced::widget::image::Handle, String, usize, usize, u128)>,
    #[cfg(feature = "dev")]
    pub diag_show_icons: bool,
    #[cfg(feature = "dev")]
    pub ui_sheets: Option<(String, Vec<(String, iced::widget::image::Handle, String, usize)>)>,
    #[cfg(feature = "dev")]
    pub ui_zip_status: Option<(String, bool)>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum PathField {
    LocalJar,
    Bundle,
    Companion,
    Bridge,
}

#[derive(Debug, Clone)]
pub enum Msg {
    Target(String),
    SkipModUpdates(bool),
    UseLocalApi(bool),
    JvmArgs(String),
    SaveJvmArgs,
    LocalJar(String),
    SaveLocalJar,
    Browse(PathField),
    Picked(PathField, Option<String>),
    InstallBuild,
    OpenDataFolder,
    LaunchIsolated,
    RerunSetup,
    RefreshInfo,
    BetaDisableUpdates(bool),
    PackageLogs,
    OpenLogFolder,
    InstallBundle,
    InstallJars,
    BundlePath(String),
    CompanionPath(String),
    BridgePath(String),
    #[cfg(feature = "dev")]
    RunAssetDiag,
    #[cfg(feature = "dev")]
    AssetDiagDone(Result<(iced::widget::image::Handle, String, usize, usize, u128), String>),
    #[cfg(feature = "dev")]
    OpenDiagPng,
    #[cfg(feature = "dev")]
    ToggleDiagIcons,
    #[cfg(feature = "dev")]
    CaptureUiSheet,
    #[cfg(feature = "dev")]
    CaptureStep(usize),
    #[cfg(feature = "dev")]
    CapturedFrame(usize, iced::window::Screenshot),
    #[cfg(feature = "dev")]
    UiSheetDone(Result<(String, Vec<(String, iced::widget::image::Handle, String, usize)>), String>),
    #[cfg(feature = "dev")]
    OpenPath(String),
    #[cfg(feature = "dev")]
    ExportUiZip,
    #[cfg(feature = "dev")]
    ExportUiZipDone(Result<(String, String), String>),
    Done(&'static str, Result<String, String>),
}

fn mono() -> iced::Font {
    theme::MONO
}

fn panel<'a>(heading: &'a str, icon: impl Into<Element<'a, Message>>, body: Element<'a, Message>) -> Element<'a, Message> {
    container(
        column![
            row![icon.into(), text(heading.to_uppercase()).size(13).font(theme::BOLD).color(theme::TEXT_MUTED)].spacing(8).align_y(Alignment::Center),
            body,
        ]
        .spacing(16),
    )
    .padding(26)
    .width(Fill)
    .style(theme::panel)
    .into()
}

fn label<'a>(t: &'a str) -> Element<'a, Message> {
    text(t).size(15).font(theme::SEMIBOLD).color(theme::TEXT).into()
}

fn hint<'a>(t: &'a str) -> Element<'a, Message> {
    text(t).size(13).color(theme::TEXT_MUTED).into()
}

fn rule<'a>() -> Element<'a, Message> {
    container(space::horizontal().height(1)).width(Fill).style(theme::flat(Color { a: 0.06, ..Color::WHITE })).into()
}

/// The pill switch used on both pages (brand-coloured when on).
fn toggle<'a>(on: bool, f: impl Fn(bool) -> Message + 'a) -> Element<'a, Message> {
    let knob = container(space::horizontal().width(16).height(16)).style(theme::flat_pill(Color::WHITE));
    let track = container(row![if on { Element::from(space::horizontal().width(21)) } else { Element::from(space::horizontal().width(3)) }, knob].align_y(Alignment::Center))
        .width(40)
        .height(22)
        .style(theme::flat_pill(if on { theme::BRAND } else { Color { a: 0.14, ..Color::WHITE } }));
    button(track).padding(0).style(|_, _| button::Style::default()).on_press(f(!on)).into()
}

fn small_btn<'a>(t: &'a str, primary: bool, msg: Option<Message>) -> Element<'a, Message> {
    let b = button(text(t).size(14).font(theme::BOLD)).padding([9, 15]).style(theme::lx_button(primary));
    match msg {
        Some(m) => b.on_press(m).into(),
        None => b.into(),
    }
}

fn status_bar<'a>(s: &'a Option<(String, bool)>) -> Option<Element<'a, Message>> {
    s.as_ref().map(|(t, ok)| {
        let (line, bg, fg) = if *ok {
            (Color { r: 0.133, g: 0.773, b: 0.369, a: 0.35 }, Color { r: 0.133, g: 0.773, b: 0.369, a: 0.08 }, Color::from_rgb(0.525, 0.937, 0.675))
        } else {
            (Color { r: 0.937, g: 0.267, b: 0.267, a: 0.4 }, Color { r: 0.937, g: 0.267, b: 0.267, a: 0.08 }, Color::from_rgb(0.988, 0.647, 0.647))
        };
        container(text(t.as_str()).size(13.5).color(fg))
            .padding([10, 14])
            .width(Fill)
            .style(move |_| container::Style {
                background: Some(iced::Background::Color(bg)),
                border: iced::Border { color: line, width: 1.0, radius: iced::border::radius(10) },
                ..Default::default()
            })
            .into()
    })
}

fn path_row<'a>(placeholder: &'a str, value: &'a str, on_input: fn(String) -> Msg, field: PathField) -> Element<'a, Message> {
    row![
        text_input(placeholder, value).on_input(move |t| Message::DevTools(on_input(t))).size(12.5).font(mono()).padding([9, 13]).style(theme::lx_input).width(Fill),
        small_btn("Browse", false, Some(Message::DevTools(Msg::Browse(field)))),
    ]
    .spacing(8)
    .into()
}

fn instance_picker<'a>(s: &'a State, instances: &'a [Instance]) -> Element<'a, Message> {
    #[derive(Clone, PartialEq, Eq)]
    struct O(String, String);
    impl std::fmt::Display for O {
        fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
            f.write_str(&self.1)
        }
    }
    let opts: Vec<O> = instances.iter().map(|i| O(i.id.clone(), format!("{} · {}", i.name, i.version))).collect();
    let sel = s.target.as_ref().and_then(|t| opts.iter().find(|o| &o.0 == t).cloned());
    pick_list(opts, sel, |o| Message::DevTools(Msg::Target(o.0))).width(Fill).padding([9, 13]).text_size(14).style(theme::pick_list).menu_style(theme::pick_menu).into()
}

fn page<'a>(title: &'a str, sub: &'a str, body: Element<'a, Message>) -> Element<'a, Message> {
    container(
        column![
            column![text(title).size(30).font(theme::BOLD).color(theme::TEXT), text(sub).size(13).color(theme::TEXT_MUTED)].spacing(4),
            scrollable(container(body).padding(iced::Padding { right: 12.0, ..Default::default() }))
                .direction(scrollable::Direction::Vertical(scrollable::Scrollbar::new().width(8).scroller_width(6).margin(0)))
                .style(theme::scroll)
                .width(Fill)
                .height(Fill),
        ]
        .spacing(28)
        .height(Fill),
    )
    .padding([32, 40])
    .width(Fill)
    .height(Fill)
    .into()
}

pub fn dev_view<'a>(s: &'a State, instances: &'a [Instance]) -> Element<'a, Message> {
    let Some(dev) = &s.dev else {
        return page("Dev", "Loading…", space::vertical().into());
    };
    let mut col = column![].spacing(16);
    if let Some(bar) = status_bar(&s.status) {
        col = col.push(bar);
    }
    let have_jar = !dev.local_mod_jar.trim().is_empty();
    let mut mod_body = column![
        row![
            column![label("Disable mod auto-update"), hint("Keep the installed LeatherCompanion and LeatherBridge jars instead of replacing them with the published versions on launch.")].spacing(4).width(Fill),
            toggle(dev.skip_mod_updates, |v| Message::DevTools(Msg::SkipModUpdates(v))),
        ]
        .spacing(24)
        .align_y(Alignment::Center),
        rule(),
        label("Local mod build"),
        hint("A LeatherCompanion.jar on disk, e.g. LeatherCompanion/build/libs/LeatherCompanion.jar. Install copies it into the instance as mods/LeatherCompanion.jar."),
        path_row("/path/to/LeatherCompanion.jar", &dev.local_mod_jar, Msg::LocalJar, PathField::LocalJar),
        row![instance_picker(s, instances), small_btn("Install build", true, (have_jar && s.target.is_some()).then(|| Message::DevTools(Msg::InstallBuild)))].spacing(8),
    ]
    .spacing(10);
    if !dev.skip_mod_updates && have_jar {
        mod_body = mod_body.push(text("Mod auto-update is on, so the next launch will replace an installed build with the published jar.").size(13).color(Color::from_rgb(0.984, 0.749, 0.141)));
    }
    col = col.push(panel("Mod testing", icons::package(15.0, theme::TEXT_MUTED), mod_body.into()));
    col = col.push(panel(
        "Server",
        icons::terminal(15.0, theme::TEXT_MUTED),
        row![
            column![
                label("Use local server"),
                hint("Point the game (and the launcher's mod downloads) at http://127.0.0.1:3000 instead of api.leatherclient.net. Launcher pages like the shop and Leather Network still use production."),
            ]
            .spacing(4)
            .width(Fill),
            toggle(dev.use_local_api, |v| Message::DevTools(Msg::UseLocalApi(v))),
        ]
        .spacing(24)
        .align_y(Alignment::Center)
        .into(),
    ));
    col = col.push(panel(
        "Launch",
        icons::play(15.0, theme::TEXT_MUTED),
        column![
            label("Extra JVM arguments"),
            hint("Added to every launch, after your normal Java arguments. Separate with spaces."),
            text_input("-Dleather.selftest=1", &dev.extra_jvm_args)
                .on_input(|t| Message::DevTools(Msg::JvmArgs(t)))
                .on_submit(Message::DevTools(Msg::SaveJvmArgs))
                .size(12.5)
                .font(mono())
                .padding([9, 13])
                .style(theme::lx_input),
        ]
        .spacing(10)
        .into(),
    ));
    #[cfg(feature = "dev")]
    {
        let running = s.busy == "diag";
        let capturing = s.busy == "ui_sheet";
        let exporting = s.busy == "export_zip";
        let mut diag_body = column![
            hint("Captures real high-res (900x540/tile) screenshots of all 46 launcher & Instance Manager states grouped into 5 PNG sheets + manifest.json under logs/ui-snapshots/. Zero overhead in non-dev builds."),
            row![
                small_btn(
                    if capturing { "Capturing all 46 states…" } else { "Capture Full UI Atlas (5 Grouped PNGs)" },
                    true,
                    (!capturing && !running && !exporting).then(|| Message::DevTools(Msg::CaptureUiSheet)),
                ),
                small_btn(
                    if exporting { "Exporting ui.zip…" } else { "Export ui.zip" },
                    false,
                    (!exporting && !capturing && s.ui_sheets.is_some()).then(|| Message::DevTools(Msg::ExportUiZip)),
                ),
                small_btn(
                    "Open Snapshots Folder",
                    false,
                    s.ui_sheets.as_ref().map(|(dir, _)| Message::DevTools(Msg::OpenPath(dir.clone()))),
                ),
                small_btn(
                    if running { "Running checks…" } else { "Run Asset Checks" },
                    false,
                    (!running && !capturing).then(|| Message::DevTools(Msg::RunAssetDiag)),
                ),
                small_btn("Open Checks PNG", false, s.diag_sheet.as_ref().map(|_| Message::DevTools(Msg::OpenDiagPng))),
                small_btn(
                    if s.diag_show_icons { "Hide Live SVG Grid" } else { "Show Live SVG Grid" },
                    false,
                    Some(Message::DevTools(Msg::ToggleDiagIcons)),
                ),
            ]
            .spacing(8)
            .wrap()
            .vertical_spacing(8),
        ]
        .spacing(12);

        if let Some((msg, ok)) = &s.ui_zip_status {
            diag_body = diag_body.push(
                text(msg.as_str())
                    .size(13)
                    .font(mono())
                    .color(if *ok { theme::GREEN } else { theme::RED_SOFT }),
            );
        }

        if let Some((dir, sheets)) = &s.ui_sheets {
            let total: usize = sheets.iter().map(|(_, _, _, n)| *n).sum();
            diag_body = diag_body.push(
                text(format!("{total} states captured across {} high-res PNGs in {dir}", sheets.len()))
                    .size(12.5)
                    .font(mono())
                    .color(theme::GREEN),
            );
            for (title, handle, path, count) in sheets {
                diag_body = diag_body.push(
                    column![
                        row![
                            text(format!("{title} ({count})")).size(13).font(theme::SEMIBOLD).color(theme::TEXT).width(Fill),
                            small_btn("Open PNG", false, Some(Message::DevTools(Msg::OpenPath(path.clone())))),
                        ]
                        .align_y(Alignment::Center),
                        container(iced::widget::image(handle.clone()).width(Fill).content_fit(iced::ContentFit::Contain))
                            .width(Fill)
                            .padding(6)
                            .style(theme::version_box),
                    ]
                    .spacing(6),
                );
            }
        }

        if let Some((handle, path, passed, total, ms)) = &s.diag_sheet {
            let summary = format!("{passed}/{total} checks passed in {ms} ms  ·  saved to {path}");
            diag_body = diag_body.push(text(summary).size(12.5).font(mono()).color(if passed == total { theme::GREEN } else { theme::RED_SOFT }));
            diag_body = diag_body.push(
                container(iced::widget::image(handle.clone()).width(Fill).content_fit(iced::ContentFit::Contain))
                    .width(Fill)
                    .padding(6)
                    .style(theme::version_box),
            );
        }

        if s.diag_show_icons {
            let mut tiles: Vec<Element<'a, Message>> = Vec::with_capacity(crate::asset_diag::ALL_ICONS.len());
            for (name, bytes) in crate::asset_diag::ALL_ICONS {
                let h = iced::widget::svg::Handle::from_memory(*bytes);
                let tile = container(
                    column![
                        row![
                            iced::widget::svg::Svg::new(h.clone()).width(14).height(14).style(|_, _| iced::widget::svg::Style { color: Some(theme::TEXT_MUTED) }),
                            iced::widget::svg::Svg::new(h.clone()).width(22).height(22).style(|_, _| iced::widget::svg::Style { color: Some(theme::TEXT) }),
                            iced::widget::svg::Svg::new(h).width(30).height(30).style(|_, _| iced::widget::svg::Style { color: Some(theme::brand()) }),
                        ]
                        .spacing(8)
                        .align_y(Alignment::Center),
                        text(*name).size(11).font(mono()).color(theme::TEXT_MUTED),
                    ]
                    .spacing(6)
                    .align_x(Alignment::Center),
                )
                .width(136)
                .padding([10, 8])
                .style(theme::version_box);
                tiles.push(tile.into());
            }
            diag_body = diag_body.push(
                column![
                    rule(),
                    label("Live SVG Icon Contact Sheet (14px / 22px / 30px)"),
                    row(tiles).spacing(8).wrap().vertical_spacing(8),
                ]
                .spacing(10),
            );
        }

        col = col.push(panel("Asset & Diagnostics Sheet", icons::sparkles(15.0, theme::TEXT_MUTED), diag_body.into()));
    }
    col = col.push(panel(
        "Tools",
        icons::sliders(15.0, theme::TEXT_MUTED),
        row![
            small_btn("Open data folder", false, Some(Message::DevTools(Msg::OpenDataFolder))),
            small_btn("Launch isolated dev launcher", false, Some(Message::DevTools(Msg::LaunchIsolated))),
            small_btn("Re-run setup wizard", false, Some(Message::DevTools(Msg::RerunSetup))),
        ]
        .spacing(8)
        .wrap()
        .vertical_spacing(8)
        .into(),
    ));
    if let Some(info) = &s.info {
        let line = |k: &'a str, v: &'a str| -> Element<'a, Message> {
            row![text(k).size(13).color(theme::TEXT_MUTED).width(96), text(v).size(12.5).font(mono()).color(theme::TEXT)].spacing(16).into()
        };
        col = col.push(panel(
            "Build",
            icons::refresh(15.0, theme::TEXT_MUTED),
            column![line("Build", &info.build), line("API", &info.api_base), line("Data folder", &info.data_dir), line("Executable", &info.exe)].spacing(10).into(),
        ));
    }
    page("Dev", "Developer tools. Only in dev builds; normal builds ignore all of this.", col.into())
}

pub fn beta_view<'a>(s: &'a State, instances: &'a [Instance]) -> Element<'a, Message> {
    let Some(beta) = &s.beta else {
        return page("Beta", "Loading…", space::vertical().into());
    };
    let target_name = s
        .target
        .as_ref()
        .and_then(|t| instances.iter().find(|i| &i.id == t))
        .map(|i| i.name.as_str())
        .unwrap_or("no instance selected");
    let mut col = column![].spacing(16);
    if let Some(bar) = status_bar(&s.status) {
        col = col.push(bar);
    }
    let mut logs = column![
        hint("Packs the launcher log, the selected instance's latest.log, crash reports and JVM crash dumps into one leather-logs-….zip in your logs folder. Send that one file instead of the whole folder. Account files and tokens are never included. If the launcher log is missing, turn on Settings → Logs first."),
        row![
            small_btn(if s.busy == "logs" { "Packing…" } else { "Package recent logs" }, true, (s.busy != "logs").then(|| Message::DevTools(Msg::PackageLogs))),
            small_btn("Open logs folder", false, Some(Message::DevTools(Msg::OpenLogFolder))),
            hint(if instances.is_empty() { "No instance selected — launcher logs only." } else { "Includes logs for the selected instance." }),
        ]
        .spacing(8)
        .align_y(Alignment::Center),
    ]
    .spacing(14);
    if !s.log_file.is_empty() {
        logs = logs.push(text(s.log_file.as_str()).size(12.5).font(mono()).color(theme::TEXT_MUTED));
    }
    col = col.push(panel("Support logs", icons::terminal(15.0, theme::TEXT_MUTED), logs.into()));

    let mut mod_body = column![row![
        column![
            label("Disable companion mod auto-update"),
            hint("Keep the LeatherCompanion.jar and LeatherBridge.jar already in the instance instead of replacing them with the published versions on launch. On by default in beta builds."),
        ]
        .spacing(4)
        .width(Fill),
        toggle(beta.disable_mod_updates, |v| Message::DevTools(Msg::BetaDisableUpdates(v))),
    ]
    .spacing(24)
    .align_y(Alignment::Center)]
    .spacing(12);
    if !beta.disable_mod_updates {
        mod_body = mod_body.push(text("Auto-update is on, so anything you install below is replaced on the next launch.").size(13).color(Color::from_rgb(0.984, 0.749, 0.141)));
    }
    col = col.push(panel("Mod testing", icons::sliders(15.0, theme::TEXT_MUTED), mod_body.into()));

    let has_target = s.target.is_some();
    let install = column![
        row![label("Instance"), instance_picker(s, instances)].spacing(8).align_y(Alignment::Center),
        rule(),
        label("From a .beta bundle"),
        hint("A single file — a renamed zip containing LeatherCompanion.jar and LeatherBridge.jar anywhere inside it. Both are copied into the instance's mods folder."),
        row![
            text_input("C:\\Users\\you\\Downloads\\beta.zip", &s.bundle_path).on_input(|t| Message::DevTools(Msg::BundlePath(t))).size(12.5).font(mono()).padding([9, 13]).style(theme::lx_input).width(Fill),
            small_btn("Browse", false, Some(Message::DevTools(Msg::Browse(PathField::Bundle)))),
            small_btn(if s.busy == "bundle" { "Installing…" } else { "Install bundle" }, true, (!s.bundle_path.trim().is_empty() && has_target && s.busy != "bundle").then(|| Message::DevTools(Msg::InstallBundle))),
        ]
        .spacing(8),
        rule(),
        label("From jar files on disk"),
        hint("Point at a build output or a jar someone sent you. Either field can be left empty; at least one is needed."),
        path_row("LeatherCompanion.jar", &s.companion_path, Msg::CompanionPath, PathField::Companion),
        path_row("LeatherBridge.jar", &s.bridge_path, Msg::BridgePath, PathField::Bridge),
        row![
            space::horizontal(),
            small_btn(
                if s.busy == "jars" { "Installing…" } else { "Install jars" },
                true,
                ((!s.companion_path.trim().is_empty() || !s.bridge_path.trim().is_empty()) && has_target && s.busy != "jars").then(|| Message::DevTools(Msg::InstallJars)),
            ),
        ],
    ]
    .spacing(10);
    let _ = target_name;
    col = col.push(panel("Install mod + bridge", icons::download(15.0, theme::TEXT_MUTED), install.into()));
    page("Beta", "Beta build tools. Testers get these; stable builds never show this tab.", col.into())
}
