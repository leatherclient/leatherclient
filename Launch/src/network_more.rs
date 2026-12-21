//! Leather Network sub-pages that talk to the server on the player's behalf: Account Management,
//! Info, Leather+ and Support. State lives in `Extra`; `network::State` embeds it.
use crate::{icons, theme, Message};
use iced::widget::{button, checkbox, column, container, image, pick_list, row, scrollable, space, text, text_editor, text_input};
use iced::{Alignment, Color, Element, Fill};
use serde::Deserialize;

pub const STORE_URL: &str = "https://leather.mysellauth.com/products";
pub const SUPPORT_CATEGORIES: [&str; 15] = [
    "Account access", "Discord linking", "Minecraft account", "Leather Plus", "Leather Coins", "Payment or invoice",
    "Missing purchase", "Refund request", "Cosmetics", "Cape or badge", "Launcher", "Installation", "Game crash", "Bug report", "Other",
];

#[derive(Debug, Clone, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Plus {
    #[serde(default)]
    pub active: bool,
    #[serde(default)]
    pub expires_at: Option<i64>,
    #[serde(default)]
    pub auto_renew: bool,
    #[serde(default)]
    pub source: Option<String>,
    #[serde(default)]
    pub price_coins: i64,
    #[serde(default)]
    pub balance: i64,
}

#[derive(Debug, Clone, Deserialize)]
pub struct TicketMessage {
    pub author_role: String,
    #[serde(default)]
    pub author: String,
    #[serde(default)]
    pub created_at: serde_json::Value,
    #[serde(default)]
    pub body: String,
}

#[derive(Debug, Clone, Deserialize)]
pub struct Ticket {
    pub id: i64,
    #[serde(default)]
    pub category: String,
    #[serde(default)]
    pub subject: String,
    #[serde(default)]
    pub status: String,
    #[serde(default)]
    pub updated_at: serde_json::Value,
    #[serde(default)]
    pub messages: Vec<TicketMessage>,
}

pub struct Extra {
    pub balance: Option<i64>,
    pub plus: Option<Plus>,
    pub plus_error: String,
    pub plus_busy: bool,
    pub plus_auto_renew_choice: bool,
    pub tickets: Vec<Ticket>,
    pub composing: bool,
    pub selected: Option<Ticket>,
    pub category: Option<String>,
    pub subject: String,
    pub body: text_editor::Content,
    pub reply: text_editor::Content,
    pub support_busy: bool,
    pub support_error: String,
}

impl Default for Extra {
    fn default() -> Self {
        Self {
            balance: None,
            plus: None,
            plus_error: String::new(),
            plus_busy: false,
            plus_auto_renew_choice: true,
            tickets: Vec::new(),
            composing: false,
            selected: None,
            category: None,
            subject: String::new(),
            body: text_editor::Content::new(),
            reply: text_editor::Content::new(),
            support_busy: false,
            support_error: String::new(),
        }
    }
}

#[derive(Debug, Clone)]
pub enum Msg {
    // plus
    LoadPlus,
    PlusLoaded(Result<Plus, String>),
    AutoRenewChoice(bool),
    BuyPlus,
    SetAutoRenew(bool),
    CancelPlus,
    PlusChanged(Result<Plus, String>),
    OpenStore,
    PlusBuyConfirmed,
    AutoRenewConfirmed(bool),
    CancelConfirmed,
    BalanceLoaded(Option<i64>),
    // support
    LoadTickets,
    TicketsLoaded(Result<Vec<Ticket>, String>),
    OpenTicket(i64),
    TicketOpened(Result<Ticket, String>),
    NewTicket,
    CancelCompose,
    BackToList,
    Category(String),
    Subject(String),
    Body(text_editor::Action),
    Reply(text_editor::Action),
    Submit,
    Submitted(Result<Ticket, String>),
    SendReply,
    Replied(Result<Ticket, String>),
    // account
    GoToTransfer,
    DeleteAccount,
}

