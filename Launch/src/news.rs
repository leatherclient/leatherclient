//! News tab: fetches `/api/news` and renders the editor's markdown subset
//! (#/##/### headers, **bold**, *italic*, [text](url), blank-line paragraphs).
use crate::{icons, theme, Message};
use iced::font::{Style as FontStyle, Weight};
use iced::widget::text::Span;
use iced::widget::{button, column, container, row, rich_text, scrollable, space, span, text};
use iced::{Alignment, Element, Fill, Font};
use serde::Deserialize;

#[derive(Debug, Clone, Deserialize)]
pub struct NewsItem {
    pub id: serde_json::Value,
    pub title: String,
    pub date: String,
    pub body: String,
}

#[derive(Debug, Clone, Default)]
pub enum Status {
    #[default]
    Idle,
    Loading,
    Loaded(Vec<NewsItem>),
    Failed(String),
}

pub async fn fetch() -> Result<Vec<NewsItem>, String> {
    let res = reqwest::get(format!("{}/api/news", leather_core::api_base())).await.map_err(|e| e.to_string())?;
    if !res.status().is_success() {
        return Err(format!("HTTP {}", res.status().as_u16()));
    }
    res.json::<Vec<NewsItem>>().await.map_err(|e| e.to_string())
}

/// Splits one line of markdown into styled spans.
fn inline<'a>(src: &'a str, base_size: f32, bold_all: bool) -> Vec<Span<'a, String>> {
    let mut spans = Vec::new();
    let mut rest = src;
    let font = |bold: bool, italic: bool| Font {
        weight: if bold || bold_all { Weight::Bold } else { Weight::Normal },
        style: if italic { FontStyle::Italic } else { FontStyle::Normal },
        ..theme::REGULAR
    };
    while !rest.is_empty() {
        let next = rest.find(['*', '[']).unwrap_or(rest.len());
        if next > 0 {
            spans.push(span(&rest[..next]).size(base_size).font(font(false, false)).color(theme::TEXT_MUTED));
            rest = &rest[next..];
            continue;
        }
        if let Some(body) = rest.strip_prefix("**") {
            if let Some(end) = body.find("**") {
                spans.push(span(&body[..end]).size(base_size).font(font(true, false)).color(theme::TEXT_MUTED));
                rest = &body[end + 2..];
                continue;
            }
        }
        if let Some(body) = rest.strip_prefix('*') {
            if let Some(end) = body.find('*') {
                spans.push(span(&body[..end]).size(base_size).font(font(false, true)).color(theme::TEXT_MUTED));
                rest = &body[end + 1..];
                continue;
            }
        }
        if let Some(body) = rest.strip_prefix('[') {
            if let Some(mid) = body.find("](") {
                if let Some(end) = body[mid + 2..].find(')') {
                    let label = &body[..mid];
                    let url = body[mid + 2..mid + 2 + end].to_string();
                    spans.push(span(label).size(base_size).font(font(false, false)).color(theme::BRAND).underline(true).link(url));
                    rest = &body[mid + 2 + end + 1..];
                    continue;
                }
            }
        }
        // Not valid markup: emit the character literally.
        let ch = rest.chars().next().map_or(1, |c| c.len_utf8());
        spans.push(span(&rest[..ch]).size(base_size).font(font(false, false)).color(theme::TEXT_MUTED));
        rest = &rest[ch..];
    }
    spans
}

fn body<'a>(src: &'a str) -> Element<'a, Message> {
    let mut blocks = column![].spacing(10);
    for block in src.split("\n\n").map(str::trim).filter(|b| !b.is_empty()) {
        let hashes = block.chars().take_while(|c| *c == '#').count();
        let element: Element<'a, Message> = if (1..=3).contains(&hashes) && block[hashes..].starts_with(' ') {
            let size = match hashes { 1 => 18.72, 2 => 16.0, _ => 13.28 };
            rich_text(inline(block[hashes..].trim(), size, true)).on_link_click(Message::OpenUrl).into()
        } else {
            rich_text(inline(block, 16.0, false)).on_link_click(Message::OpenUrl).into()
        };
        blocks = blocks.push(element);
    }
    blocks.into()
}

fn card<'a>(item: &'a NewsItem) -> Element<'a, Message> {
    container(
        column![
            text(item.date.as_str()).size(12).color(theme::TEXT_MUTED),
            text(item.title.as_str()).size(18).font(theme::BOLD).color(theme::TEXT),
            body(&item.body),
        ]
        .spacing(6),
    )
    .padding(20)
    .width(Fill)
    .style(theme::panel)
    .into()
}

