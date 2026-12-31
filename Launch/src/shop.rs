//! Leather Network shop: items, bundles, filters, redeem codes, and purchase flows.
use crate::{icons, theme, Message};
use iced::widget::{button, column, container, image, mouse_area, responsive, row, space, stack, text, text_input};
use iced::{Alignment, Color, ContentFit, Element, Fill, Length};
use serde::Deserialize;
use std::collections::HashMap;

fn id_string<'de, D: serde::Deserializer<'de>>(d: D) -> Result<String, D::Error> {
    let v = serde_json::Value::deserialize(d)?;
    Ok(v.as_str().map(str::to_string).unwrap_or_else(|| v.to_string()))
}

fn id_list<'de, D: serde::Deserializer<'de>>(d: D) -> Result<Vec<String>, D::Error> {
    let v = Vec::<serde_json::Value>::deserialize(d)?;
    Ok(v.into_iter().map(|v| v.as_str().map(str::to_string).unwrap_or_else(|| v.to_string())).collect())
}

#[derive(Debug, Clone, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Item {
    #[serde(deserialize_with = "id_string")]
    pub id: String,
    pub name: String,
    #[serde(default)]
    pub price: Option<f64>,
    #[serde(default)]
    pub description: Option<String>,
    #[serde(default)]
    pub for_sale: bool,
    #[serde(default)]
    pub flags: Vec<String>,
    #[serde(default)]
    pub sold_out: bool,
    #[serde(default)]
    pub expired: bool,
}

#[derive(Debug, Clone, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Bundle {
    #[serde(deserialize_with = "id_string")]
    pub id: String,
    pub name: String,
    pub price: f64,
    #[serde(default)]
    pub discount_percent: Option<f64>,
    #[serde(default)]
    pub sale_price: Option<f64>,
    #[serde(default)]
    pub description: Option<String>,
    #[serde(default)]
    pub for_sale: bool,
    #[serde(default, deserialize_with = "id_list")]
    pub items: Vec<String>,
    #[serde(default)]
    pub sold_out: bool,
    #[serde(default)]
    pub expired: bool,
}

#[derive(Debug, Clone, Deserialize)]
pub struct Data {
    #[serde(default)]
    pub currency: Option<String>,
    #[serde(default)]
    pub items: Vec<Item>,
    #[serde(default)]
    pub bundles: Vec<Bundle>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub enum View {
    #[default]
    Shop,
    Bundles,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub enum Filter {
    #[default]
    All,
    Owned,
    ForSale,
    Limited,
    Creator,
    Free,
}

impl Filter {
    const ALL: [Filter; 6] = [Filter::All, Filter::Owned, Filter::ForSale, Filter::Limited, Filter::Creator, Filter::Free];
    fn label(self) -> &'static str {
        match self {
            Filter::All => "all",
            Filter::Owned => "owned",
            Filter::ForSale => "For Sale",
            Filter::Limited => "limited",
            Filter::Creator => "creator",
            Filter::Free => "free",
        }
    }
}

#[derive(Debug, Clone)]
pub enum Detail {
    Item(Item),
    Bundle(Bundle),
}

#[derive(Default)]
pub struct State {
    pub data: Option<Data>,
    pub failed: bool,
    pub view: View,
    pub search: String,
    pub filter: Filter,
    pub filter_open: bool,
    pub redeem: String,
    pub redeeming: bool,
    pub buying_item: Option<String>,
    pub buying_bundle: Option<String>,
    pub detail: Option<Detail>,
}

#[derive(Debug, Clone)]
pub enum Msg {
    Loaded(Result<Data, String>),
    View(View),
    Search(String),
    ToggleFilter,
    SetFilter(Filter),
    Redeem(String),
    DoRedeem,
    Redeemed(Result<(i64, Vec<String>), String>),
    OpenStore,
    OpenItem(Item),
    OpenBundle(Bundle),
    Back,
    BuyItem(Item),
    BuyItemConfirmed(Item),
    BuyBundle(Bundle),
    BuyBundleConfirmed(Bundle),
    Bought(Result<(i64, Vec<String>), String>),
}

fn muted_label<'a>(t: impl Into<String>, color: Color) -> Element<'a, Message> {
    text(t.into()).size(12).font(theme::BOLD).color(color).into()
}

fn seg<'a>(current: View) -> Element<'a, Message> {
    let b = |label: &'static str, v: View| {
        let on = v == current;
        button(text(label).size(14).font(theme::BOLD))
            .padding([8, 17])
            .style(move |_, status| button::Style {
                background: if on { Some(iced::Background::Color(Color { a: 0.05, ..Color::WHITE })) } else { None },
                text_color: if on || matches!(status, button::Status::Hovered) { theme::TEXT } else { theme::TEXT_MUTED },
                border: iced::Border { color: if on { Color { a: 0.07, ..Color::WHITE } } else { Color::TRANSPARENT }, width: 1.0, radius: iced::border::radius(8) },
                ..Default::default()
            })
            .on_press(Message::Shop(Msg::View(v)))
    };
    container(row![b("shop", View::Shop), b("bundles", View::Bundles)].spacing(3))
        .padding(4)
        .style(|_| container::Style {
            background: Some(iced::Background::Color(Color { a: 0.4, ..Color::BLACK })),
            border: iced::Border { color: Color { a: 0.07, ..Color::WHITE }, width: 1.0, radius: iced::border::radius(3) },
            ..Default::default()
        })
        .into()
}

