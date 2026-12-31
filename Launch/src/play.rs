//! Play tab: background art, instance info, and the launch button with its instance picker.
use crate::{news, theme};
use crate::Message;
use iced::widget::{button, column, container, image, mouse_area, row, space, stack, text};
use iced::{Alignment, Color, Element, Fill, Length};
use leather_core::Instance;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum LaunchState {
    Ready,
    Downloading,
    Launching,
    Playing,
}

const LAUNCH_H: f32 = 58.0;

pub struct View<'a> {
    pub instances: &'a [Instance],
    pub selected: Option<&'a Instance>,
    pub state: LaunchState,
    pub progress: f32,
    pub dropdown_open: bool,
    pub menu_t: f32,
    pub background: Option<&'a image::Handle>,
    pub news: &'a news::Status,
    pub show_news: bool,
}

fn loader_label(loader: &str) -> &str {
    if loader == "leather" {
        "Leather Client"
    } else {
        loader
    }
}

pub fn view<'a>(v: View<'a>) -> Element<'a, Message> {
    let mut popup = None;
    let mut section = column![].spacing(16).align_x(Alignment::End);

    if let Some(inst) = v.selected {
        section = section.push(
            column![
                text(inst.name.clone()).size(18).color(theme::TEXT),
                text(format!("{} • {}", inst.version, loader_label(&inst.mod_loader)))
                    .size(13)
                    .color(theme::TEXT_MUTED),
            ]
            .align_x(Alignment::End),
        );
    }

    let label = match v.state {
        LaunchState::Downloading => format!("INSTALLING {}%", v.progress.round() as u32),
        LaunchState::Launching => "LAUNCHING".to_string(),
        LaunchState::Playing => "RUNNING".to_string(),
        LaunchState::Ready if v.selected.is_none() => "NO INSTANCE".to_string(),
        LaunchState::Ready => "LAUNCH".to_string(),
    };
    let can_launch = v.state == LaunchState::Ready && v.selected.is_some();

    let mut launch = button(text(label).size(20).font(theme::EXTRA_BOLD).center())
        .padding([16, 48])
        .height(LAUNCH_H)
        .style(theme::launch_button(v.state, true));
    if can_launch {
        launch = launch.on_press(Message::Launch);
    }

    let mut launch_row = row![launch].height(Length::Shrink);
    match v.state {
        LaunchState::Playing => {
            launch_row = launch_row.push(
                button(text("■").size(16).center())
                    .padding([0, 18])
                    .height(LAUNCH_H)
                    .style(theme::arrow_button)
                    .on_press(Message::Kill),
            );
        }
        LaunchState::Ready if !v.instances.is_empty() => {
            launch_row = launch_row.push(
                button(
                    container(if v.dropdown_open {
                        crate::icons::chevron_up(22.0, theme::LAUNCH_TEXT)
                    } else {
                        crate::icons::chevron_down(22.0, theme::LAUNCH_TEXT)
                    })
                    .center(Fill),
                )
                    .width(LAUNCH_H)
                    .padding(0)
                    .height(LAUNCH_H)
                    .style(theme::arrow_button)
                    .on_press(Message::ToggleDropdown),
            );
        }
        _ => {}
    }
    if v.dropdown_open && v.state == LaunchState::Ready {
        // `.version-dropdown`: opens ABOVE the launch row, min 260 wide, max 320 tall, scrolls.
        let mut items = column![].spacing(2);
        for inst in v.instances {
            let selected = v.selected.map_or(false, |s| s.id == inst.id);
            let mut line = row![text(inst.name.clone()).size(14)].width(Fill);
            if selected {
                line = line.push(iced::widget::space::horizontal()).push(text("✓").size(14));
            }
            items = items.push(
                button(line)
                    .width(Fill)
                    .padding([12, 14])
                    .style(theme::dropdown_item(selected))
                    .on_press(Message::SelectInstance(inst.id.clone())),
            );
        }
        let menu = column![
            text("SELECT INSTANCE").size(11).font(theme::BOLD).color(Color { a: 0.4, ..Color::WHITE }),
            crate::smooth_scroll::smooth(
                iced::widget::scrollable(container(items).padding(iced::Padding { right: 10.0, ..Default::default() }))
                    .direction(iced::widget::scrollable::Direction::Vertical(iced::widget::scrollable::Scrollbar::new().width(6).scroller_width(4).margin(0)))
                    .style(theme::scroll)
                    .height(Length::Shrink),
            ),
        ]
        .spacing(6);
        popup = Some(crate::anim::popup(
            v.menu_t,
            iced::widget::opaque(container(menu).width(260).max_height(320).padding(8).style(theme::dropdown)),
        ));
    }
    section = section.push(launch_row);

    let foreground = container(section)
        .width(Fill)
        .height(Fill)
        .padding(40)
        .align_x(Alignment::End)
        .align_y(Alignment::End);

    // The picker floats above the launch row instead of pushing the layout up.
    let overlay = popup.map(|menu| {
        container(menu)
            .width(Fill)
            .height(Fill)
            .padding(iced::Padding { right: 40.0, bottom: 40.0 + LAUNCH_H + 8.0, ..Default::default() })
            .align_x(Alignment::End)
            .align_y(Alignment::End)
    });
    let mut layers = stack![];
    if let Some(handle) = v.background {
        layers = layers.push(crate::cover::cover(handle.clone()));
    }
    if v.show_news {
        layers = layers.push(
            container(news::recent(v.news))
                .width(Fill)
                .height(Fill)
                .padding(iced::Padding { left: 32.0, bottom: 32.0, ..Default::default() })
                .align_x(Alignment::Start)
                .align_y(Alignment::End),
        );
    }
    layers = layers.push(foreground);
    if let Some(o) = overlay {
        layers = layers.push(
            mouse_area(container(space::horizontal()).width(Fill).height(Fill)).on_press(Message::ToggleDropdown),
        );
        layers = layers.push(o);
    }
    layers.into()
}