fn when(v: &serde_json::Value) -> String {
    let ms = v.as_i64().or_else(|| v.as_str().and_then(|s| s.parse().ok()));
    match ms.and_then(chrono::DateTime::from_timestamp_millis) {
        Some(t) => t.with_timezone(&chrono::Local).format("%-m/%-d/%Y, %-I:%M:%S %p").to_string(),
        None => String::new(),
    }
}

fn status_label(s: &str) -> String {
    match s {
        "waiting_for_staff" => "Waiting for support".into(),
        "waiting_for_customer" => "Waiting for you".into(),
        "completed" => "Completed".into(),
        other => other.to_string(),
    }
}

fn gold() -> Color {
    Color::from_rgb(0.894, 0.702, 0.267) // #e4b344
}

fn card<'a>(content: impl Into<Element<'a, Message>>) -> Element<'a, Message> {
    container(content.into()).width(Fill).style(theme::panel).into()
}

fn row_item<'a>(left: &'a str, right: Element<'a, Message>) -> Element<'a, Message> {
    container(row![text(left).size(11).color(theme::TEXT_MUTED).width(Fill), right].align_y(Alignment::Center).spacing(20))
        .height(48)
        .padding([0, 16])
        .align_y(Alignment::Center)
        .into()
}

fn hairline<'a>() -> Element<'a, Message> {
    container(space::horizontal().height(1)).width(Fill).style(theme::flat(Color { a: 0.07, ..Color::WHITE })).into()
}

pub fn account<'a>(
    avatar: Option<&'a image::Handle>,
    name: &'a str,
    msa: bool,
    discord_name: &'a str,
    discord_avatar: Option<&'a image::Handle>,
    owned: usize,
    balance: Option<i64>,
) -> Element<'a, Message> {
    let av: Element<'a, Message> = match avatar {
        Some(h) => image(h.clone()).width(48).height(48).border_radius(6).filter_method(iced::widget::image::FilterMethod::Nearest).into(),
        None => container(space::horizontal()).width(48).height(48).style(theme::flat(Color::from_rgb(0.031, 0.035, 0.043))).into(),
    };
    let chip = container(text(if msa { "Microsoft" } else { "Offline" }).size(11).font(theme::BOLD).color(if msa { theme::GREEN } else { theme::BRAND }))
        .padding([3, 9])
        .style(move |_| container::Style {
            background: Some(iced::Background::Color(if msa { Color { r: 0.0, g: 0.9, b: 0.46, a: 0.12 } } else { theme::BRAND_SOFT })),
            border: iced::Border { color: if msa { Color { r: 0.0, g: 0.9, b: 0.46, a: 0.4 } } else { theme::BRAND_LINE }, width: 1.0, radius: iced::border::radius(999) },
            ..Default::default()
        });
    let profile = card(
        container(row![av, column![text(name).size(18).font(theme::BOLD).color(theme::TEXT), text("Leather Network account").size(11).color(theme::TEXT_MUTED)].spacing(3).width(Fill), chip].spacing(14).align_y(Alignment::Center)).padding(16),
    );
    let d_el: Element<'a, Message> = row![
        match discord_avatar { Some(h) => Element::from(image(h.clone()).width(24).height(24).border_radius(5)), None => Element::from(space::horizontal().width(0)) },
        text(if discord_name.is_empty() { "Connected" } else { discord_name }).size(11).font(theme::BOLD).color(theme::TEXT),
    ]
    .spacing(8)
    .align_y(Alignment::Center)
    .into();
    let list = card(column![
        row_item("Account type", text(if msa { "Microsoft account" } else { "Offline account" }).size(11).font(theme::BOLD).color(theme::TEXT).into()),
        hairline(),
        row_item("Discord", d_el),
        hairline(),
        row_item("Network data", text(format!("{owned} cosmetics · {} coins", balance.map(|b| b.to_string()).unwrap_or_else(|| "-".into()))).size(11).font(theme::BOLD).color(theme::TEXT).into()),
    ]);
    let action = |title: &'a str, blurb: &'a str, label: &'a str, danger: bool, msg: Message| -> Element<'a, Message> {
        container(
            row![
                column![text(title).size(12).font(theme::BOLD).color(theme::TEXT), text(blurb).size(10).color(theme::TEXT_MUTED)].spacing(3).width(Fill),
                button(text(label).size(14).font(theme::BOLD).color(if danger { Color::from_rgb(0.933, 0.549, 0.549) } else { theme::TEXT }))
                    .padding([9, 15])
                    .style(move |_, status| {
                        let h = matches!(status, button::Status::Hovered);
                        button::Style {
                            background: Some(iced::Background::Color(if danger { Color { r: 0.937, g: 0.267, b: 0.267, a: if h { 0.08 } else { 0.0 } } } else { Color { a: if h { 0.24 } else { 0.17 }, ..Color::WHITE } })),
                            text_color: theme::TEXT,
                            border: iced::Border { color: if danger { Color { r: 0.937, g: 0.267, b: 0.267, a: if h { 0.45 } else { 0.25 } } } else { Color { a: 0.07, ..Color::WHITE } }, width: 1.0, radius: iced::border::radius(9) },
                            ..Default::default()
                        }
                    })
                    .on_press(msg),
            ]
            .spacing(20)
            .align_y(Alignment::Center),
        )
        .height(64)
        .padding([0, 16])
        .align_y(Alignment::Center)
        .into()
    };
    let actions = card(column![
        action("Transfer account", "Choose another Minecraft account to move your Network data to.", "Transfer", false, Message::NetworkMore(Msg::GoToTransfer)),
        hairline(),
        action("Delete account", "Permanently deletes your profile, friends, cosmetics, coins, and messages.", "Delete", true, Message::NetworkMore(Msg::DeleteAccount)),
    ]);
    container(column![profile, list, actions].spacing(14)).max_width(560).into()
}