fn art<'a>(images: &'a HashMap<String, image::Handle>, id: &str, w: f32, h: f32) -> Element<'a, Message> {
    match images.get(&format!("/assets/back-papers/{id}.png")) {
        Some(handle) => image(handle.clone()).width(w).height(h).content_fit(ContentFit::Cover).filter_method(iced::widget::image::FilterMethod::Nearest).border_radius(3).into(),
        None => space::horizontal().width(w).height(h).into(),
    }
}

fn price_line<'a>(avail: &Avail, label: String, affordable: bool, busy: bool, on: Message, struck: Option<String>) -> Element<'a, Message> {
    match avail {
        Avail::Owned => muted_label("Owned", Color::WHITE),
        Avail::Offsale => muted_label("Offsale", theme::TEXT_MUTED),
        Avail::SoldOut => muted_label("Sold Out", theme::TEXT_MUTED),
        Avail::Expired => muted_label("Expired", theme::TEXT_MUTED),
        Avail::Open => {
            let mut r = row![].spacing(5).align_y(Alignment::End);
            if let Some(s) = struck {
                r = r.push(text(s).size(12).color(Color { a: 0.5, ..Color::WHITE }).shaping(iced::widget::text::Shaping::Basic));
            }
            r = r.push(text(if busy { "Buying...".to_string() } else { label }).size(12).font(theme::BOLD).color(if affordable { Color::WHITE } else { theme::TEXT_MUTED }));
            let b = button(r).padding(0).style(|_, _| button::Style::default());
            if affordable && !busy { b.on_press(on).into() } else { b.into() }
        }
    }
}

enum Avail {
    Owned,
    Offsale,
    SoldOut,
    Expired,
    Open,
}

fn item_avail(item: &Item, owned: bool) -> Avail {
    if owned { Avail::Owned } else if !item.for_sale { Avail::Offsale } else if item.sold_out { Avail::SoldOut } else if item.expired { Avail::Expired } else { Avail::Open }
}

fn num(p: f64) -> String {
    if p.fract() == 0.0 { format!("{}", p as i64) } else { format!("{p}") }
}

