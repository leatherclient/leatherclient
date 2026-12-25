//! Window chrome: the 48px title bar (logo, account chip, window controls) and the sidebar.
use crate::{icons, theme, Message, Tab};
use iced::widget::{button, column, container, image, mouse_area, row, space, text};
use iced::{Alignment, Color, Element, Fill, Length};

pub struct TitleBar<'a> {
    pub window: iced::window::Id,
    pub account_chip: bool,
    pub username: Option<&'a str>,
    pub avatar: Option<&'a image::Handle>,
    pub badge: Option<&'static str>,
    pub logo: &'a image::Handle,
    pub can_change_skin: bool,
    pub can_open_accounts: bool,
}

pub fn titlebar<'a>(t: TitleBar<'a>) -> Element<'a, Message> {
    let mut left = row![image(t.logo.clone()).width(207).height(24)].align_y(Alignment::Center);
    if let Some(badge) = t.badge {
        left = left.push(space::horizontal().width(9)).push(text(badge).size(16).font(theme::EXTRA_BOLD).color(theme::TEXT));
    }

    let avatar: Element<'a, Message> = match t.avatar {
        Some(h) => image(h.clone()).width(22).height(22).into(),
        None => container(icons::user(16.0, theme::TEXT))
            .width(22)
            .height(22)
            .center(22)
            .style(theme::avatar_placeholder)
            .into(),
    };
    let id = t.window;
    let mut chip = button(
        row![avatar, text(t.username.unwrap_or("No Account")).size(13).font(theme::BOLD)]
            .spacing(10)
            .align_y(Alignment::Center),
    )
    .padding([6, 12])
    .style(theme::profile_chip);
    if t.can_open_accounts {
        chip = chip.on_press(Message::OpenAccounts);
    }

    let mut skin = button(icons::shirt(18.0, if t.can_change_skin { theme::TEXT } else { theme::TEXT_MUTED }))
        .padding([8, 8])
        .style(theme::profile_chip);
    if t.can_change_skin {
        skin = skin.on_press(Message::Skin(crate::skin::Msg::Open));
    }

    let controls = window_controls(id);

    let bar = container(
        {
            let mut r = row![left, space::horizontal()].align_y(Alignment::Center);
            if t.account_chip {
                r = r.push(chip).push(space::horizontal().width(8)).push(skin).push(space::horizontal().width(24));
            }
            r.push(controls)
        },
    )
    .height(48)
    .width(Fill)
    .padding([0, 16])
    .align_y(Alignment::Center)
    .style(theme::titlebar);

    mouse_area(bar).on_press(Message::DragWindow(id)).into()
}

pub fn window_controls<'a>(id: iced::window::Id) -> Element<'a, Message> {
    row![
        win_button(icons::minus(16.0, theme::TEXT_MUTED), false, Message::Minimize(id)),
        win_button(icons::square(14.0, theme::TEXT_MUTED), false, Message::ToggleMaximize(id)),
        win_button(icons::x(16.0, theme::TEXT_MUTED), true, Message::Close(id)),
    ]
    .spacing(8)
    .into()
}

fn win_button<'a>(icon: iced::widget::svg::Svg<'a>, close: bool, msg: Message) -> Element<'a, Message> {
    button(container(icon).center(28))
        .width(28)
        .height(28)
        .padding(0)
        .style(theme::win_button(close))
        .on_press(msg)
        .into()
}

fn icon_for(tab: Tab, color: Color) -> iced::widget::svg::Svg<'static> {
    match tab {
        Tab::Play => icons::play(24.0, color),
        Tab::Instances => icons::layers(24.0, color),
        Tab::Mods => icons::compass(24.0, color),
        Tab::Screenshots => icons::camera(24.0, color),
        Tab::GameConfig => icons::sliders(24.0, color),
        Tab::Network => icons::users(24.0, color),
        Tab::News => icons::newspaper(24.0, color),
        Tab::Beta => icons::flask(24.0, color),
        Tab::Dev => icons::code(24.0, color),
        Tab::Settings => icons::settings(24.0, color),
    }
}

fn nav_button<'a>(active_tab: Tab, tab: Tab) -> Element<'a, Message> {
    let active = active_tab == tab;
    // Icon and label share the button colour, which changes on hover, so build one per state.
    let color = if active { theme::TEXT } else { theme::TEXT_MUTED };
    let pad_y = theme::dense(12.0, 8.0);
    // Compact sidebar: icons only, centred.
    let content: Element<'a, Message> = if theme::compact_sidebar() {
        container(icon_for(tab, color)).center_x(Fill).into()
    } else {
        row![icon_for(tab, color), text(tab.label()).size(16).font(theme::MEDIUM).wrapping(iced::widget::text::Wrapping::None)]
            .spacing(16)
            .align_y(Alignment::Center)
            .into()
    };
    button(content)
    .width(Fill)
    .padding(iced::Padding { top: pad_y, bottom: pad_y, left: 16.0, right: 16.0 })
    .style(theme::nav_item(active))
    .on_press(Message::TabSelected(tab))
    .into()
}

pub fn sidebar<'a>(active: Tab, dev: bool, beta: bool, mods: bool) -> Element<'a, Message> {
    let mut nav = column![].spacing(theme::dense(8.0, 4.0));
    for tab in Tab::MAIN {
        if tab == Tab::Mods && !mods {
            continue;
        }
        nav = nav.push(nav_button(active, tab));
    }
    if beta {
        nav = nav.push(nav_button(active, Tab::Beta));
    }
    if dev {
        nav = nav.push(nav_button(active, Tab::Dev));
    }
    container(column![nav, space::vertical(), nav_button(active, Tab::Settings)])
        .width(Length::Fixed(if theme::compact_sidebar() { theme::SIDEBAR_COMPACT_W } else { theme::SIDEBAR_W }))
        .height(Fill)
        .padding([24, 12])
        .style(theme::sidebar)
        .into()
}