fn strip_links(src: &str) -> String {
    let mut out = String::new();
    let mut rest = src;
    while let Some(start) = rest.find('[') {
        out.push_str(&rest[..start]);
        let after = &rest[start + 1..];
        if let Some(mid) = after.find("](") {
            if let Some(end) = after[mid + 2..].find(')') {
                out.push_str(&after[..mid]);
                rest = &after[mid + 2 + end + 1..];
                continue;
            }
        }
        out.push('[');
        rest = after;
    }
    out.push_str(rest);
    out
}

// shortcut: home cards show a plain-text excerpt instead of the full markdown body; render full markdown or send users to the News tab if richer previews are needed.
fn excerpt(src: &str, max: usize) -> String {
    let plain = strip_links(src).replace("**", "").replace(['*', '#'], "");
    let joined = plain.split_whitespace().filter(|w| *w != "-").collect::<Vec<_>>().join(" ");
    let mut out: String = joined.chars().take(max).collect();
    if joined.chars().count() > max {
        out = out.trim_end().to_string();
        out.push('…');
    }
    out
}

fn recent_card<'a>(item: &'a NewsItem) -> Element<'a, Message> {
    button(
        column![
            text(item.date.as_str()).size(11).color(theme::TEXT_MUTED),
            text(item.title.as_str()).size(17).font(theme::BOLD).color(theme::TEXT),
            text(excerpt(&item.body, 190)).size(12).color(theme::TEXT_MUTED),
        ]
        .spacing(7),
    )
    .padding(18)
    .width(iced::Length::Fixed(380.0))
    .style(theme::content_card(false))
    .on_press(Message::TabSelected(crate::Tab::News))
    .into()
}

/// The two newest news cards stacked for the home screen.
pub fn recent<'a>(status: &'a Status) -> Element<'a, Message> {
    match status {
        Status::Failed(e) => text(e.as_str()).size(12).color(theme::TEXT_MUTED).into(),
        Status::Loaded(items) if items.is_empty() => text("No news yet.").size(12).color(theme::TEXT_MUTED).into(),
        Status::Loaded(items) => column(items.iter().take(2).map(recent_card)).spacing(10).into(),
        Status::Idle | Status::Loading => text("Loading news...").size(12).color(theme::TEXT_MUTED).into(),
    }
}

pub fn view<'a>(status: &'a Status) -> Element<'a, Message> {
    let head = row![
        column![
            text("News").size(30).font(theme::BOLD).color(theme::TEXT),
            text("Launcher and client updates").size(13).color(theme::TEXT_MUTED),
        ]
        .spacing(4),
        space::horizontal(),
        button(
            row![icons::refresh(16.0, theme::TEXT), text("Refresh").size(14).font(theme::BOLD)]
                .spacing(7)
                .align_y(Alignment::Center)
        )
        .padding([9, 15])
        .style(theme::lx_button_ghost)
        .on_press(Message::RefreshNews),
    ]
    .align_y(Alignment::End);

    let content: Element<'a, Message> = match status {
        Status::Failed(e) => text(e.as_str()).color(theme::TEXT_MUTED).into(),
        Status::Loaded(items) if items.is_empty() => text("No news yet.").color(theme::TEXT_MUTED).into(),
        Status::Loaded(items) => {
            let cards = column(items.iter().map(card)).spacing(12);
            crate::smooth_scroll::smooth(
                scrollable(container(cards).padding(iced::Padding { right: 14.0, ..Default::default() }))
                    .direction(scrollable::Direction::Vertical(scrollable::Scrollbar::new().width(8).scroller_width(6).margin(0)))
                    .style(theme::scroll)
                    .height(Fill),
            )
        }
        Status::Idle | Status::Loading => text("Loading news...").color(theme::TEXT_MUTED).into(),
    };

    container(column![head, space::vertical().height(28), content].height(Fill))
        .padding([32, 40])
        .width(Fill)
        .height(Fill)
        .into()
}

#[cfg(test)]
mod tests {
    use super::excerpt;

    #[test]
    fn excerpt_strips_markdown_and_truncates() {
        assert_eq!(excerpt("**Hi** - there", 50), "Hi there");
        assert_eq!(excerpt("abcdef", 4), "abcd…");
        assert_eq!(excerpt("Read [notes](https://example.com/long/path) now", 50), "Read notes now");
        assert_eq!(excerpt("Read [notes](https://example.com/long/path)", 10), "Read notes");
    }
}
