//! Leather Network tab: Discord sign-in, terms consent, account transfer, and the cosmetic locker.
use crate::{icons, smooth_scroll, theme, Message};
use iced::widget::{button, column, container, image, responsive, row, scrollable, space, stack, text};
use iced::{Alignment, Color, ContentFit, Element, Fill, Length};
use leather_core::Account;
use serde::Deserialize;
use std::collections::HashMap;

const TERMS_HTML: &str = include_str!("../assets/legal/terms.html");
const PRIVACY_HTML: &str = include_str!("../assets/legal/privacy.html");

#[derive(Debug, Clone, Deserialize)]
pub struct DiscordUser {
    pub id: String,
    pub username: String,
    #[serde(default)]
    pub avatar: Option<String>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct Terms {
    #[serde(default)]
    pub accepted: bool,
    #[serde(default)]
    pub version: serde_json::Value,
}

#[derive(Debug, Clone, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Badge {
    pub id: String,
    pub name: String,
    #[serde(default)]
    pub description: String,
    #[serde(default)]
    pub color: String,
    #[serde(default)]
    pub outline_url: String,
    #[serde(default)]
    pub fill_url: String,
}

#[derive(Debug, Clone, Default)]
pub struct Inventory {
    pub items: Vec<String>,
    pub owned_badges: Vec<String>,
    pub equipped_badge: String,
    pub equipped_cape: Option<String>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub enum Tab {
    #[default]
    Inventory,
    Shop,
    LeatherPlus,
    Support,
    Account,
    Info,
}

impl Tab {
    pub const ALL: [Tab; 6] = [Tab::Inventory, Tab::Shop, Tab::LeatherPlus, Tab::Support, Tab::Account, Tab::Info];
    fn label(self) -> &'static str {
        match self {
            Tab::Inventory => "Inventory",
            Tab::Shop => "Shop",
            Tab::LeatherPlus => "Leather +",
            Tab::Support => "Support",
            Tab::Account => "Account Management",
            Tab::Info => "Info",
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub enum Category {
    #[default]
    Badges,
    BackPapers,
    Emotes,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub enum Step {
    #[default]
    Terms,
    Privacy,
}

#[derive(Default)]
pub struct State {
    pub token: Option<String>,
    pub user: Option<DiscordUser>,
    pub user_avatar: Option<image::Handle>,
    pub account_avatar: Option<image::Handle>,
    pub linked: Option<(String, String)>,
    pub terms: Option<Terms>,
    pub terms_error: String,
    pub step: Step,
    pub terms_checked: bool,
    pub privacy_checked: bool,
    pub terms_busy: bool,
    pub tab: Tab,
    pub category: Category,
    pub avatar_menu: bool,
    pub badges: Vec<Badge>,
    pub inv: Inventory,
    pub images: HashMap<String, image::Handle>,
    pub status: String,
    pub extra: crate::network_more::Extra,
    pub shop: crate::shop::State,
}

#[derive(Debug, Clone)]
pub enum Msg {
    Login,
    LoggedIn(Result<String, String>),
    Logout,
    UserLoaded(Option<DiscordUser>),
    UserAvatar(Option<image::Handle>),
    WhoAmI(Option<(String, String)>),
    TermsLoaded(Result<Terms, String>),
    CheckTerms(bool),
    CheckPrivacy(bool),
    NextStep,
    BackStep,
    AcceptTerms,
    TermsAccepted(Result<Terms, String>),
    Transfer,
    Transferred(Result<(String, String, String), String>),
    Tab(Tab),
    Category(Category),
    ToggleAvatarMenu,
    InventoryLoaded(Result<(Vec<Badge>, Inventory), String>),
    EquipBadge(String),
    BadgeEquipped(Result<String, String>),
    EquipCape(Option<String>),
    Image(String, Option<image::Handle>),
    AccountManagement,
    AccountFace(Option<image::Handle>),
    AccountDeleted(Result<String, String>),
}


fn strip_tags(s: &str) -> String {
    let mut out = String::new();
    let mut in_tag = false;
    for c in s.chars() {
        match c {
            '<' => in_tag = true,
            '>' => in_tag = false,
            c if !in_tag => out.push(c),
            _ => {}
        }
    }
    out.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'")
}

/// (is_heading, text) for each `<h1>/<h2>/<p>` block in the document body.
fn legal_blocks(html: &str) -> Vec<(bool, String)> {
    let body = html.split("</style>").nth(1).unwrap_or(html);
    let mut blocks = Vec::new();
    let mut rest = body;
    while let Some(start) = rest.find('<') {
        let tag_end = rest[start..].find('>').map(|i| start + i);
        let Some(tag_end) = tag_end else { break };
        let tag = &rest[start + 1..tag_end];
        let name = tag.split_whitespace().next().unwrap_or("");
        if matches!(name, "h1" | "h2" | "p") {
            let close = format!("</{name}>");
            if let Some(end) = rest[tag_end..].find(&close) {
                let inner = &rest[tag_end + 1..tag_end + end];
                blocks.push((name != "p", strip_tags(inner)));
                rest = &rest[tag_end + end + close.len()..];
                continue;
            }
        }
        rest = &rest[tag_end + 1..];
    }
    blocks
}

fn legal_view<'a>(html: &'static str) -> Element<'a, Message> {
    static CACHE: std::sync::OnceLock<std::sync::Mutex<Vec<(usize, &'static [(bool, String)])>>> = std::sync::OnceLock::new();
    let ptr = html.as_ptr() as usize;
    let blocks: &'static [(bool, String)] = {
        let mut map = CACHE.get_or_init(|| std::sync::Mutex::new(Vec::new())).lock().unwrap();
        if let Some((_, b)) = map.iter().find(|(p, _)| *p == ptr) {
            *b
        } else {
            let parsed: &'static [(bool, String)] = Box::leak(legal_blocks(html).into_boxed_slice());
            map.push((ptr, parsed));
            parsed
        }
    };
    let mut col = column![].spacing(10);
    for (heading, t) in blocks {
        col = col.push(if *heading {
            text(t.as_str()).size(16).font(theme::BOLD).color(theme::TEXT)
        } else {
            text(t.as_str()).size(13).color(Color::from_rgb(0.933, 0.933, 0.933))
        });
    }
    smooth_scroll::smooth(
        scrollable(container(col).padding(iced::Padding { right: 12.0, ..Default::default() }))
            .direction(scrollable::Direction::Vertical(scrollable::Scrollbar::new().width(8).scroller_width(6).margin(0)))
            .style(theme::scroll)
            .height(Fill),
    )
}

fn network_account_type(t: &str) -> &'static str {
    if t == "offline" || t == "cracked" { "cracked" } else { "msa" }
}

pub fn view<'a>(s: &'a State, active: Option<&'a Account>) -> Element<'a, Message> {
    let sub: Element<'a, Message> = match &s.user {
        Some(u) => row![
            text("Signed in as ").size(13).color(theme::TEXT_MUTED),
            text(u.username.as_str()).size(13).font(theme::BOLD).color(theme::TEXT)
        ]
        .into(),
        None => text("Cosmetics and cross-client presence").size(13).color(theme::TEXT_MUTED).into(),
    };
    let title = column![text("Leather Network").size(30).font(theme::BOLD).color(theme::TEXT), sub].spacing(4);