pub fn info<'a>() -> Element<'a, Message> {
    container(column![
        text("About Leather Network").size(24).color(theme::TEXT),
        text("The Leather Network is a custom, fully integrated ecosystem built on top of the Leather Client mod. By authenticating your Minecraft account with a verified Discord identity, you lock your username against impersonation. Your friends can find you, send you direct messages, and see when you're online playing Leather Client - all in one place.")
            .size(16)
            .color(theme::TEXT_MUTED),
    ].spacing(16))
    .padding(40)
    .width(Fill)
    .style(theme::setting_card)
    .into()
}

fn btn<'a>(label: String, primary: bool, msg: Option<Message>) -> Element<'a, Message> {
    let b = button(text(label).size(14).font(theme::BOLD)).padding([9, 15]).style(theme::lx_button(primary));
    match msg {
        Some(m) => b.on_press(m).into(),
        None => b.into(),
    }
}

pub fn plus<'a>(x: &'a Extra) -> Element<'a, Message> {
    if !x.plus_error.is_empty() {
        return container(column![text("Leather Plus unavailable").size(25).color(theme::TEXT), text(x.plus_error.as_str()).color(theme::TEXT_MUTED)].spacing(8).align_x(Alignment::Center)).center_x(Fill).padding(60).into();
    }
    let Some(p) = &x.plus else {
        return container(text("Loading Leather Plus…").color(theme::TEXT_MUTED)).center_x(Fill).padding(60).into();
    };
    let date = |ms: Option<i64>| ms.and_then(chrono::DateTime::from_timestamp_millis).map(|t| t.with_timezone(&chrono::Local).format("%-m/%-d/%Y").to_string()).unwrap_or_else(|| "-".into());
    let busy = x.plus_busy;
    if p.active {
        let paid = p.source.as_deref() == Some("paid");
        let hero = container(
            row![
                column![
                    text("LEATHER PLUS").size(11).font(theme::EXTRA_BOLD).color(gold()),
                    text("Your membership is active").size(25).font(theme::BOLD).color(theme::TEXT),
                    text(if paid { format!("{} LC per 30 days", p.price_coins) } else { "Complimentary admin award - no LC charged.".to_string() }).color(theme::TEXT_MUTED),
                ]
                .spacing(6)
                .width(Fill),
                container(column![text(if p.auto_renew { "Next renewal" } else { "Ends on" }).size(11).color(theme::TEXT_MUTED), text(date(p.expires_at)).size(15).font(theme::BOLD).color(theme::TEXT)].spacing(4).align_x(Alignment::End))
                    .padding([12, 15])
                    .style(theme::flat_card(Color { a: 0.0, ..Color::WHITE })),
            ]
            .spacing(24)
            .align_y(Alignment::Center),
        )
        .padding(28)
        .width(Fill)
        .style(|_| container::Style {
            background: Some(iced::Background::Gradient(iced::gradient::Linear::new(2.35).add_stop(0.0, Color { r: 0.855, g: 0.647, b: 0.125, a: 0.14 }).add_stop(1.0, Color { a: 0.025, ..Color::WHITE }).into())),
            border: iced::Border { color: Color { r: 0.855, g: 0.647, b: 0.125, a: 0.35 }, width: 1.0, radius: iced::border::radius(12) },
            ..Default::default()
        });
        let perk = |icon: iced::widget::svg::Svg<'a>, t: &'a str, d: &'a str| -> Element<'a, Message> {
            container(column![icon, text(t).size(14).font(theme::BOLD).color(theme::TEXT), text(d).size(12).color(theme::TEXT_MUTED)].spacing(7))
                .padding(17)
                .width(Fill)
                .height(125)
                .style(theme::flat_card(Color { a: 0.025, ..Color::WHITE }))
                .into()
        };
        let perks = row![
            perk(icons::sparkles(22.0, gold()), "Golden Plus badge", "Use the gold badge from your cosmetic locker."),
            perk(icons::check_circle(22.0, gold()), "Leather Plus cape", "Exclusive cape #13 while your membership is active."),
            perk(icons::users(22.0, gold()), "Discord role", "Your Leather Plus supporter role and access."),
        ]
        .spacing(12);
        let tail: Element<'a, Message> = if paid {
            let mut c = checkbox(p.auto_renew).label(format!("Auto-renew for {} LC every 30 days", p.price_coins)).size(16).text_size(13).style(theme::white_checkbox);
            if !busy {
                c = c.on_toggle(|v| Message::NetworkMore(Msg::SetAutoRenew(v)));
            }
            container(column![
                c,
                text(if p.auto_renew { "Your balance is charged on the renewal date. If it cannot cover the charge, Plus expires.".to_string() } else { format!("Auto-renew is off. Your perks stay active until {}.", date(p.expires_at)) }).size(12).color(theme::TEXT_MUTED),
            ].spacing(8))
            .padding([14, 16])
            .width(Fill)
            .style(theme::flat_card(Color { a: 0.025, ..Color::WHITE }))
            .into()
        } else if p.auto_renew {
            let b = button(text(if busy { "Cancelling…" } else { "Cancel complimentary renewal" }).color(Color::from_rgb(0.988, 0.647, 0.647))).padding([9, 14]).style(|_, _| button::Style {
                background: Some(iced::Background::Color(Color { r: 0.937, g: 0.267, b: 0.267, a: 0.08 })),
                text_color: Color::from_rgb(0.988, 0.647, 0.647),
                border: iced::Border { color: Color { r: 0.937, g: 0.267, b: 0.267, a: 0.35 }, width: 1.0, radius: iced::border::radius(7) },
                ..Default::default()
            });
            if busy { b.into() } else { b.on_press(Message::NetworkMore(Msg::CancelPlus)).into() }
        } else {
            text(format!("Your perks remain active until {}.", date(p.expires_at))).size(12).color(theme::TEXT_MUTED).into()
        };
        return column![hero, perks, tail].spacing(14).into();
    }
    let can_buy = !busy && p.balance >= p.price_coins;
    container(
        column![
            icons::sparkles(38.0, gold()),
            text("You don’t have Leather Plus ):").size(24).font(theme::BOLD).color(theme::TEXT),
            text(format!("Get the golden badge, exclusive Plus cape, and Discord supporter role for {} LC per 30 days.", p.price_coins)).color(theme::TEXT_MUTED).align_x(Alignment::Center),
            text(format!("Balance: {} LC", p.balance)).color(theme::TEXT_MUTED),
            checkbox(x.plus_auto_renew_choice).label(format!("Auto-renew for {} LC every 30 days", p.price_coins)).on_toggle(|v| Message::NetworkMore(Msg::AutoRenewChoice(v))).size(16).text_size(13).style(theme::white_checkbox),
            row![
                btn(if busy { "Buying…".to_string() } else { format!("Buy Leather Plus · {} LC", p.price_coins) }, true, can_buy.then(|| Message::NetworkMore(Msg::BuyPlus))),
                btn("Buy Leather Coins".into(), false, Some(Message::NetworkMore(Msg::OpenStore))),
                btn("Refresh balance".into(), false, Some(Message::NetworkMore(Msg::LoadPlus))),
            ]
            .spacing(9),
        ]
        .spacing(14)
        .align_x(Alignment::Center)
        .max_width(460),
    )
    .center_x(Fill)
    .padding(40)
    .into()
}

