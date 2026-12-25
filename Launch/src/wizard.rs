//! First-run Startup Assistant: welcome, account manager, version picker, done.
use crate::{icons, theme, Message};
use iced::widget::{button, column, container, image, mouse_area, row, scrollable, space, text, text_input};
use iced::{Alignment, Color, Element, Fill};
use leather_core::Account;
use std::collections::HashMap;

pub struct State {
    pub step: u8,
    pub version: String,
    pub offline: String,
}

impl Default for State {
    fn default() -> Self {
        Self { step: 1, version: "1.21.11".into(), offline: String::new() }
    }
}

#[derive(Debug, Clone)]
pub enum Msg {
    Next,
    Back,
    Skip,
    Finish,
    Version(&'static str),
    Offline(String),
    AddOffline,
    AddMicrosoft,
    SetActive(String),
}

fn sharp_card<'a>(content: impl Into<Element<'a, Message>>) -> Element<'a, Message> {
    container(content.into())
        .width(Fill)
        .style(|_| container::Style {
            background: Some(iced::Background::Color(Color { a: 0.3, ..Color::BLACK })),
            border: iced::Border { color: Color { a: 0.08, ..Color::WHITE }, width: 1.0, radius: iced::border::radius(3) },
            ..Default::default()
        })
        .into()
}

fn version_card<'a>(label: &'static str, sub: &'static str, version: &'static str, current: &str) -> Element<'a, Message> {
    let on = current == version;
    button(
        column![
            column![text(label).size(14).font(theme::SEMIBOLD).color(theme::TEXT), text(sub).size(12).color(theme::TEXT_MUTED)].spacing(2),
            space::vertical().height(12),
            text(if on { "✓ Selected" } else { "Click to Select" }).size(11).font(theme::BOLD).color(if on { theme::BRAND } else { theme::TEXT_MUTED }),
        ],
    )
    .width(Fill)
    .padding(14)
    .style(move |_, _| button::Style {
        background: Some(iced::Background::Color(if on { Color { r: 0.851, g: 0.604, b: 0.306, a: 0.1 } } else { Color { a: 0.3, ..Color::BLACK } })),
        text_color: theme::TEXT,
        border: iced::Border { color: if on { theme::BRAND } else { Color { a: 0.08, ..Color::WHITE } }, width: 1.0, radius: iced::border::radius(3) },
        ..Default::default()
    })
    .on_press(Message::Wizard(Msg::Version(version)))
    .into()
}