pub fn view<'a>(s: &'a State, owned: &'a [String], balance: Option<i64>, images: &'a HashMap<String, image::Handle>, menu_t: f32) -> Element<'a, Message> {
    if let Some(d) = &s.detail {
        return detail(s, d, owned, balance, images);
    }
    let currency = s.data.as_ref().and_then(|d| d.currency.clone()).unwrap_or_else(|| "Leather Coins".into());
    let sub = if s.view == View::Shop { "Bought items land in your Cosmetic Locker straight away" } else { "Grouped items at a discount" };
    let chip = container(text(format!("{} {}", balance.map(|b| b.to_string()).unwrap_or_else(|| "-".into()), currency)).size(11).font(theme::BOLD).color(theme::TEXT_MUTED))
        .padding([3, 9])
        .style(|_| container::Style {
            background: Some(iced::Background::Color(Color { a: 0.05, ..Color::WHITE })),
            border: iced::Border { color: Color { a: 0.07, ..Color::WHITE }, width: 1.0, radius: iced::border::radius(999) },
            ..Default::default()
        });
    let search = container(
        row![icons::search(14.0, Color { a: 0.6, ..Color::WHITE }), text_input("Search capes...", &s.search).on_input(|t| Message::Shop(Msg::Search(t))).size(13).padding(0).width(130).style(theme::bare_input)]
            .spacing(8)
            .align_y(Alignment::Center),
    )
    .padding([8, 12])
    .style(|_| container::Style {
        background: Some(iced::Background::Color(Color { a: 0.4, ..Color::BLACK })),
        border: iced::Border { color: Color { a: 0.12, ..Color::WHITE }, width: 1.0, radius: iced::border::radius(6) },
        ..Default::default()
    });
    let active = s.filter != Filter::All;
    let filter_btn = button(row![icons::sliders(14.0, if active { Color::BLACK } else { Color::WHITE }), text(if active { s.filter.label() } else { "Filter" }).size(13).font(theme::BOLD)].spacing(6).align_y(Alignment::Center))
        .padding([8, 12])
        .style(move |_, _| button::Style {
            background: Some(iced::Background::Color(if active { Color::WHITE } else { Color { a: 0.4, ..Color::BLACK } })),
            text_color: if active { Color::BLACK } else { Color::WHITE },
            border: iced::Border { color: Color { a: 0.12, ..Color::WHITE }, width: 1.0, radius: iced::border::radius(6) },
            ..Default::default()
        })
        .on_press(Message::Shop(Msg::ToggleFilter));
    let head = row![
        column![seg(s.view), text(sub).size(13).color(theme::TEXT_MUTED)].spacing(10).width(Fill),
        row![chip, search, filter_btn].spacing(8).align_y(Alignment::Center),
    ]
    .align_y(Alignment::Start);

    let can_redeem = !s.redeeming && !s.redeem.trim().is_empty();
    let redeem = row![
        text_input("Have a code? Enter it here", &s.redeem).on_input(|t| Message::Shop(Msg::Redeem(t))).size(13).padding([8, 12]).style(theme::lx_input).width(Fill),
        {
            let b = button(text(if s.redeeming { "Redeeming..." } else { "Redeem" }).size(13).font(theme::BOLD))
                .padding([8, 16])
                .style(move |_, _| button::Style {
                    background: Some(iced::Background::Color(if can_redeem { Color::WHITE } else { Color::TRANSPARENT })),
                    text_color: if can_redeem { Color::BLACK } else { theme::TEXT_MUTED },
                    border: iced::Border { color: Color { a: 0.15, ..Color::WHITE }, width: 1.0, radius: iced::border::radius(6) },
                    ..Default::default()
                });
            if can_redeem { b.on_press(Message::Shop(Msg::DoRedeem)) } else { b }
        },
    ]
    .spacing(8);
    let coins = container(
        row![
            column![text("Need more coins?").size(14).font(theme::SEMIBOLD).color(theme::TEXT), text("Buy Leather Coins with real money on our store.").size(13).color(theme::TEXT_MUTED)].spacing(2).width(Fill),
            button(text("Buy Coins").size(13).font(theme::BOLD).color(Color::BLACK)).padding([8, 16]).style(|_, _| button::Style { background: Some(iced::Background::Color(Color::WHITE)), text_color: Color::BLACK, border: iced::border::rounded(6), ..Default::default() }).on_press(Message::Shop(Msg::OpenStore)),
        ]
        .align_y(Alignment::Center),
    )
    .padding([14, 16])
    .width(Fill)
    .style(theme::flat_card(Color { a: 0.3, ..Color::BLACK }));

    let body: Element<'a, Message> = match (&s.data, s.view) {
        (None, _) => container(
            column![icons::package(42.0, Color { a: 0.5, ..theme::TEXT_MUTED }), text("Shop unavailable").size(19).font(theme::BOLD).color(theme::TEXT), text("Couldn’t reach the Leather Network server. Is it running?").color(theme::TEXT_MUTED)].spacing(6).align_x(Alignment::Center),
        )
        .center_x(Fill)
        .padding(32)
        .into(),
        (Some(d), View::Bundles) if d.bundles.is_empty() => container(
            column![icons::package(42.0, Color { a: 0.5, ..theme::TEXT_MUTED }), text("No bundles yet").size(19).font(theme::BOLD).color(theme::TEXT), text("Check back later.").color(theme::TEXT_MUTED)].spacing(6).align_x(Alignment::Center),
        )
        .center_x(Fill)
        .padding(32)
        .into(),
        (Some(d), View::Bundles) => responsive(move |size| {
            let cols = (((size.width + 16.0) / (118.0 + 16.0)).floor() as usize).max(1);
            let w = (size.width - 16.0 * (cols as f32 - 1.0)) / cols as f32;
            let tiles: Vec<Element<'_, Message>> = d.bundles.iter().map(|b| bundle_tile(s, b, owned, balance, images, w)).collect();
            grid(tiles, cols)
        })
        .height(Length::Shrink)
        .into(),
        (Some(d), View::Shop) => {
            let q = s.search.to_lowercase();
            let items: Vec<&Item> = d
                .items
                .iter()
                .filter(|i| q.is_empty() || i.name.to_lowercase().contains(&q))
                .filter(|i| match s.filter {
                    Filter::All => true,
                    Filter::Owned => owned.contains(&i.id),
                    Filter::ForSale => i.for_sale,
                    Filter::Limited => i.flags.iter().any(|f| f == "limited"),
                    Filter::Creator => i.flags.iter().any(|f| f == "creator"),
                    Filter::Free => i.flags.iter().any(|f| f == "free"),
                })
                .collect();
            responsive(move |size| {
                let cols = (((size.width + 16.0) / (118.0 + 16.0)).floor() as usize).max(1);
                let w = (size.width - 16.0 * (cols as f32 - 1.0)) / cols as f32;
                let tiles: Vec<Element<'_, Message>> = items.iter().map(|i| item_tile(s, i, owned, balance, images, w)).collect();
                grid(tiles, cols)
            })
            .height(Length::Shrink)
            .into()
        }
    };

    let mut page = column![head, redeem, coins, body].spacing(18);
    if s.filter_open {
        let menu = container(column(Filter::ALL.iter().map(|f| {
            button(text(f.label()).size(13).wrapping(iced::widget::text::Wrapping::None))
                .width(Fill)
                .padding([8, 12])
                .style(theme::dropdown_item(s.filter == *f))
                .on_press(Message::Shop(Msg::SetFilter(*f)))
                .into()
        })))
        .width(140)
        .style(theme::dropdown)
        .clip(true);
        let backdrop = mouse_area(container(space::horizontal()).width(Fill).height(Fill)).on_press(Message::Shop(Msg::ToggleFilter));
        page = column![stack![
            container(page),
            backdrop,
            container(crate::anim::popup(menu_t, iced::widget::opaque(menu))).width(Fill).align_x(Alignment::End).padding(iced::Padding { top: 58.0, ..Default::default() }),
        ]];
    }
    page.into()
}

