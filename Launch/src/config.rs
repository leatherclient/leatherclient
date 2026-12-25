//! Game Config tab: universal keybinds (options.txt sync) and Sync Mod (HUD config linking).
use crate::{theme, Message};
use iced::widget::{button, checkbox, column, container, pick_list, row, scrollable, space, stack, text};
use iced::{Alignment, Color, Element, Fill};
use leather_core::Instance;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub enum Tab {
    #[default]
    Keybinds,
    SyncMods,
}

pub struct Keybind {
    pub action: &'static str,
    pub options_key: &'static str,
    pub display: String,
}

pub struct State {
    pub tab: Tab,
    pub controls_enabled: bool,
    pub controls_ids: Vec<String>,
    pub controls_status: String,
    pub keybinds: Vec<Keybind>,
    pub rebinding: Option<usize>,
    pub controls_advanced: bool,
    pub mod_enabled: bool,
    pub mod_specific_only: bool,
    pub mod_source: Option<String>,
    pub mod_status: String,
    pub mod_advanced: bool,
}

impl Default for State {
    fn default() -> Self {
        let kb = |action, options_key, display: &str| Keybind { action, options_key, display: display.to_string() };
        Self {
            tab: Tab::default(),
            controls_enabled: false,
            controls_ids: Vec::new(),
            controls_status: String::new(),
            keybinds: vec![
                kb("Sprint", "key_key.sprint", "LCONTROL"),
                kb("Sneak", "key_key.sneak", "LSHIFT"),
                kb("Drop Item", "key_key.drop", "Q"),
                kb("Open Chat", "key_key.chat", "T"),
            ],
            rebinding: None,
            controls_advanced: false,
            mod_enabled: false,
            mod_specific_only: false,
            mod_source: None,
            mod_status: String::new(),
            mod_advanced: false,
        }
    }
}

#[derive(Debug, Clone)]
pub enum Msg {
    Tab(Tab),
    ControlsEnabled(bool),
    ToggleControlsInstance(String),
    ToggleControlsAdvanced,
    Rebind(usize),
    Key(String),
    CancelRebind,
    ApplyControls,
    ControlsApplied(Result<usize, String>),
    ModEnabled(bool),
    ModSpecificOnly(bool),
    ModSource(SourceChoice),
    ImportBaseline,
    BaselineImported(Result<String, String>),
    ToggleInstanceSync(String, bool),
    ToggleModAdvanced,
    SyncFailed(String),
}

/// pick_list item: an instance id with its display label.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct SourceChoice {
    pub id: String,
    pub label: String,
}

impl std::fmt::Display for SourceChoice {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.write_str(&self.label)
    }
}

fn sub_nav<'a>(current: Tab) -> Element<'a, Message> {
    let tabs = [(Tab::Keybinds, "Universal Keybinds"), (Tab::SyncMods, "Sync Mods")]
        .iter()
        .fold(row![].spacing(24), |r, (tab, label)| {
            let on = *tab == current;
            let underline = container(space::horizontal().height(2))
                .width(Fill)
                .style(theme::flat(if on { theme::TEXT } else { Color::TRANSPARENT }));
            r.push(
                button(column![
                    text(*label)
                        .size(16)
                        .font(if on { theme::BOLD } else { theme::REGULAR })
                        .color(if on { theme::TEXT } else { theme::TEXT_MUTED }),
                    space::vertical().height(10),
                    underline
                ].width(iced::Length::Shrink))
                .padding(iced::Padding { top: 12.0, ..Default::default() })
                .style(|_, _| button::Style::default())
                .on_press(Message::Config(Msg::Tab(*tab))),
            )
        });
    column![tabs, container(space::horizontal().height(1)).width(Fill).style(theme::flat(Color { a: 0.1, ..theme::TEXT }))].into()
}

fn card<'a>(content: impl Into<Element<'a, Message>>, pad: impl Into<iced::Padding>) -> Element<'a, Message> {
    container(content.into()).padding(pad).width(Fill).style(theme::setting_card).into()
}

fn master_toggle<'a>(title: &'a str, blurb: &'a str, on: bool, f: fn(bool) -> Msg) -> Element<'a, Message> {
    card(
        row![
            column![text(title).size(18).color(theme::TEXT), text(blurb).size(13).color(theme::TEXT_MUTED)].spacing(4).width(Fill),
            text(if on { "On" } else { "Off" }).size(13).font(theme::BOLD).color(theme::TEXT),
            checkbox(on).on_toggle(move |v| Message::Config(f(v))).size(20).style(theme::white_checkbox),
        ]
        .spacing(10)
        .align_y(Alignment::Center),
        [16, 24],
    )
}