pub fn support<'a>(x: &'a Extra) -> Element<'a, Message> {
    let heading = row![
        column![text("Support tickets").size(19).font(theme::BOLD).color(theme::TEXT), text("Send us a ticket and follow replies here.").color(theme::TEXT_MUTED)].spacing(4).width(Fill),
        button(text("New ticket").size(14).font(theme::BOLD).color(Color::from_rgb(0.09, 0.07, 0.05)))
            .padding([9, 15])
            .style(|_, _| button::Style { background: Some(iced::Background::Color(Color::from_rgb(0.882, 0.631, 0.275))), text_color: Color::BLACK, border: iced::border::rounded(9), ..Default::default() })
            .on_press(Message::NetworkMore(Msg::NewTicket)),
    ]
    .align_y(Alignment::Start);
    let mut col = column![heading].spacing(18);
    if !x.support_error.is_empty() {
        col = col.push(text(x.support_error.as_str()).color(Color::from_rgb(1.0, 0.475, 0.475)));
    }
    let field = |s: &'a str| text(s).size(13).color(theme::TEXT_MUTED);
    if x.composing {
        let cats: Vec<String> = SUPPORT_CATEGORIES.iter().map(|s| s.to_string()).collect();
        let ok = !x.support_busy && x.category.is_some() && !x.subject.trim().is_empty() && !x.body.text().trim().is_empty();
        col = col.push(
            container(
                column![
                    text("New ticket").size(16).font(theme::BOLD).color(theme::TEXT),
                    field("Category"),
                    pick_list(cats, x.category.clone(), |c| Message::NetworkMore(Msg::Category(c))).placeholder("Choose what this is about").width(Fill).padding(11).style(theme::pick_list).menu_style(theme::pick_menu),
                    field("Subject"),
                    text_input("A short summary", &x.subject).on_input(|t| Message::NetworkMore(Msg::Subject(t.chars().take(100).collect()))).padding(11).style(theme::modal_input),
                    field("Issue"),
                    text_editor(&x.body).placeholder("Describe the issue and include any useful order ID or error message…").on_action(|a| Message::NetworkMore(Msg::Body(a))).height(130).padding(11),
                    row![space::horizontal(), btn("Cancel".into(), false, Some(Message::NetworkMore(Msg::CancelCompose))), btn("Submit ticket".into(), true, ok.then(|| Message::NetworkMore(Msg::Submit)))].spacing(8),
                ]
                .spacing(8),
            )
            .padding(20)
            .max_width(650)
            .style(theme::flat_card(Color::from_rgb(0.106, 0.114, 0.129))),
        );
    } else if let Some(t) = &x.selected {
        let mut thread = column![
            row![btn("← All tickets".into(), false, Some(Message::NetworkMore(Msg::BackToList))), space::horizontal(), btn("Refresh".into(), false, Some(Message::NetworkMore(Msg::OpenTicket(t.id))))],
            text(format!("#{} {}", t.id, t.subject)).size(16).font(theme::BOLD).color(theme::TEXT),
            text(format!("{} · {}", t.category, status_label(&t.status))).size(13).color(theme::TEXT_MUTED),
        ]
        .spacing(10);
        for m in &t.messages {
            thread = thread.push(
                container(column![
                    text(if m.author_role == "customer" { "You" } else { m.author.as_str() }).font(theme::BOLD).color(theme::TEXT),
                    text(when(&m.created_at)).size(12).color(theme::TEXT_MUTED),
                    text(m.body.as_str()).color(theme::TEXT),
                ].spacing(6))
                .padding(10)
                .width(Fill)
                .style(theme::flat_card(Color::from_rgb(0.09, 0.098, 0.114))),
            );
        }
        if t.status != "completed" {
            thread = thread.push(text_editor(&x.reply).placeholder("Write a reply…").on_action(|a| Message::NetworkMore(Msg::Reply(a))).height(110).padding(11));
            thread = thread.push(btn("Send reply".into(), true, (!x.support_busy && !x.reply.text().trim().is_empty()).then(|| Message::NetworkMore(Msg::SendReply))));
        } else {
            thread = thread.push(text("Completed - replies are disabled. Open a new ticket if you need more help.").size(13).color(theme::TEXT_MUTED));
        }
        col = col.push(container(thread).padding(20).width(Fill).style(theme::flat_card(Color::from_rgb(0.106, 0.114, 0.129))));
    } else {
        col = col.push(row![text("Your submitted tickets").font(theme::SEMIBOLD).color(theme::TEXT), space::horizontal(), btn("Refresh".into(), false, Some(Message::NetworkMore(Msg::LoadTickets)))]);
        if x.tickets.is_empty() {
            col = col.push(container(text("No tickets open").color(theme::TEXT_MUTED)).padding(25).center_x(Fill).style(theme::flat_card(Color::from_rgb(0.125, 0.133, 0.149))));
        } else {
            for t in &x.tickets {
                col = col.push(
                    button(column![
                        row![text(format!("#{} {}", t.id, t.subject)).size(14).font(theme::BOLD).color(theme::TEXT).width(Fill), container(text(status_label(&t.status)).size(12).color(Color::from_rgb(0.839, 0.690, 0.431))).padding([3, 9]).style(|_| container::Style { background: Some(iced::Background::Color(Color::from_rgb(0.235, 0.2, 0.141))), border: iced::Border { color: Color::from_rgb(0.443, 0.333, 0.204), width: 1.0, radius: iced::border::radius(99) }, ..Default::default() })],
                        text(format!("{} · Updated {}", t.category, when(&t.updated_at))).size(12).color(theme::TEXT_MUTED),
                    ].spacing(5))
                    .width(Fill)
                    .padding(15)
                    .style(|_, status| button::Style {
                        background: Some(iced::Background::Color(if matches!(status, button::Status::Hovered) { Color::from_rgb(0.173, 0.188, 0.212) } else { Color::from_rgb(0.141, 0.153, 0.173) })),
                        text_color: Color::WHITE,
                        border: iced::Border { color: Color::from_rgb(0.231, 0.243, 0.271), width: 1.0, radius: iced::border::radius(9) },
                        ..Default::default()
                    })
                    .on_press(Message::NetworkMore(Msg::OpenTicket(t.id))),
                );
            }
        }
    }
    scrollable(container(card(container(col).padding(26))).padding(iced::Padding::default())).direction(scrollable::Direction::Vertical(scrollable::Scrollbar::new().width(0).scroller_width(0))).height(iced::Length::Shrink).into()
}