fn grid<'a>(tiles: Vec<Element<'a, Message>>, cols: usize) -> Element<'a, Message> {
    let mut g = column![].spacing(16);
    let mut it = tiles.into_iter().peekable();
    while it.peek().is_some() {
        g = g.push(row(it.by_ref().take(cols)).spacing(16));
    }
    g.into()
}

fn item_tile<'a>(s: &'a State, item: &'a Item, owned: &'a [String], balance: Option<i64>, images: &'a HashMap<String, image::Handle>, w: f32) -> Element<'a, Message> {
    let is_owned = owned.contains(&item.id);
    let avail = item_avail(item, is_owned);
    let affordable = item.for_sale && !item.sold_out && !item.expired && item.price.is_some_and(|p| balance.is_some_and(|b| b as f64 >= p));
    let price = item.price.unwrap_or(0.0);
    let label = if affordable { format!("Buy ({})", num(price)) } else { format!("{} (Need coins)", num(price)) };
    let frame_h = w * 1.6;
    let frame = container(art(images, &item.id, w, frame_h))
        .width(Fill)
        .height(frame_h)
        .clip(true)
        .style(move |_| container::Style {
            background: Some(iced::Background::Color(if is_owned { theme::BRAND_SOFT } else { Color { a: 0.03, ..Color::WHITE } })),
            border: iced::Border { color: if is_owned { theme::BRAND_LINE } else { Color { a: 0.07, ..Color::WHITE } }, width: 1.0, radius: iced::border::radius(3) },
            ..Default::default()
        });
    let mut tags = row![].spacing(10).align_y(Alignment::Center);
    tags = tags.push(price_line(&avail, label, affordable, s.buying_item.is_some(), Message::Shop(Msg::BuyItem(item.clone())), None));
    for (flag, name, color) in [("limited", "Limited", Color::from_rgb(0.376, 0.647, 0.98)), ("creator", "Creator", Color::from_rgb(0.918, 0.702, 0.031)), ("free", "Free", Color::from_rgb(0.29, 0.871, 0.502))] {
        if item.flags.iter().any(|f| f == flag) {
            tags = tags.push(text(name).size(10).font(theme::BOLD).color(color));
        }
    }
    let _ = &s.buying_item;
    button(column![text(item.name.as_str()).size(12.5).font(theme::MEDIUM).color(if is_owned { theme::BRAND } else { theme::TEXT }), frame, tags].spacing(9).align_x(Alignment::Center))
        .width(w)
        .padding(0)
        .style(|_, _| button::Style::default())
        .on_press(Message::Shop(Msg::OpenItem(item.clone())))
        .into()
}