    let mut head = row![title, space::horizontal()].align_y(Alignment::End);
    if let Some(avatar) = &s.user_avatar {
        head = head.push(
            button(image(avatar.clone()).width(34).height(34).border_radius(17))
                .padding(0)
                .style(|_, _| button::Style::default())
                .on_press(Message::Network(Msg::ToggleAvatarMenu)),
        );
    }

    let body: Element<'a, Message> = if s.user.is_none() {
        panel_center(
            column![
                icons::users(64.0, theme::TEXT_MUTED),
                text("Authentication Required").size(24).color(theme::TEXT),
                text("You must link your Discord account to access the Leather Network. This secures your Minecraft username and gives you access to Friends, Capes, and more.")
                    .size(14)
                    .color(theme::TEXT_MUTED)
                    .align_x(Alignment::Center),
                space::vertical().height(8),
                button(text("Log In with Discord").size(18).font(theme::BOLD).color(Color::WHITE))
                    .padding([16, 32])
                    .style(|_, status| button::Style {
                        background: Some(iced::Background::Color(if matches!(status, button::Status::Hovered) { Color::from_rgb(0.29, 0.34, 0.9) } else { Color::from_rgb(0.345, 0.396, 0.949) })),
                        text_color: Color::WHITE,
                        border: iced::border::rounded(8),
                        ..Default::default()
                    })
                    .on_press(Message::Network(Msg::Login)),
            ]
            .spacing(16)
            .align_x(Alignment::Center)
            .max_width(400)
            .into(),
        )
    } else if s.linked.is_some() && s.terms.is_none() {
        container(
            text(if s.terms_error.is_empty() { "Checking your Leather Network account…" } else { s.terms_error.as_str() })
                .color(if s.terms_error.is_empty() { theme::TEXT } else { Color::from_rgb(1.0, 0.463, 0.463) }),
        )
        .padding(20)
        .width(Fill)
        .style(theme::panel)
        .into()
    } else if s.linked.is_some() && !s.terms.as_ref().map_or(false, |t| t.accepted) {
        consent(s)
    } else if let Some(((name, ltype), acc)) = s
        .linked
        .as_ref()
        .zip(active)
        .filter(|((n, t), a)| !n.eq_ignore_ascii_case(&a.username) || network_account_type(&a.account_type) != t.as_str())
    {
        let to_online = acc.username.eq_ignore_ascii_case(name) && ltype == "cracked" && network_account_type(&acc.account_type) == "msa";
        let red = Color::from_rgb(0.937, 0.267, 0.267);
        container(
            column![
                icons::user(64.0, red),
                text(if to_online { "Change to Online" } else { "Transfer Leather Network" }).size(24).color(red),
                text(format!(
                    "Your Leather Network data is linked to {name} ({ltype}). Move it to the currently active {} ({}) account?",
                    acc.username,
                    network_account_type(&acc.account_type)
                ))
                .size(14)
                .color(Color::from_rgb(0.988, 0.647, 0.647))
                .align_x(Alignment::Center),
                button(text(if to_online { "Change to Online" } else { "Initiate Transfer" }).font(theme::BOLD).color(Color::BLACK))
                    .padding([12, 24])
                    .style(theme::white_button)
                    .on_press(Message::Network(Msg::Transfer)),
            ]
            .spacing(16)
            .align_x(Alignment::Center)
            .max_width(500),
        )
        .center(Fill)
        .style(|_| container::Style {
            background: Some(iced::Background::Color(Color { r: 0.863, g: 0.149, b: 0.149, a: 0.1 })),
            border: iced::Border { color: Color { r: 0.863, g: 0.149, b: 0.149, a: 0.3 }, width: 1.0, radius: iced::border::radius(12) },
            ..Default::default()
        })
        .into()
    } else {
        main_view(s)
    };

    let page = container(column![head, space::vertical().height(28), body].height(Fill)).padding([32, 40]).width(Fill).height(Fill);
    if s.avatar_menu {
        let menu = container(
            column![
                button(text("Account Management").size(13)).width(Fill).padding([8, 12]).style(theme::dropdown_item(false)).on_press(Message::Network(Msg::AccountManagement)),
                button(text("Logout").size(13).color(Color::from_rgb(1.0, 0.42, 0.42))).width(Fill).padding([8, 12]).style(theme::dropdown_item(false)).on_press(Message::Network(Msg::Logout)),
            ]
            .spacing(4),
        )
        .width(180)
        .padding(8)
        .style(theme::dropdown);
        stack![page, container(menu).width(Fill).align_x(Alignment::End).padding(iced::Padding { top: 80.0, right: 40.0, ..Default::default() })].into()
    } else {
        page.into()
    }
}