pub fn view<'a>(
    s: &'a State,
    logo: &'a image::Handle,
    accounts: &'a [Account],
    active: Option<&'a str>,
    avatars: &'a HashMap<String, image::Handle>,
    polling_msa: bool,
) -> Element<'a, Message> {
    let header = container(
        row![
            image(logo.clone()).height(20).width(86),
            text("|").color(Color { a: 0.2, ..Color::WHITE }),
            text(format!("Startup Assistant ({}/4)", s.step)).size(14).font(theme::SEMIBOLD).color(theme::TEXT),
            space::horizontal(),
            button(icons::x(16.0, theme::TEXT_MUTED)).padding(4).style(theme::plain_icon_button).on_press(Message::Wizard(Msg::Skip)),
        ]
        .spacing(10)
        .align_y(Alignment::Center),
    )
    .padding([16, 20])
    .width(Fill);

    let body: Element<'a, Message> = match s.step {
        1 => column![
            column![
                text("Welcome to Leather Client").size(18).font(theme::SEMIBOLD).color(theme::TEXT),
                text("Thank you for downloading Leather Client. This quick onboarding assistant will guide you through setting up your account and initial Minecraft version build.").size(13).color(theme::TEXT_MUTED),
            ]
            .spacing(6),
            space::vertical().height(8),
            sharp_card(container(column![
                text("Onboarding Overview").size(13).font(theme::SEMIBOLD).color(theme::TEXT),
                text("• Page 1: Welcome & Onboarding\n• Page 2: Account Manager\n• Page 3: Version Downloader\n• Page 4: Setup Complete & Client Info").size(12).color(theme::TEXT_MUTED),
            ].spacing(4)).padding(14)),
        ]
        .spacing(14)
        .into(),
        2 => {
            let list: Element<'a, Message> = if accounts.is_empty() {
                container(text("No accounts saved yet. Add an offline or Microsoft account below.").size(12).color(theme::TEXT_MUTED)).padding(14).center_x(Fill).into()
            } else {
                scrollable(column(accounts.iter().map(|a| {
                    let is_active = active == Some(a.id.as_str());
                    let av: Element<'a, Message> = match avatars.get(&a.id) {
                        Some(h) => image(h.clone()).width(20).height(20).border_radius(3).into(),
                        None => container(space::horizontal()).width(20).height(20).style(theme::avatar_placeholder).into(),
                    };
                    let mut r = row![
                        av,
                        column![text(a.username.as_str()).size(13).font(theme::SEMIBOLD).color(theme::TEXT), text(format!("{} account", a.account_type)).size(11).color(theme::TEXT_MUTED)].spacing(0).width(Fill),
                    ]
                    .spacing(10)
                    .align_y(Alignment::Center);
                    if a.needs_relogin {
                        r = r.push(container(text("Reconnect").size(10).font(theme::BOLD).color(theme::RED_SOFT)).padding([2, 6]).style(theme::flat(Color { r: 0.973, g: 0.443, b: 0.443, a: 0.15 })));
                    } else if is_active {
                        r = r.push(container(text("Active").size(10).font(theme::BOLD).color(theme::BRAND)).padding([2, 6]).style(theme::flat(Color { r: 0.851, g: 0.604, b: 0.306, a: 0.2 })));
                    }
                    let id = a.id.clone();
                    let relogin = a.needs_relogin;
                    button(r)
                        .width(Fill)
                        .padding([9, 12])
                        .style(move |_, _| button::Style {
                            background: if is_active { Some(iced::Background::Color(Color { r: 0.851, g: 0.604, b: 0.306, a: 0.12 })) } else { None },
                            text_color: theme::TEXT,
                            ..Default::default()
                        })
                        .on_press(if relogin { Message::Wizard(Msg::AddMicrosoft) } else { Message::Wizard(Msg::SetActive(id)) })
                        .into()
                })))
                .direction(scrollable::Direction::Vertical(scrollable::Scrollbar::new().width(6).scroller_width(4).margin(0)))
                .style(theme::scroll)
                .height(130)
                .into()
            };
            let ok = !s.offline.trim().is_empty();
            column![
                column![text("Account Manager").size(16).font(theme::SEMIBOLD).color(theme::TEXT), text("Select an existing account or add a new profile for Minecraft.").size(13).color(theme::TEXT_MUTED)].spacing(4),
                column![text(format!("SAVED ACCOUNTS ({})", accounts.len())).size(11).font(theme::SEMIBOLD).color(theme::TEXT_MUTED), sharp_card(list)].spacing(6),
                row![
                    text_input("Offline username...", &s.offline)
                        .on_input(|t| Message::Wizard(Msg::Offline(t)))
                        .on_submit(Message::Wizard(Msg::AddOffline))
                        .size(13)
                        .padding([8, 12])
                        .style(theme::modal_input)
                        .width(Fill),
                    {
                        let b = button(text("Add Offline").size(13).font(theme::SEMIBOLD)).padding([8, 16]).style(theme::modal_ok(ok));
                        if ok { b.on_press(Message::Wizard(Msg::AddOffline)) } else { b }
                    },
                ]
                .spacing(8),
                {
                    let b = button(text(if polling_msa { "Waiting for Microsoft login..." } else { "+ Add Microsoft Account" }).size(13).center().width(Fill))
                        .width(Fill)
                        .padding(8)
                        .style(theme::modal_cancel);
                    if polling_msa { b } else { b.on_press(Message::Wizard(Msg::AddMicrosoft)) }
                },
            ]
            .spacing(14)
            .into()
        }
        3 => column![
            column![text("Download a Pre-made Version").size(16).font(theme::SEMIBOLD).color(theme::TEXT), text("Select a pre-configured version build to set up your primary instance.").size(13).color(theme::TEXT_MUTED)].spacing(4),
            row![
                version_card("Leather 1.21.11", "Fabric • Companion Mod", "1.21.11", &s.version),
                version_card("Leather 1.21.1", "Fabric • Standard", "1.21.1", &s.version),
            ]
            .spacing(10),
            text("Want a different version? Skip this step and navigate to Instances to download any version you want.").size(12).color(theme::TEXT_MUTED),
            text("Have a Dawn, Feather, or Lunar game folder? Import it from Instances → New Instance → Import to Leather.").size(12).color(theme::TEXT_MUTED),
        ]
        .spacing(14)
        .into(),
        _ => container(
            column![
                text("You're Done!").size(20).font(theme::SEMIBOLD).color(theme::TEXT),
                text(format!("Your configuration for {} is complete. Make sure to check out the FAQ for more features like the Leather Network!", s.version)).size(13).color(theme::TEXT_MUTED).align_x(Alignment::Center),
                sharp_card(container(column![
                    text("Next Steps:").size(12).font(theme::SEMIBOLD).color(theme::TEXT),
                    text("• Click Finish Setup to save your profile.\n• Explore the Leather Network tab for cosmetics, friends & capes.").size(12).color(theme::TEXT_MUTED),
                ].spacing(4)).padding([12, 18]).max_width(440)),
            ]
            .spacing(12)
            .align_x(Alignment::Center),
        )
        .center_x(Fill)
        .padding([16, 0])
        .into(),
    };

    let mut nav = row![].spacing(8);
    if s.step > 1 {
        nav = nav.push(button(text("Back").size(14)).padding([10, 24]).style(theme::modal_cancel).on_press(Message::Wizard(Msg::Back)));
    }
    nav = nav.push(if s.step < 4 {
        button(text("Next").size(14).font(theme::SEMIBOLD)).padding([10, 28]).style(theme::modal_ok(true)).on_press(Message::Wizard(Msg::Next))
    } else {
        button(text("Finish Setup").size(14).font(theme::SEMIBOLD)).padding([10, 28]).style(theme::modal_ok(true)).on_press(Message::Wizard(Msg::Finish))
    });
    let footer = container(row![button(text("Skip Assistant").size(14)).padding([10, 24]).style(theme::modal_cancel).on_press(Message::Wizard(Msg::Skip)), space::horizontal(), nav].align_y(Alignment::Center))
        .padding([14, 20])
        .width(Fill);
    let line = || container(space::horizontal().height(1)).width(Fill).style(theme::flat(Color { a: 0.08, ..Color::WHITE }));

    let card = container(column![header, line(), container(body).padding(20).width(Fill).height(Fill), line(), footer])
        .width(580)
        .height(iced::Length::Fixed(500.0))
        .style(|_| container::Style {
            background: Some(iced::Background::Color(Color::from_rgb(0.059, 0.063, 0.078))),
            border: iced::Border { color: Color { a: 0.1, ..Color::WHITE }, width: 1.0, radius: iced::border::radius(3) },
            ..Default::default()
        })
        .clip(true);
    let backdrop = mouse_area(
        container(space::horizontal())
            .width(Fill)
            .height(Fill)
            .style(theme::flat(Color { a: 0.6, ..Color::BLACK })),
    )
    .on_press(Message::Wizard(Msg::Skip));
    iced::widget::opaque(iced::widget::stack![backdrop, container(iced::widget::opaque(card)).center(Fill)])
}