fn instance_checks<'a>(
    leather: &[&'a Instance],
    enabled: bool,
    checked: impl Fn(&Instance) -> bool,
    on_toggle: impl Fn(&Instance) -> Message,
) -> Element<'a, Message> {
    if leather.is_empty() {
        return text("No Leather Client instances yet.").size(13).color(theme::TEXT_MUTED).into();
    }
    column(leather.iter().map(|inst| {
        let inst: &'a Instance = *inst;
        let mut c = checkbox(checked(inst)).size(16).style(theme::white_checkbox);
        if enabled {
            c = c.on_toggle({
                let m = on_toggle(inst);
                move |_| m.clone()
            });
        }
        let line = row![c, text(inst.name.as_str()).size(16).color(theme::TEXT), text(inst.version.as_str()).size(12).color(theme::TEXT_MUTED)]
            .spacing(10)
            .align_y(Alignment::Center);
        container(line)
            .padding([8, 12])
            .width(Fill)
            .style(theme::flat(Color { a: if enabled { 0.05 } else { 0.025 }, ..theme::TEXT }))
            .into()
    }))
    .spacing(8)
    .into()
}

fn advanced<'a>(title: String, open: bool, toggle: Msg, body: Element<'a, Message>) -> Element<'a, Message> {
    let head = button(
        row![
            text(if open { "▾" } else { "▸" }).size(14).color(theme::TEXT),
            text(title).size(16).font(theme::BOLD).color(theme::TEXT),
        ]
        .spacing(8),
    )
    .padding(0)
    .style(|_, _| button::Style::default())
    .on_press(Message::Config(toggle));
    let mut col = column![head];
    if open {
        col = col.push(space::vertical().height(16)).push(body);
    }
    card(col, [16, 24])
}

fn gated<'a>(enabled: bool, message: &'a str, body: Element<'a, Message>) -> Element<'a, Message> {
    if enabled {
        return body;
    }
    // Instead of the web launcher's blur: fade the content and say why it is inert.
    stack![
        container(body).style(|_| container::Style { text_color: None, ..Default::default() }),
        container(text(message).font(theme::BOLD).color(theme::TEXT_MUTED))
            .center(Fill)
            .style(theme::flat(Color { r: 0.051, g: 0.055, b: 0.067, a: 0.72 })),
    ]
    .into()
}

fn primary_wide<'a>(label: String, enabled: bool, msg: Message) -> Element<'a, Message> {
    let b = button(text(label).size(14).font(theme::BOLD).center().width(Fill))
        .width(Fill)
        .padding(16)
        .style(move |_, status| {
            let hovered = matches!(status, button::Status::Hovered);
            button::Style {
                background: Some(iced::Background::Color(if enabled {
                    if hovered { Color { r: 0.92, g: 0.65, b: 0.33, a: 1.0 } } else { theme::BRAND }
                } else {
                    Color { a: 0.05, ..Color::WHITE }
                })),
                text_color: if enabled { Color::WHITE } else { theme::TEXT_MUTED },
                border: iced::border::rounded(8),
                ..Default::default()
            }
        });
    if enabled { b.on_press(msg).into() } else { b.into() }
}