fn panel_center<'a>(content: Element<'a, Message>) -> Element<'a, Message> {
    container(content).center(Fill).padding(40).style(theme::panel).into()
}

fn consent<'a>(s: &'a State) -> Element<'a, Message> {
    let terms_step = s.step == Step::Terms;
    let doc = container(legal_view(if terms_step { TERMS_HTML } else { PRIVACY_HTML }))
        .padding(12)
        .width(Fill)
        .height(Fill)
        .style(|_| container::Style {
            background: Some(iced::Background::Color(Color::from_rgb(0.063, 0.067, 0.078))),
            border: iced::Border { color: Color { a: 0.07, ..Color::WHITE }, width: 1.0, radius: iced::border::radius(8) },
            ..Default::default()
        });
    let checked = if terms_step { s.terms_checked } else { s.privacy_checked };
    let label = if terms_step { "I agree to the Terms of Service." } else { "I agree to the Privacy Notice." };
    let boxed = iced::widget::checkbox(checked)
        .label(label)
        .on_toggle(move |v| Message::Network(if terms_step { Msg::CheckTerms(v) } else { Msg::CheckPrivacy(v) }))
        .size(16)
        .style(theme::white_checkbox);
    let btn = |label: &'a str, primary: bool, on: Option<Message>| {
        let b = button(text(label).size(14).font(theme::BOLD)).padding([9, 15]).style(theme::lx_button(primary));
        match on {
            Some(m) => b.on_press(m),
            None => b,
        }
    };
    let mut actions = row![].spacing(8);
    if !terms_step {
        actions = actions.push(btn("Back", false, Some(Message::Network(Msg::BackStep))));
    }
    actions = actions.push(if terms_step {
        btn("Next: Privacy Notice", true, s.terms_checked.then(|| Message::Network(Msg::NextStep)))
    } else {
        btn(
            if s.terms_busy { "Saving…" } else { "Finish" },
            true,
            (s.terms_checked && s.privacy_checked && !s.terms_busy).then(|| Message::Network(Msg::AcceptTerms)),
        )
    });
    let mut col = column![doc].spacing(10).height(Fill);
    if !s.terms_error.is_empty() {
        col = col.push(text(s.terms_error.as_str()).size(13).color(Color::from_rgb(1.0, 0.463, 0.463)));
    }
    col = col.push(boxed).push(actions);
    container(container(col).padding(16).max_width(760).height(Fill)).center_x(Fill).height(Fill).style(theme::panel).into()
}

