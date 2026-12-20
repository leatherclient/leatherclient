//! Instances tab: searchable, sortable list of instance cards with hover actions.
use crate::{icons, smooth_scroll, theme, Message};
use iced::widget::{button, column, container, mouse_area, pick_list, row, scrollable, space, stack, text, text_input};
use iced::{Alignment, Color, Element, Fill, Length};
use leather_core::Instance;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub enum Sort {
    #[default]
    Played,
    Name,
    Version,
}

impl Sort {
    pub const ALL: [Sort; 3] = [Sort::Played, Sort::Name, Sort::Version];
}

impl std::fmt::Display for Sort {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.write_str(match self {
            Sort::Played => "Recently played",
            Sort::Name => "Name (A–Z)",
            Sort::Version => "Version",
        })
    }
}

pub struct View<'a> {
    pub instances: &'a [Instance],
    pub selected: Option<&'a str>,
    pub hovered: Option<&'a str>,
    pub search: &'a str,
    pub sort: Sort,
    pub renaming: Option<(&'a str, &'a str)>,
}

fn loader_label(loader: &str) -> String {
    match loader {
        "leather" => "Leather Client".to_string(),
        "none" | "" => "Vanilla".to_string(),
        other => {
            let mut c = other.chars();
            c.next().map(|f| f.to_uppercase().collect::<String>() + c.as_str()).unwrap_or_default()
        }
    }
}

pub(crate) fn time_ago(iso: Option<&str>, now: chrono::DateTime<chrono::Utc>) -> String {
    let Some(then) = iso.and_then(|s| chrono::DateTime::parse_from_rfc3339(s).ok()) else {
        return "Never played".to_string();
    };
    let mins = (now - then.with_timezone(&chrono::Utc)).num_minutes();
    if mins < 1 {
        "Playing now".to_string()
    } else if mins < 60 {
        format!("{mins}m ago")
    } else if mins < 1440 {
        format!("{}h ago", mins / 60)
    } else {
        let days = mins / 1440;
        if days == 1 { "Yesterday".to_string() } else { format!("{days}d ago") }
    }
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

fn cmp_version(a: &str, b: &str) -> std::cmp::Ordering {
    let mut ai = a.split('.').map(|p| p.parse::<u64>().unwrap_or(0));
    let mut bi = b.split('.').map(|p| p.parse::<u64>().unwrap_or(0));
    loop {
        match (ai.next(), bi.next()) {
            (Some(x), Some(y)) => match x.cmp(&y) {
                std::cmp::Ordering::Equal => continue,
                ord => return ord,
            },
            (Some(x), None) => return if x == 0 { std::cmp::Ordering::Equal } else { std::cmp::Ordering::Greater },
            (None, Some(y)) => return if y == 0 { std::cmp::Ordering::Equal } else { std::cmp::Ordering::Less },
            (None, None) => return std::cmp::Ordering::Equal,
        }
    }
}

pub fn view<'a>(v: View<'a>) -> Element<'a, Message> {
    let count = v.instances.len();
    let selected_name = v
        .selected
        .and_then(|id| v.instances.iter().find(|i| i.id == id))
        .map(|i| i.name.as_str());
    let sub = if count == 0 {
        "No instances yet".to_string()
    } else {
        format!(
            "{count} instance{}{}",
            if count == 1 { "" } else { "s" },
            selected_name.map(|n| format!(" · {n} selected")).unwrap_or_default()
        )
    };

    let title = column![
        text("Instances").size(30).font(theme::BOLD).color(theme::TEXT),
        text(sub).size(13).color(theme::TEXT_MUTED),
    ]
    .spacing(4);

    let new_button = button(
        row![icons::plus(17.0, Color::from_rgb(0.102, 0.071, 0.024)), text("New Instance").size(14).font(theme::BOLD).wrapping(iced::widget::text::Wrapping::None)]
            .spacing(7)
            .align_y(Alignment::Center),
    )
    .padding([9, 15])
    .style(theme::lx_button(true))
    .on_press(Message::OpenNewInstance);

    let mut toolbar = row![].spacing(14).align_y(Alignment::Center).width(Length::Shrink);
    if count > 0 {
        let search = stack![
            text_input("Search instances...", v.search)
                .on_input(Message::SearchChanged)
                .size(14)
                .padding(iced::Padding { top: 9.0, right: 13.0, bottom: 9.0, left: 34.0 })
                .width(200)
                .style(theme::lx_input),
            container(icons::search(15.0, theme::TEXT_MUTED)).padding([0, 11]).height(Fill).align_y(Alignment::Center),
        ];
        toolbar = toolbar
            .push(search)
            .push(
                pick_list(Sort::ALL, Some(v.sort), Message::SortChanged)
                    .padding([9, 13])
                    .text_size(14)
                    .style(theme::pick_list)
                    .menu_style(theme::pick_menu),
            );
    }
    toolbar = toolbar.push(new_button);
    let toolbar = toolbar.wrap().vertical_spacing(10).align_x(Alignment::End);

    let head = row![title, space::horizontal(), toolbar].spacing(24).align_y(Alignment::End);

    let q = v.search.trim();
    let mut shown: Vec<&Instance> = v
        .instances
        .iter()
        .filter(|i| {
            q.is_empty()
                || contains_icase(&i.name, q)
                || contains_icase(&i.version, q)
                || contains_icase(&i.mod_loader, q)
        })
        .collect();
    match v.sort {
        Sort::Name => shown.sort_by(|a, b| cmp_icase(&a.name, &b.name)),
        Sort::Version => shown.sort_by(|a, b| cmp_version(&b.version, &a.version)),
        Sort::Played => shown.sort_by(|a, b| b.last_played.cmp(&a.last_played)),
    }

    let now = chrono::Utc::now();
    let body: Element<'a, Message> = if count == 0 {
        empty(
            icons::package(54.0, Color { a: 0.5, ..theme::TEXT_MUTED }),
            "No instances yet",
            "Create one from scratch, or grab a ready-made 1.21.1 vanilla install to get going.",
        )
    } else if shown.is_empty() {
        empty(
            icons::search(44.0, Color { a: 0.5, ..theme::TEXT_MUTED }),
            "No matches",
            "Nothing matches your search.",
        )
    } else {
        let cards = column(shown.into_iter().map(|i| card(i, v.selected == Some(i.id.as_str()), v.hovered == Some(i.id.as_str()), v.renaming.filter(|(id, _)| *id == i.id.as_str()).map(|(_, t)| t), now))).spacing(theme::dense(10.0, 6.0));
        smooth_scroll::smooth(
            scrollable(container(cards).padding(iced::Padding { right: 14.0, ..Default::default() }))
                .direction(scrollable::Direction::Vertical(scrollable::Scrollbar::new().width(8).scroller_width(6).margin(0)))
                .style(theme::scroll)
                .width(Fill)
                .height(Fill),
        )
    };

    container(column![head, space::vertical().height(28), body].height(Fill))
        .padding([32, 40])
        .width(Fill)
        .height(Fill)
        .into()
}