pub fn view<'a>(s: &'a State, instances: &'a [Instance]) -> Element<'a, Message> {
    let leather: Vec<&Instance> = instances.iter().filter(|i| i.mod_loader == "leather").collect();
    let leather = &leather;

    let body: Element<'a, Message> = match s.tab {
        Tab::Keybinds => {
            let binds = column(s.keybinds.iter().enumerate().map(|(i, b)| {
                let capturing = s.rebinding == Some(i);
                let key_btn = button(
                    text(if capturing { "Press a key...".to_string() } else { b.display.clone() })
                        .size(14)
                        .font(theme::BOLD)
                        .center()
                        .width(100),
                )
                .padding([6, 0])
                .style(move |_, _| button::Style {
                    background: Some(iced::Background::Color(if capturing { theme::BRAND } else { Color { a: 0.1, ..Color::WHITE } })),
                    text_color: Color::WHITE,
                    border: iced::border::rounded(4),
                    ..Default::default()
                })
                .on_press(Message::Config(Msg::Rebind(i)));
                container(row![text(b.action).font(theme::BOLD).color(theme::TEXT).width(Fill), key_btn].align_y(Alignment::Center))
                    .padding([12, 16])
                    .width(Fill)
                    .style(|_| container::Style {
                        background: Some(iced::Background::Color(Color { a: 0.05, ..Color::WHITE })),
                        border: iced::border::rounded(8),
                        ..Default::default()
                    })
                    .into()
            }))
            .spacing(12);

            let n = s.controls_ids.len();
            let mut editor = column![text("Universal Keybinds").size(20).color(theme::TEXT), binds, primary_wide(format!("Apply to {n} instance(s)"), n > 0, Message::Config(Msg::ApplyControls))].spacing(16);
            if !s.controls_status.is_empty() {
                editor = editor.push(text(s.controls_status.as_str()).size(13).color(theme::TEXT_MUTED));
            }

            column![
                master_toggle("Sync Controls", "Push these keybinds into options.txt for the instances you pick below.", s.controls_enabled, Msg::ControlsEnabled),
                advanced(
                    format!("Advanced ({n} instance(s) selected)"),
                    s.controls_advanced,
                    Msg::ToggleControlsAdvanced,
                    instance_checks(leather, s.controls_enabled, |i| s.controls_ids.contains(&i.id), |i| Message::Config(Msg::ToggleControlsInstance(i.id.clone())))
                ),
                gated(s.controls_enabled, "Turn on Sync Controls to edit", card(editor, 32)),
            ]
            .spacing(24)
            .into()
        }
        Tab::SyncMods => {
            let choices: Vec<SourceChoice> = leather.iter().map(|i| SourceChoice { id: i.id.clone(), label: format!("{} ({})", i.name, i.version) }).collect();
            let selected = s.mod_source.as_ref().and_then(|id| choices.iter().find(|c| &c.id == id).cloned());
            let importing = selected.is_some();
            let import = card(
                column![
                    text("Import baseline").size(16).color(theme::TEXT),
                    text("Seeds the shared config from one instance's current HUD setup.").size(13).color(theme::TEXT_MUTED),
                    row![
                        pick_list(choices, selected, |c| Message::Config(Msg::ModSource(c)))
                            .placeholder("Select an instance...")
                            .width(Fill)
                            .padding([9, 13])
                            .style(theme::pick_list)
                            .menu_style(theme::pick_menu),
                        {
                            let b = button(text("Import").size(14).font(theme::BOLD)).padding([8, 20]).style(move |_, _| button::Style {
                                background: Some(iced::Background::Color(if importing { theme::BRAND } else { Color { a: 0.05, ..Color::WHITE } })),
                                text_color: Color::WHITE,
                                border: iced::border::rounded(8),
                                ..Default::default()
                            });
                            if importing { b.on_press(Message::Config(Msg::ImportBaseline)) } else { b }
                        },
                    ]
                    .spacing(12),
                ]
                .spacing(6),
                24,
            );
            let linked = leather.iter().filter(|i| i.sync_enabled).count();
            let adv_body = column![
                row![
                    checkbox(s.mod_specific_only).on_toggle(|v| Message::Config(Msg::ModSpecificOnly(v))).size(16).style(theme::white_checkbox),
                    text("Sync specific instances only").font(theme::BOLD).color(theme::TEXT),
                ]
                .spacing(10),
                instance_checks(leather, s.mod_specific_only, |i| i.sync_enabled, |i| Message::Config(Msg::ToggleInstanceSync(i.id.clone(), !i.sync_enabled))),
            ]
            .spacing(16);
            let mut inner = column![import, advanced(format!("Advanced ({linked} instance(s) linked)"), s.mod_advanced, Msg::ToggleModAdvanced, adv_body.into())].spacing(24);
            if !s.mod_status.is_empty() {
                inner = inner.push(text(s.mod_status.as_str()).size(13).color(theme::TEXT_MUTED));
            }
            column![
                master_toggle("Sync Mod (HUD Config)", "On links every instance's HUD config live. Only one synced instance can run at a time.", s.mod_enabled, Msg::ModEnabled),
                gated(s.mod_enabled, "Turn on Sync Mod to edit", inner.into()),
            ]
            .spacing(24)
            .into()
        }
    };

    container(
        column![
            text("Game Config").size(32).font(theme::BOLD).color(theme::TEXT),
            space::vertical().height(24),
            sub_nav(s.tab),
            space::vertical().height(32),
            crate::smooth_scroll::smooth(
                scrollable(container(body).padding(iced::Padding { right: 14.0, ..Default::default() }))
                    .direction(scrollable::Direction::Vertical(scrollable::Scrollbar::new().width(8).scroller_width(6).margin(0)))
                    .style(theme::scroll)
                    .height(Fill),
            ),
        ]
        .height(Fill),
    )
    .padding(40)
    .width(Fill)
    .height(Fill)
    .into()
}