fn seg<'a>(current: Tab) -> Element<'a, Message> {
    let items = Tab::ALL.iter().fold(row![].spacing(3), |r, t| {
        let on = *t == current;
        r.push(
            button(text(t.label()).size(14).font(theme::BOLD).wrapping(iced::widget::text::Wrapping::None))
                .padding([8, 17])
                .style(move |_, status| {
                    let hovered = matches!(status, button::Status::Hovered | button::Status::Pressed);
                    button::Style {
                        background: if on { Some(iced::Background::Color(Color { a: 0.05, ..Color::WHITE })) } else { None },
                        text_color: if on || hovered { theme::TEXT } else { theme::TEXT_MUTED },
                        border: iced::Border { color: if on { Color { a: 0.07, ..Color::WHITE } } else { Color::TRANSPARENT }, width: 1.0, radius: iced::border::radius(8) },
                        ..Default::default()
                    }
                })
                .on_press(Message::Network(Msg::Tab(*t))),
        )
    });
    container(items)
        .padding(4)
        .style(|_| container::Style {
            background: Some(iced::Background::Color(Color { a: 0.4, ..Color::BLACK })),
            border: iced::Border { color: Color { a: 0.07, ..Color::WHITE }, width: 1.0, radius: iced::border::radius(11) },
            ..Default::default()
        })
        .into()
}

fn main_view<'a>(s: &'a State) -> Element<'a, Message> {
    let content: Element<'a, Message> = match s.tab {
        Tab::Inventory => inventory(s),
        Tab::Info => crate::network_more::info(),
        Tab::LeatherPlus => container(crate::network_more::plus(&s.extra)).padding(26).width(Fill).style(theme::panel).into(),
        Tab::Support => crate::network_more::support(&s.extra),
        Tab::Account => crate::network_more::account(
            s.account_avatar.as_ref(),
            s.linked.as_ref().map(|l| l.0.as_str()).unwrap_or(""),
            s.linked.as_ref().map_or(true, |l| l.1 == "msa"),
            s.user.as_ref().map(|u| u.username.as_str()).unwrap_or(""),
            s.user_avatar.as_ref(),
            s.inv.items.len(),
            s.extra.balance,
        ),
        Tab::Shop => container(crate::shop::view(&s.shop, &s.inv.items, s.extra.balance, &s.images)).padding(26).width(Fill).style(theme::panel).into(),
    };
    column![
        seg(s.tab),
        smooth_scroll::smooth(
            scrollable(container(content).padding(iced::Padding { right: 12.0, ..Default::default() }))
                .direction(scrollable::Direction::Vertical(scrollable::Scrollbar::new().width(8).scroller_width(6).margin(0)))
                .style(theme::scroll)
                .width(Fill)
                .height(Fill),
        ),
    ]
    .spacing(22)
    .height(Fill)
    .into()
}

pub fn parse_color(hex: &str) -> Color {
    let h = hex.trim_start_matches('#');
    let v = |i: usize| u8::from_str_radix(h.get(i..i + 2).unwrap_or("ff"), 16).unwrap_or(255) as f32 / 255.0;
    if h.len() >= 6 { Color::from_rgb(v(0), v(2), v(4)) } else { Color::WHITE }
}