fn bundle_tile<'a>(s: &'a State, b: &'a Bundle, owned: &'a [String], balance: Option<i64>, images: &'a HashMap<String, image::Handle>, w: f32) -> Element<'a, Message> {
    let owns_all = b.items.iter().all(|i| owned.contains(i));
    let sale = b.sale_price.unwrap_or(b.price);
    let discount = b.discount_percent.filter(|d| *d > 0.0);
    let affordable = b.for_sale && !b.sold_out && !b.expired && !owns_all && balance.is_some_and(|x| x as f64 >= sale);
    let avail = if owns_all { Avail::Owned } else if !b.for_sale { Avail::Offsale } else if b.sold_out { Avail::SoldOut } else if b.expired { Avail::Expired } else { Avail::Open };
    let label = if affordable { format!("Buy ({})", num(sale)) } else { format!("{} (Need coins)", num(sale)) };
    let thumbs = row(b.items.iter().take(4).map(|id| art(images, id, w * 0.4, w * 0.4))).spacing(4);
    let frame_h = w * 1.6;
    let mut layers: Vec<Element<'a, Message>> = vec![container(thumbs).center(Fill).into()];
    if let (Some(d), false) = (discount, owns_all) {
        layers.push(
            container(container(text(format!("-{}%", num(d))).size(11).font(theme::EXTRA_BOLD).color(Color::WHITE)).padding([4, 8]).style(theme::flat_pill(Color::from_rgb(1.0, 0.3, 0.3))))
                .width(Fill)
                .align_x(Alignment::End)
                .padding(2)
                .into(),
        );
    }
    let frame = container(stack(layers)).width(Fill).height(frame_h).clip(true).style(move |_| container::Style {
        background: Some(iced::Background::Color(if owns_all { theme::BRAND_SOFT } else { Color { a: 0.03, ..Color::WHITE } })),
        border: iced::Border { color: if owns_all { theme::BRAND_LINE } else { Color { a: 0.07, ..Color::WHITE } }, width: 1.0, radius: iced::border::radius(3) },
        ..Default::default()
    });
    button(column![
        text(b.name.as_str()).size(12.5).font(theme::MEDIUM).color(if owns_all { theme::BRAND } else { theme::TEXT }),
        frame,
        price_line(&avail, label, affordable, s.buying_bundle.is_some(), Message::Shop(Msg::BuyBundle(b.clone())), discount.map(|_| num(b.price))),
    ].spacing(9).align_x(Alignment::Center))
    .width(w)
    .padding(0)
    .style(|_, _| button::Style::default())
    .on_press(Message::Shop(Msg::OpenBundle(b.clone())))
    .into()
}

fn action_button<'a>(label: String, enabled: bool, msg: Option<Message>) -> Element<'a, Message> {
    let b = button(text(label).size(13).font(theme::BOLD).color(if enabled { Color::BLACK } else { theme::TEXT_MUTED }))
        .padding([9, 22])
        .style(move |_, _| button::Style {
            background: Some(iced::Background::Color(if enabled { Color::WHITE } else { Color { a: 0.1, ..Color::WHITE } })),
            text_color: if enabled { Color::BLACK } else { theme::TEXT_MUTED },
            border: iced::border::rounded(5),
            ..Default::default()
        });
    match msg {
        Some(m) if enabled => b.on_press(m).into(),
        _ => b.into(),
    }
}