fn empty<'a>(icon: iced::widget::svg::Svg<'a>, title: &'a str, blurb: &'a str) -> Element<'a, Message> {
    container(
        column![
            icon,
            text(title).size(19).font(theme::BOLD).color(theme::TEXT),
            text(blurb).size(14).color(theme::TEXT_MUTED).align_x(Alignment::Center),
        ]
        .spacing(6)
        .align_x(Alignment::Center)
        .max_width(420),
    )
    .center(Fill)
    .into()
}

fn act<'a>(icon: iced::widget::svg::Svg<'a>, msg: Message, danger: bool) -> iced::widget::Button<'a, Message> {
    button(container(icon).center(32)).width(32).height(32).padding(0).style(theme::inst_act(danger)).on_press(msg)
}

fn name_line<'a>(inst: &'a Instance, renaming: Option<&'a str>) -> Element<'a, Message> {
    match renaming {
        Some(t) => text_input("", t)
            .on_input(Message::RenameText)
            .on_submit(Message::RenameSubmit(inst.id.clone()))
            .size(15)
            .padding([4, 8])
            .style(theme::lx_input)
            .into(),
        None => mouse_area(text(inst.name.clone()).size(15.5).font(theme::BOLD).color(theme::TEXT))
            .on_double_click(Message::RenameInstance(inst.id.clone()))
            .into(),
    }
}

fn card<'a>(inst: &'a Instance, selected: bool, hovered: bool, renaming: Option<&'a str>, now: chrono::DateTime<chrono::Utc>) -> Element<'a, Message> {
    let badge_color = if selected { theme::brand() } else { theme::TEXT };
    let badge = container(if inst.mod_loader == "leather" {
        icons::package(22.0, badge_color)
    } else {
        icons::layers(22.0, badge_color)
    })
    .center(46)
    .style(theme::inst_badge(selected));

    let loader_color = if inst.mod_loader == "leather" { theme::brand() } else { theme::TEXT_MUTED };
    let dot = || text("•").size(11).color(Color { a: 0.5, ..theme::TEXT_MUTED });
    let info = column![
        name_line(inst, renaming),
        row![
            text(inst.version.as_str()).size(12).color(theme::TEXT_MUTED),
            dot(),
            text(loader_label(&inst.mod_loader)).size(12).color(loader_color),
            dot(),
            text(time_ago(inst.last_played.as_deref(), now)).size(11.5).color(theme::TEXT_MUTED),
        ]
        .spacing(8)
        .align_y(Alignment::Center),
    ]
    .spacing(5)
    .width(Fill);

    let id = inst.id.clone();
    let actions: Element<'a, Message> = if selected || hovered {
        row![
            act(icons::play(15.0, theme::TEXT_MUTED), Message::ManageAndLaunch(id.clone()), false),
            act(icons::folder(15.0, theme::TEXT_MUTED), Message::OpenInstanceFolder(id.clone()), false),
            act(icons::terminal(15.0, theme::TEXT_MUTED), Message::ManageInstance(id.clone()), false),
            act(icons::trash(15.0, theme::TEXT_MUTED), Message::DeleteInstance(id.clone()), true),
        ]
        .spacing(6)
        .into()
    } else {
        space::horizontal().width(Length::Shrink).into()
    };

    let content = container(row![badge, info, actions].spacing(16).align_y(Alignment::Center))
        .padding(if theme::compact() { [9, 14] } else { [14, 18] })
        .width(Fill)
        .style(theme::inst_card(selected, hovered));

    mouse_area(content)
        .on_press(Message::SelectInstance(inst.id.clone()))
        .on_double_click(Message::OpenPlayTab(inst.id.clone()))
        .on_enter(Message::HoverInstance(Some(inst.id.clone())))
        .on_exit(Message::HoverInstance(None))
        .into()
}