fn inventory<'a>(s: &'a State) -> Element<'a, Message> {
    let cat_button = |label: String, cat: Category| {
        let on = s.category == cat;
        button(text(label).size(14).font(theme::BOLD))
            .padding([8, 17])
            .style(move |_, status| {
                let hovered = matches!(status, button::Status::Hovered);
                button::Style {
                    background: if on { Some(iced::Background::Color(Color { a: 0.05, ..Color::WHITE })) } else { None },
                    text_color: if on || hovered { theme::TEXT } else { theme::TEXT_MUTED },
                    border: iced::Border { color: if on { Color { a: 0.07, ..Color::WHITE } } else { Color::TRANSPARENT }, width: 1.0, radius: iced::border::radius(8) },
                    ..Default::default()
                }
            })
            .on_press(Message::Network(Msg::Category(cat)))
    };
    let cats = container(row![
        cat_button(format!("Badges · {}", s.badges.len()), Category::Badges),
        cat_button(format!("Back Papers · {}", s.inv.items.len()), Category::BackPapers),
        cat_button("Emotes".into(), Category::Emotes),
    ]
    .spacing(3))
    .padding(4)
    .style(|_| container::Style {
        background: Some(iced::Background::Color(Color { a: 0.4, ..Color::BLACK })),
        border: iced::Border { color: Color { a: 0.07, ..Color::WHITE }, width: 1.0, radius: iced::border::radius(11) },
        ..Default::default()
    });

    let head = row![
        column![
            text("Cosmetic Locker").size(19).font(theme::BOLD).color(theme::TEXT),
            text("Equipped items appear on your character for everyone on the network").size(13).color(theme::TEXT_MUTED),
        ]
        .spacing(4)
        .width(Fill),
        text(format!("{} badges · {} capes", s.inv.owned_badges.len(), s.inv.items.len()))
            .size(11)
            .font(theme::BOLD)
            .color(theme::TEXT_MUTED),
    ]
    .align_y(Alignment::Start);

    let empty = |title: &'a str, blurb: String| -> Element<'a, Message> {
        container(
            column![
                icons::package(42.0, Color { a: 0.5, ..theme::TEXT_MUTED }),
                text(title).size(19).font(theme::BOLD).color(theme::TEXT),
                text(blurb).size(14).color(theme::TEXT_MUTED).align_x(Alignment::Center),
            ]
            .spacing(6)
            .align_x(Alignment::Center)
            .max_width(420),
        )
        .center_x(Fill)
        .padding(32)
        .into()
    };

    let body: Element<'a, Message> = match s.category {
        Category::Badges => {
            if s.badges.is_empty() {
                empty("No badges in the catalogue", "The badge list didn’t load. Sign in again, or try once the server is reachable.".into())
            } else {
                responsive(move |size| {
                    let (cols, w) = cols_for(size.width, 132.0, 16.0);
                    let mut grid = column![].spacing(16);
                    for chunk in s.badges.chunks(cols) {
                        grid = grid.push(row(chunk.iter().map(|b| badge_card(s, b, w))).spacing(16));
                    }
                    grid.into()
                })
                .height(Length::Shrink)
                .into()
            }
        }
        Category::Emotes => empty("Nothing here yet", "Emotes aren’t available on your account.".into()),
        Category::BackPapers => {
            if s.inv.items.is_empty() {
                empty(
                    "No back papers owned",
                    format!(
                        "Nothing is linked to {} yet. If you expected items here, the account may not exist on the server.",
                        s.linked.as_ref().map(|l| l.0.as_str()).unwrap_or("this account")
                    ),
                )
            } else {
                responsive(move |size| {
                    let (cols, w) = cols_for(size.width, 132.0, 16.0);
                    let mut tiles: Vec<Element<'_, Message>> = vec![cape_tile(s, None, "No Cape".into(), w)];
                    for item in &s.inv.items {
                        let catalogue = s.shop.data.as_ref().and_then(|d| d.items.iter().find(|i| &i.id == item)).map(|i| i.name.clone());
                        let name = if let Some(n) = catalogue {
                            n
                        } else if item.parse::<f64>().is_ok() {
                            format!("Back Paper #{item}")
                        } else {
                            item.split('_').map(|w| { let mut c = w.chars(); c.next().map(|f| f.to_uppercase().collect::<String>() + c.as_str()).unwrap_or_default() }).collect::<Vec<_>>().join(" ")
                        };
                        tiles.push(cape_tile(s, Some(item.as_str()), name, w));
                    }
                    let mut grid = column![].spacing(16);
                    let mut it = tiles.into_iter().peekable();
                    while it.peek().is_some() {
                        grid = grid.push(row(it.by_ref().take(cols)).spacing(16));
                    }
                    grid.into()
                })
                .height(Length::Shrink)
                .into()
            }
        }
    };

    container(column![head, cats, body].spacing(18)).padding(26).width(Fill).style(theme::panel).into()
}

/// Column count and tile width for a responsive art grid at `min` tile width.
fn cols_for(width: f32, min: f32, gap: f32) -> (usize, f32) {
    let cols = (((width + gap) / (min + gap)).floor() as usize).max(1);
    let w = ((width - gap * (cols as f32 - 1.0)) / cols as f32).max(1.0);
    (cols, w)
}

/// Shortens a sentence for a card caption, on character boundaries.
fn elide(s: &str, max: usize) -> String {
    if s.chars().count() <= max {
        s.to_string()
    } else {
        let mut out: String = s.chars().take(max.saturating_sub(1)).collect();
        out.push('…');
        out
    }
}

/// The small status pill pinned to a tile's top-right corner.
fn tag<'a>(label: &'a str, bg: Color, fg: Color) -> Element<'a, Message> {
    container(text(label).size(9.0).font(theme::BOLD).color(fg))
        .padding([3, 8])
        .style(theme::flat_pill(bg))
        .into()
}