fn detail<'a>(s: &'a State, d: &'a Detail, owned: &'a [String], balance: Option<i64>, images: &'a HashMap<String, image::Handle>) -> Element<'a, Message> {
    let back = |title: &'a str| -> Element<'a, Message> {
        row![
            button(icons::chevron_left(18.0, theme::TEXT_MUTED)).padding(4).style(theme::plain_icon_button).on_press(Message::Shop(Msg::Back)),
            text(title.to_uppercase()).size(12).font(theme::BOLD).color(theme::TEXT_MUTED),
        ]
        .spacing(10)
        .align_y(Alignment::Center)
        .into()
    };
    match d {
        Detail::Item(item) => {
            let is_owned = owned.contains(&item.id);
            let avail = item_avail(item, is_owned);
            let affordable = item.for_sale && !item.sold_out && !item.expired && item.price.is_some_and(|p| balance.is_some_and(|b| b as f64 >= p));
            let price = item.price.unwrap_or(0.0);
            let action: Element<'a, Message> = match avail {
                Avail::Owned => action_button("Owned".into(), true, None),
                Avail::Offsale => muted_label("Offsale", theme::TEXT_MUTED),
                Avail::SoldOut => muted_label("Sold Out", theme::TEXT_MUTED),
                Avail::Expired => muted_label("Expired", theme::TEXT_MUTED),
                Avail::Open => action_button(
                    if s.buying_item.as_deref() == Some(item.id.as_str()) { "Buying...".into() } else if affordable { format!("Buy ({})", num(price)) } else { format!("{} (Need coins)", num(price)) },
                    affordable && s.buying_item.is_none(),
                    Some(Message::Shop(Msg::BuyItem(item.clone()))),
                ),
            };
            let tags: Vec<&str> = [item.flags.iter().any(|f| f == "creator").then_some("Creator"), item.flags.iter().any(|f| f == "limited").then_some("Limited")].into_iter().flatten().collect();
            let mut right = column![art(images, &item.id, 160.0, 256.0)].spacing(8).align_x(Alignment::Center);
            if !tags.is_empty() {
                right = right.push(text(tags.join(", ")).size(11).font(theme::SEMIBOLD).color(theme::TEXT_MUTED));
            }
            let mut actions = row![action].spacing(10).align_y(Alignment::Center);
            if item.flags.iter().any(|f| f == "free") {
                actions = actions.push(text("Free").size(13).font(theme::BOLD).color(Color::from_rgb(0.29, 0.871, 0.502)));
            }
            column![
                back(&item.name),
                row![
                    column![
                        text(item.name.as_str()).size(26).font(theme::EXTRA_BOLD).color(theme::TEXT),
                        text(item.description.clone().unwrap_or_else(|| "No description provided.".into())).size(15).font(theme::BOLD).color(theme::TEXT),
                        space::vertical().height(Fill),
                        actions,
                    ]
                    .spacing(10)
                    .width(Fill)
                    .height(280),
                    right,
                ]
                .spacing(24),
            ]
            .spacing(18)
            .into()
        }
        Detail::Bundle(b) => {
            let owns_all = b.items.iter().all(|i| owned.contains(i));
            let sale = b.sale_price.unwrap_or(b.price);
            let affordable = b.for_sale && !b.sold_out && !b.expired && !owns_all && balance.is_some_and(|x| x as f64 >= sale);
            let action: Element<'a, Message> = if owns_all {
                action_button("Owned".into(), true, None)
            } else if !b.for_sale {
                muted_label("Offsale", theme::TEXT_MUTED)
            } else if b.sold_out {
                muted_label("Sold Out", theme::TEXT_MUTED)
            } else if b.expired {
                muted_label("Expired", theme::TEXT_MUTED)
            } else {
                action_button(
                    if s.buying_bundle.as_deref() == Some(b.id.as_str()) { "Buying...".into() } else if affordable { format!("Buy ({})", num(sale)) } else { format!("{} (Need coins)", num(sale)) },
                    affordable && s.buying_bundle.is_none(),
                    Some(Message::Shop(Msg::BuyBundle(b.clone()))),
                )
            };
            column![
                back(&b.name),
                row![
                    column![
                        text(b.name.as_str()).size(22).font(theme::EXTRA_BOLD).color(theme::TEXT),
                        text(b.description.clone().unwrap_or_else(|| "No description provided.".into())).size(13).font(theme::SEMIBOLD).color(theme::TEXT),
                        space::vertical().height(Fill),
                        action,
                    ]
                    .spacing(8)
                    .width(Fill)
                    .height(240),
                    row(b.items.iter().take(4).map(|id| art(images, id, 120.0, 192.0))).spacing(12),
                ]
                .spacing(24),
            ]
            .spacing(18)
            .into()
        }
    }
}