fn pin_tag<'a>(label: &'a str, bg: Color, fg: Color) -> Element<'a, Message> {
    container(tag(label, bg, fg))
        .width(Fill)
        .height(Fill)
        .align_x(Alignment::End)
        .align_y(Alignment::Start)
        .padding(8)
        .into()
}

/// Stand-in art while a badge icon is still downloading (or when the server has none).
fn badge_placeholder<'a>(color: Color, size: f32) -> Element<'a, Message> {
    container(icons::sparkles(size * 0.42, color))
        .center(Fill)
        .width(Length::Fixed(size))
        .height(Length::Fixed(size))
        .style(move |_| container::Style {
            background: Some(iced::Background::Color(Color { a: 0.12, ..color })),
            border: iced::Border { color: Color { a: 0.45, ..color }, width: 1.0, radius: iced::border::radius(size / 2.0) },
            ..Default::default()
        })
        .into()
}

/// A soft top-to-bottom colour wash used behind the art, so a badge's own colour reads even when
/// the icon itself is thin or dark.
fn wash(top: Color, bottom: Color) -> iced::Background {
    iced::Background::Gradient(
        iced::gradient::Linear::new(iced::Radians(std::f32::consts::FRAC_PI_2))
            .add_stop(0.0, top)
            .add_stop(1.0, bottom)
            .into(),
    )
}

fn badge_card<'a>(s: &'a State, b: &'a Badge, w: f32) -> Element<'a, Message> {
    let owned = s.inv.owned_badges.contains(&b.id);
    let equipped = s.inv.equipped_badge == b.id;
    let color = parse_color(&b.color);
    let art_size = (w * 0.66).min(104.0);

    // The actual composited badge art (fill mask tinted with the badge colour + outline), at a size
    // you can actually read across the grid. Placeholder keeps the tile from collapsing while loading.
    let art: Element<'a, Message> = match s.images.get(&format!("badge:{}", b.id)) {
        Some(h) => image(h.clone()).width(art_size).height(art_size).content_fit(ContentFit::Contain).into(),
        None => badge_placeholder(color, art_size),
    };

    let mut layers: Vec<Element<'a, Message>> = vec![container(art).center(Fill).height(w).into()];
    if equipped {
        layers.push(pin_tag("EQUIPPED", color, theme::ink_on(color)));
    } else if !owned {
        layers.push(pin_tag("LOCKED", Color { a: 0.10, ..Color::WHITE }, theme::TEXT_MUTED));
    }
    let stage = container(stack(layers))
        .width(Fill)
        .height(w)
        .clip(true)
        .style(move |_| container::Style {
            background: Some(wash(Color { a: if equipped { 0.22 } else { 0.13 }, ..color }, Color { a: 0.0, ..color })),
            border: iced::Border {
                color: if equipped { Color { a: 0.65, ..color } } else if owned { Color { a: 0.14, ..Color::WHITE } } else { Color { a: 0.06, ..Color::WHITE } },
                width: if equipped { 1.5 } else { 1.0 },
                radius: iced::border::radius(theme::r(10.0)),
            },
            ..Default::default()
        });

    let name_color = if equipped { color } else if owned { theme::TEXT } else { Color { a: 0.55, ..theme::TEXT } };
    let mut info = column![
        text(b.name.as_str())
            .size(13.5)
            .font(if equipped { theme::BOLD } else { theme::MEDIUM })
            .color(name_color)
            .align_x(Alignment::Center),
    ]
    .spacing(3)
    .align_x(Alignment::Center)
    .width(Fill);
    if !b.description.is_empty() {
        info = info.push(
            text(elide(&b.description, 56))
                .size(11.0)
                .color(theme::TEXT_MUTED)
                .align_x(Alignment::Center),
        );
    }

    let col = column![stage, info].spacing(10).align_x(Alignment::Center).width(w);
    let btn = button(col).width(w).padding(0).style(|_, status| button::Style {
        background: matches!(status, button::Status::Hovered).then_some(iced::Background::Color(Color { a: 0.03, ..Color::WHITE })),
        border: iced::Border { radius: iced::border::radius(theme::r(12.0)), ..Default::default() },
        ..Default::default()
    });
    if owned { btn.on_press(Message::Network(Msg::EquipBadge(b.id.clone()))).into() } else { btn.into() }
}

fn cape_tile<'a>(s: &'a State, item: Option<&'a str>, label: String, w: f32) -> Element<'a, Message> {
    let on = s.inv.equipped_cape.as_deref() == item;
    let stage_h = (w * 1.42).round();

    // Back-paper art is a 160x256 cape with transparent margins, so it is shown whole (Contain)
    // instead of being cropped by a square frame. Nearest keeps the pixel art crisp.
    let art: Element<'a, Message> = match item.and_then(|i| s.images.get(&format!("/assets/back-papers/{i}.png"))) {
        Some(h) => image(h.clone())
            .width(Fill)
            .height(Length::Fixed(stage_h - 16.0))
            .content_fit(ContentFit::Contain)
            .filter_method(iced::widget::image::FilterMethod::Nearest)
            .into(),
        None if item.is_none() => column![icons::x(24.0, Color { a: 0.3, ..Color::WHITE }), text("None").size(10.5).color(theme::TEXT_MUTED)]
            .spacing(4)
            .align_x(Alignment::Center)
            .into(),
        None => container(icons::image_off(22.0, Color { a: 0.25, ..Color::WHITE })).center(Fill).height(stage_h - 16.0).into(),
    };

    let mut layers: Vec<Element<'a, Message>> = vec![container(art).center(Fill).height(stage_h).into()];
    if on {
        layers.push(pin_tag("EQUIPPED", theme::brand(), theme::brand_ink()));
    }
    let stage = container(stack(layers))
        .width(Fill)
        .height(stage_h)
        .clip(true)
        .style(move |_| container::Style {
            background: Some(wash(
                if on { Color { a: 0.10, ..theme::brand() } } else { Color { a: 0.055, ..Color::WHITE } },
                Color { a: 0.0, ..Color::BLACK },
            )),
            border: iced::Border {
                color: if on { theme::brand_line() } else { Color { a: 0.08, ..Color::WHITE } },
                width: if on { 1.5 } else { 1.0 },
                radius: iced::border::radius(theme::r(10.0)),
            },
            ..Default::default()
        });

    let col = column![
        stage,
        text(elide(&label, 24))
            .size(12.5)
            .font(if on { theme::BOLD } else { theme::MEDIUM })
            .color(if on { theme::brand() } else { theme::TEXT })
            .align_x(Alignment::Center),
    ]
    .spacing(10)
    .align_x(Alignment::Center)
    .width(w);
    button(col)
        .width(w)
        .padding(0)
        .style(|_, status| button::Style {
            background: matches!(status, button::Status::Hovered).then_some(iced::Background::Color(Color { a: 0.03, ..Color::WHITE })),
            border: iced::Border { radius: iced::border::radius(theme::r(12.0)), ..Default::default() },
            ..Default::default()
        })
        .on_press(Message::Network(Msg::EquipCape(item.map(str::to_string))))
        .into()
}



pub async fn post_json(path: &str, body: serde_json::Value) -> Result<(u16, serde_json::Value), String> {
    let res = reqwest::Client::new()
        .post(format!("{}{}", leather_core::api_base(), path))
        .json(&body)
        .send()
        .await
        .map_err(|e| e.to_string())?;
    let status = res.status().as_u16();
    let text = res.text().await.map_err(|e| e.to_string())?;
    Ok((status, serde_json::from_str(&text).unwrap_or(serde_json::Value::String(text))))
}

pub async fn fetch_discord_user(token: String) -> Option<DiscordUser> {
    let res = reqwest::Client::new()
        .get("https://discord.com/api/v10/users/@me")
        .header("Authorization", format!("Bearer {token}"))
        .send()
        .await
        .ok()?;
    let user: DiscordUser = res.json().await.ok()?;
    Some(user)
}

pub async fn fetch_image(url: String) -> Option<image::Handle> {
    let bytes = reqwest::get(url).await.ok()?.bytes().await.ok()?;
    Some(image::Handle::from_bytes(bytes))
}

pub async fn whoami(token: String) -> Option<(String, String)> {
    let (status, data) = post_json("/auth/whoami", serde_json::json!({ "token": token })).await.ok()?;
    if status >= 300 || !data["linked"].as_bool().unwrap_or(false) {
        return None;
    }
    Some((data["mcName"].as_str()?.to_string(), data["accountType"].as_str().unwrap_or("msa").to_string()))
}

pub async fn terms(token: String) -> Result<Terms, String> {
    let (status, data) = post_json("/auth/terms", serde_json::json!({ "token": token })).await?;
    if status >= 300 {
        return Err(data["error"].as_str().unwrap_or("Could not check terms.").to_string());
    }
    serde_json::from_value(data).map_err(|e| e.to_string())
}

pub async fn accept_terms(token: String, version: serde_json::Value) -> Result<Terms, String> {
    let (status, data) = post_json("/auth/terms", serde_json::json!({ "token": token, "acceptTerms": true, "acceptPrivacy": true, "version": version })).await?;
    if status >= 300 {
        return Err(data["error"].as_str().unwrap_or("Could not record acceptance.").to_string());
    }
    serde_json::from_value(data).map_err(|e| e.to_string())
}

pub async fn fetch_inventory(mc_name: String, account_type: String) -> Result<(Vec<Badge>, Inventory), String> {
    let base = leather_core::api_base();
    let client = reqwest::Client::new();
    let badges: Vec<Badge> = match client.get(format!("{base}/api/badges")).send().await {
        Ok(r) if r.status().is_success() => r.json().await.unwrap_or_default(),
        Ok(r) => return Err(format!("Failed to fetch badge catalog: HTTP {}", r.status().as_u16())),
        Err(e) => return Err(format!("Failed to fetch badge catalog: {e}")),
    };
    let res = client
        .get(format!("{base}/api/user/{}", mc_name))
        .query(&[("account_type", account_type)])
        .send()
        .await
        .map_err(|e| e.to_string())?;
    if !res.status().is_success() {
        return Err(format!("Failed to fetch inventory for \"{mc_name}\": HTTP {}", res.status().as_u16()));
    }
    let data: serde_json::Value = res.json().await.map_err(|e| e.to_string())?;
    let items: Vec<String> = data["inventory"]
        .as_array()
        .ok_or_else(|| format!("Inventory fetch returned no data for \"{mc_name}\""))?
        .iter()
        .map(|v| v.as_str().map(str::to_string).unwrap_or_else(|| v.to_string()))
        .collect();
    let owned = data["badges"].as_array().map(|a| a.iter().filter_map(|v| v.as_str().map(str::to_string)).collect()).unwrap_or_else(|| vec!["default".to_string()]);
    Ok((
        badges,
        Inventory {
            items,
            owned_badges: owned,
            equipped_badge: data["equippedBadge"].as_str().unwrap_or("default").to_string(),
            equipped_cape: data["equippedBackPaper"].as_str().map(str::to_string),
        },
    ))
}

/// The web launcher tinted `fill.png` through a CSS mask and laid `outline.png` on top. Composite the
/// same thing once: the badge colour wherever the fill is opaque, then the outline over it.
pub async fn fetch_badge(base: String, fill: String, outline: String, color: Color) -> Option<image::Handle> {
    let fill_png = reqwest::get(format!("{base}{fill}")).await.ok()?.bytes().await.ok()?;
    let outline_png = reqwest::get(format!("{base}{outline}")).await.ok()?.bytes().await.ok()?;
    let fill = ::image::load_from_memory(&fill_png).ok()?.to_rgba8();
    let (w, h) = fill.dimensions();
    let outline = ::image::imageops::resize(&::image::load_from_memory(&outline_png).ok()?.to_rgba8(), w, h, ::image::imageops::FilterType::Lanczos3);
    let tint = [(color.r * 255.0) as f32, (color.g * 255.0) as f32, (color.b * 255.0) as f32];
    let mut out = Vec::with_capacity((w * h * 4) as usize);
    for (f, o) in fill.pixels().zip(outline.pixels()) {
        let fa = f[3] as f32 / 255.0;
        let oa = o[3] as f32 / 255.0;
        let a = oa + fa * (1.0 - oa);
        let mix = |t: f32, oc: u8| if a <= 0.0 { 0.0 } else { (oc as f32 * oa + t * fa * (1.0 - oa)) / a };
        out.extend_from_slice(&[mix(tint[0], o[0]) as u8, mix(tint[1], o[1]) as u8, mix(tint[2], o[2]) as u8, (a * 255.0) as u8]);
    }
    Some(image::Handle::from_rgba(w, h, out))
}

/// Fetches an image and cuts anti-aliased rounded corners into it, so the rounding shows even where the
/// widget would draw the picture square (used for the back-paper art).
pub async fn fetch_image_rounded(url: String, radius: f32) -> Option<image::Handle> {
    let bytes = reqwest::get(url).await.ok()?.bytes().await.ok()?;
    let mut img = ::image::load_from_memory(&bytes).ok()?.to_rgba8();
    let (w, h) = img.dimensions();
    for y in 0..h {
        for x in 0..w {
            // Distance from this pixel to the nearest corner's circle centre, if it sits in a corner square.
            let cx = if (x as f32) < radius { radius } else if x as f32 > w as f32 - radius { w as f32 - radius } else { continue };
            let cy = if (y as f32) < radius { radius } else if y as f32 > h as f32 - radius { h as f32 - radius } else { continue };
            let d = ((x as f32 + 0.5 - cx).powi(2) + (y as f32 + 0.5 - cy).powi(2)).sqrt();
            let keep = (radius - d + 0.5).clamp(0.0, 1.0);
            let p = img.get_pixel_mut(x, y);
            p[3] = (p[3] as f32 * keep) as u8;
        }
    }
    Some(image::Handle::from_rgba(w, h, img.into_raw()))
}
