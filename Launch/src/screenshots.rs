//! Screenshots tab: captures from every instance, grouped by day, with an instance filter, sort order,
//! search, and a lightbox viewer (next / previous, open, show in folder, copy, delete).
use crate::{icons, smooth_scroll, theme, Message};
use iced::widget::{button, column, container, image, pick_list, responsive, row, scrollable, space, stack, text, text_input};
use iced::{Alignment, Color, ContentFit, Element, Fill, Length};
use leather_core::{Instance, ScreenshotInfo};
use std::path::{Path, PathBuf};

/// Initial number of screenshot cards rendered in the grid; "Show more" reveals additional pages.
const PAGE_STEP: usize = 120;

/// Precomputed per-screenshot metadata and cached image handles so `view()` never re-parses
/// timestamps, re-allocates lowercase names, or rebuilds `image::Handle`s on every frame.
#[derive(Debug, Clone)]
pub struct CachedShot {
    pub info: ScreenshotInfo,
    pub lower_name: String,
    pub source_id: String,
    pub taken_ts: i64,
    pub day_label: String,
    pub caption_time: String,
    pub lightbox_time: String,
    pub thumb_handle: image::Handle,
    pub full_handle: image::Handle,
}

#[derive(Debug, Clone)]
pub struct State {
    pub images: Vec<ScreenshotInfo>,
    pub cached: Vec<CachedShot>,
    /// Indices into `cached` matching the current filter/query, already sorted.
    pub visible_indices: Vec<usize>,
    /// `(day_label, indices_into_cached)` pre-grouped in display order.
    pub day_groups: Vec<(String, Vec<usize>)>,
    /// `(source_id, count)` across all `images`, for the instance filter pick_list.
    pub source_counts: Vec<(String, usize)>,
    pub page_limit: usize,
    pub loading: bool,
    pub error: String,
    pub query: String,
    /// None = all; Some("") = the launcher's own folder; Some(id) = that instance.
    pub source: Option<String>,
    pub oldest_first: bool,
    /// Path of the screenshot open in the lightbox.
    pub viewer: Option<String>,
    pub notice: Option<String>,
    /// Entrance progress for the inline notice.
    pub notice_anim: crate::anim::Ease,
}

impl Default for State {
    fn default() -> Self {
        Self {
            images: Vec::new(),
            cached: Vec::new(),
            visible_indices: Vec::new(),
            day_groups: Vec::new(),
            source_counts: Vec::new(),
            page_limit: PAGE_STEP,
            loading: false,
            error: String::new(),
            query: String::new(),
            source: None,
            oldest_first: false,
            viewer: None,
            notice: None,
            notice_anim: Default::default(),
        }
    }
}

impl State {
    /// Replaces `images` only if the list actually changed, rebuilding all cached metadata once.
    /// Returns `true` if the list changed.
    pub fn set_images(&mut self, images: Vec<ScreenshotInfo>) -> bool {
        let same = self.images.len() == images.len()
            && self
                .images
                .iter()
                .zip(images.iter())
                .all(|(a, b)| a.path == b.path && a.created == b.created && a.thumbnail == b.thumbnail);
        if same && self.cached.len() == self.images.len() {
            return false;
        }
        self.images = images;
        self.rebuild_all();
        true
    }

    /// Rebuilds per-image cached metadata (timestamps, labels, handles, source counts) and filter groups.
    pub fn rebuild_all(&mut self) {
        let today = chrono::Local::now().date_naive();
        let mut sources: Vec<(String, usize)> = Vec::new();
        self.cached = self
            .images
            .iter()
            .map(|img| {
                let dt = taken_at(img);
                let src_id = source_of(&img.path).to_string();
                match sources.iter_mut().find(|(id, _)| *id == src_id) {
                    Some((_, n)) => *n += 1,
                    None => sources.push((src_id.clone(), 1)),
                }
                let thumb_path = if img.thumbnail.is_empty() { &img.path } else { &img.thumbnail };
                CachedShot {
                    info: img.clone(),
                    lower_name: img.name.to_lowercase(),
                    source_id: src_id,
                    taken_ts: dt.timestamp(),
                    day_label: day_label_for(dt, today),
                    caption_time: dt.format("%b %-d, %-I:%M %p").to_string(),
                    lightbox_time: dt.format("%A, %B %-d %Y at %-I:%M %p").to_string(),
                    thumb_handle: image::Handle::from_path(thumb_path),
                    full_handle: image::Handle::from_path(&img.path),
                }
            })
            .collect();
        self.source_counts = sources;
        self.rebuild_filter();
    }

    /// Re-filters, re-sorts, and re-groups `cached` into `visible_indices` and `day_groups`.
    pub fn rebuild_filter(&mut self) {
        let q = self.query.to_lowercase();
        let mut idx: Vec<usize> = self
            .cached
            .iter()
            .enumerate()
            .filter(|(_, c)| self.source.as_deref().is_none_or(|src| c.source_id == src))
            .filter(|(_, c)| q.is_empty() || c.lower_name.contains(&q))
            .map(|(i, _)| i)
            .collect();
        idx.sort_by_key(|&i| self.cached[i].taken_ts);
        if !self.oldest_first {
            idx.reverse();
        }
        let mut days: Vec<(String, Vec<usize>)> = Vec::new();
        for &i in &idx {
            let label = &self.cached[i].day_label;
            match days.last_mut() {
                Some((l, v)) if l == label => v.push(i),
                _ => days.push((label.clone(), vec![i])),
            }
        }
        self.visible_indices = idx;
        self.day_groups = days;
        self.page_limit = PAGE_STEP;
    }

    pub fn remove_by_path(&mut self, path: &str) {
        self.images.retain(|x| x.path != path);
        self.rebuild_all();
    }

    pub fn show_more(&mut self) {
        self.page_limit = self.page_limit.saturating_add(PAGE_STEP);
    }
}

#[derive(Debug, Clone)]
pub enum Msg {
    Source(Source),
    Oldest(bool),
    ShowMore,
    View(String),
    Close,
    Step(i32),
    OpenFile(String),
    OpenFolder(String),
    Copy(String),
    Copied(Result<(), String>),
    AskDelete(String),
    Delete(String),
    DismissNotice,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Source {
    pub id: Option<String>,
    pub label: String,
}

impl std::fmt::Display for Source {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.write_str(&self.label)
    }
}

fn m(msg: Msg) -> Message {
    Message::Shots(msg)
}

/// The instance a screenshot came from: `.../instances/<id>/screenshots/<file>`, or "" for the
/// launcher's own folder.
pub fn source_of(path: &str) -> &str {
    let p = Path::new(path);
    let mut parts = p.iter().rev().skip(1);
    if parts.next().map(|s| s == "screenshots") != Some(true) {
        return "";
    }
    match (parts.next(), parts.next()) {
        (Some(id), Some(dir)) if dir == "instances" => id.to_str().unwrap_or(""),
        _ => "",
    }
}

fn source_name<'a>(id: &'a str, instances: &'a [Instance]) -> &'a str {
    if id.is_empty() {
        return "Launcher";
    }
    instances.iter().find(|i| i.id == id).map(|i| i.name.as_str()).unwrap_or(id)
}

/// Minecraft filenames keep the capture time even when files are copied between machines.
pub fn taken_at(img: &ScreenshotInfo) -> chrono::DateTime<chrono::Local> {
    use chrono::{Local, NaiveDateTime, TimeZone};
    let stamp = img.name.get(..19).and_then(|s| NaiveDateTime::parse_from_str(s, "%Y-%m-%d_%H.%M.%S").ok());
    stamp
        .and_then(|n| Local.from_local_datetime(&n).single())
        .unwrap_or_else(|| Local.timestamp_opt(img.created as i64, 0).single().unwrap_or_else(Local::now))
}

/// The screenshots the grid shows, in order; the lightbox steps through the same list.
pub fn visible(s: &State) -> Vec<&ScreenshotInfo> {
    s.visible_indices.iter().filter_map(|&i| s.cached.get(i).map(|c| &c.info)).collect()
}

/// A path is only acted on if it is an image directly inside one of the gallery folders.
pub fn gallery_path(launcher_dir: &Path, path: &str) -> Result<PathBuf, String> {
    let image = PathBuf::from(path).canonicalize().map_err(|e| e.to_string())?;
    let dirs = leather_core::screenshot_directories(launcher_dir)?;
    if image.is_file() && leather_core::is_screenshot(&image) && dirs.iter().any(|d| image.parent() == Some(d.as_path())) {
        Ok(image)
    } else {
        Err("Only gallery screenshots can be used here".into())
    }
}

/// Puts the image itself (not its path) on the clipboard using the platform's own tool.
pub fn copy_image(path: &Path) -> Result<(), String> {
    use std::process::{Command, Stdio};
    let p = path.to_string_lossy().to_string();
    let mime = if p.to_lowercase().ends_with(".png") { "image/png" } else { "image/jpeg" };
    let run = |cmd: &mut Command| -> Result<bool, String> {
        match cmd.stdin(Stdio::piped()).stdout(Stdio::null()).stderr(Stdio::null()).spawn() {
            Ok(mut child) => {
                if let Some(mut stdin) = child.stdin.take() {
                    let bytes = std::fs::read(path).map_err(|e| e.to_string())?;
                    std::io::Write::write_all(&mut stdin, &bytes).map_err(|e| e.to_string())?;
                }
                // wl-copy / xclip stay running to serve the selection, so don't wait on them.
                Ok(true)
            }
            Err(_) => Ok(false),
        }
    };
    if cfg!(target_os = "linux") {
        if std::env::var_os("WAYLAND_DISPLAY").is_some() && run(Command::new("wl-copy").args(["--type", mime]))? {
            return Ok(());
        }
        if run(Command::new("xclip").args(["-selection", "clipboard", "-t", mime, "-i"]))? {
            return Ok(());
        }
        return Err("Install wl-clipboard (Wayland) or xclip (X11) to copy images".into());
    }
    let status = if cfg!(target_os = "windows") {
        let script = format!(
            "Add-Type -AssemblyName System.Windows.Forms,System.Drawing; [System.Windows.Forms.Clipboard]::SetImage([System.Drawing.Image]::FromFile('{}'))",
            p.replace('\'', "''")
        );
        Command::new("powershell").args(["-NoProfile", "-STA", "-Command", &script]).status()
    } else {
        let class = if mime == "image/png" { "«class PNGf»" } else { "JPEG picture" };
        let script = format!("set the clipboard to (read (POSIX file \"{}\") as {class})", p.replace('"', "\\\""));
        Command::new("osascript").args(["-e", &script]).status()
    };
    match status {
        Ok(s) if s.success() => Ok(()),
        Ok(_) => Err("The clipboard tool failed".into()),
        Err(e) => Err(e.to_string()),
    }
}

fn day_label_for(date: chrono::DateTime<chrono::Local>, today: chrono::NaiveDate) -> String {
    let d = date.date_naive();
    if d == today {
        "Today".into()
    } else if Some(d) == today.pred_opt() {
        "Yesterday".into()
    } else {
        date.format("%B %-d, %Y").to_string()
    }
}

fn divider<'a>(label: &'a str, count: usize) -> Element<'a, Message> {
    let line = || container(space::horizontal().height(1)).width(Fill).style(theme::flat(Color { a: 0.082, ..Color::WHITE }));
    row![
        line(),
        text(label).size(11).font(theme::BOLD).color(Color::from_rgb(0.667, 0.667, 0.667)),
        text(count.to_string()).size(11).color(Color::from_rgb(0.467, 0.467, 0.467)),
        line(),
    ]
    .spacing(12)
    .align_y(Alignment::Center)
    .into()
}

fn chip<'a>(label: &'a str) -> Element<'a, Message> {
    container(text(label).size(10).font(theme::SEMIBOLD).color(theme::TEXT).wrapping(iced::widget::text::Wrapping::None))
        .padding([2, 7])
        .style(theme::flat_pill(Color { a: 0.1, ..Color::WHITE }))
        .into()
}

fn card<'a>(shot: &'a CachedShot, width: f32, instances: &'a [Instance]) -> Element<'a, Message> {
    // The whole capture is shown (letterboxed), never cropped.
    let inner = width - 2.0;
    let thumb_h = (inner * 9.0 / 16.0).round();
    let thumb = container(image(shot.thumb_handle.clone()).width(inner).height(thumb_h).content_fit(ContentFit::Contain))
        .width(inner)
        .height(thumb_h)
        .style(theme::flat(Color { a: 0.33, ..Color::BLACK }));
    let caption = row![
        column![
            text(shot.caption_time.as_str()).size(12).font(theme::SEMIBOLD).color(theme::TEXT),
            text(shot.info.name.as_str()).size(10).color(theme::TEXT_MUTED).wrapping(iced::widget::text::Wrapping::None),
        ]
        .spacing(2)
        .width(Fill)
        .clip(true),
        chip(source_name(&shot.source_id, instances)),
    ]
    .spacing(8)
    .align_y(Alignment::Center);
    button(column![thumb, container(caption).padding([10, 12])])
        .width(width)
        .padding(0)
        .clip(true)
        .style(|_, status| {
            let hovered = matches!(status, button::Status::Hovered | button::Status::Pressed);
            button::Style {
                background: Some(iced::Background::Color(Color { a: if hovered { 0.04 } else { 0.012 }, ..Color::WHITE })),
                text_color: theme::TEXT,
                border: iced::Border { color: Color { a: if hovered { 0.25 } else { 0.07 }, ..Color::WHITE }, width: 1.0, radius: iced::border::radius(11) },
                ..Default::default()
            }
        })
        .on_press(m(Msg::View(shot.info.path.clone())))
        .into()
}

fn small_button<'a>(label: &'a str, on: bool, msg: Message) -> Element<'a, Message> {
    button(text(label).size(13).font(theme::SEMIBOLD))
        .padding([8, 12])
        .style(move |_, status| {
            let hover = matches!(status, button::Status::Hovered | button::Status::Pressed);
            button::Style {
                background: Some(iced::Background::Color(Color { a: if on { 0.12 } else if hover { 0.07 } else { 0.024 }, ..Color::WHITE })),
                text_color: if on { theme::TEXT } else { theme::TEXT_MUTED },
                border: iced::Border { color: Color { a: 0.1, ..Color::WHITE }, width: 1.0, radius: iced::border::radius(8) },
                ..Default::default()
            }
        })
        .on_press(msg)
        .into()
}

pub fn view<'a>(s: &'a State, instances: &'a [Instance]) -> Element<'a, Message> {
    let refresh = {
        let b = button(row![icons::refresh(16.0, theme::TEXT), text(if s.loading { "Loading…" } else { "Refresh" }).size(14)].spacing(8).align_y(Alignment::Center))
            .padding([10, 14])
            .style(|_, status| button::Style {
                background: Some(iced::Background::Color(Color { a: if matches!(status, button::Status::Hovered) { 0.1 } else { 0.024 }, ..Color::WHITE })),
                text_color: theme::TEXT,
                border: iced::Border { color: Color { a: 0.125, ..Color::WHITE }, width: 1.0, radius: iced::border::radius(8) },
                ..Default::default()
            });
        if s.loading { b } else { b.on_press(Message::RefreshScreenshots) }
    };
    let header = row![
        column![
            text("Screenshots").size(32).font(theme::BOLD).color(theme::TEXT),
            text(format!("{} captures across all instances", s.images.len())).size(13).color(theme::TEXT_MUTED),
        ]
        .spacing(4),
        space::horizontal(),
        refresh,
    ]
    .align_y(Alignment::Center);

    // Instance filter: built from precomputed source_counts (no per-frame scan over all images).
    let mut options = Vec::with_capacity(1 + s.source_counts.len());
    options.push(Source { id: None, label: format!("All instances ({})", s.images.len()) });
    options.extend(s.source_counts.iter().map(|(id, n)| Source { id: Some(id.clone()), label: format!("{} ({n})", source_name(id, instances)) }));
    let selected = options.iter().find(|o| o.id == s.source).cloned();
    let filter = pick_list(options, selected, |c| m(Msg::Source(c))).padding([9, 13]).text_size(13).style(theme::pick_list).menu_style(theme::pick_menu);

    let search = stack![
        text_input("Find a screenshot…", &s.query)
            .on_input(Message::ScreenshotQuery)
            .size(13)
            .padding(iced::Padding { top: 10.0, right: 14.0, bottom: 10.0, left: 40.0 })
            .style(theme::lx_input),
        container(icons::search(16.0, theme::TEXT_MUTED)).padding([0, 14]).height(Fill).align_y(Alignment::Center),
    ]
    .width(Fill);
    let toolbar = row![
        search,
        filter,
        row![small_button("Newest", !s.oldest_first, m(Msg::Oldest(false))), small_button("Oldest", s.oldest_first, m(Msg::Oldest(true)))].spacing(4),
    ]
    .spacing(10)
    .align_y(Alignment::Center);

    let total_visible = s.visible_indices.len();
    let body: Element<'a, Message> = if !s.error.is_empty() && s.images.is_empty() {
        text(s.error.as_str()).size(13).color(theme::RED_SOFT).into()
    } else if total_visible == 0 && !s.loading {
        let filtered = !s.query.is_empty() || s.source.is_some();
        container(
            column![
                icons::camera(40.0, theme::TEXT_MUTED),
                text(if filtered { "No matching captures" } else { "Your story starts here" }).size(18).font(theme::BOLD).color(theme::TEXT),
                text(if filtered { "Try another name or instance." } else { "Press F2 in Minecraft to take a screenshot. Captures from every instance show up here." })
                    .size(13)
                    .color(theme::TEXT_MUTED)
                    .align_x(Alignment::Center),
            ]
            .spacing(8)
            .align_x(Alignment::Center)
            .max_width(340),
        )
        .center(Fill)
        .into()
    } else {
        responsive(move |size| {
            const GAP: f32 = 16.0;
            const MIN: f32 = 230.0;
            let avail = (size.width - 14.0).max(MIN);
            let cols = (((avail + GAP) / (MIN + GAP)).floor() as usize).max(1);
            let card_w = ((avail - GAP * (cols as f32 - 1.0)) / cols as f32).floor();
            let mut all = column![].spacing(0);
            let mut rendered = 0usize;
            for (label, idxs) in &s.day_groups {
                if rendered >= s.page_limit {
                    break;
                }
                let take = (s.page_limit - rendered).min(idxs.len());
                all = all.push(space::vertical().height(20)).push(divider(label.as_str(), idxs.len())).push(space::vertical().height(16));
                let mut grid = column![].spacing(GAP);
                for chunk in idxs[..take].chunks(cols) {
                    grid = grid.push(row(chunk.iter().map(|&i| card(&s.cached[i], card_w, instances))).spacing(GAP));
                }
                all = all.push(grid);
                rendered += take;
            }
            if total_visible > rendered {
                let remaining = total_visible - rendered;
                all = all.push(space::vertical().height(24)).push(
                    container(
                        button(text(format!("Show more ({remaining} remaining)")).size(13).font(theme::SEMIBOLD))
                            .padding([10, 18])
                            .style(theme::lx_button_ghost)
                            .on_press(m(Msg::ShowMore)),
                    )
                    .center_x(Fill),
                );
            }
            smooth_scroll::smooth(
                scrollable(container(all).padding(iced::Padding { right: 14.0, bottom: 32.0, ..Default::default() }).width(Length::Fill))
                    .direction(scrollable::Direction::Vertical(scrollable::Scrollbar::new().width(8).scroller_width(6).margin(0)))
                    .style(theme::scroll)
                    .width(Fill)
                    .height(Fill),
            )
        })
        .into()
    };

    let mut col = column![header, space::vertical().height(20), toolbar].height(Fill);
    if let Some(n) = s.notice.as_ref().or((!s.error.is_empty() && !s.images.is_empty()).then_some(&s.error)) {
        let t = s.notice_anim.eased();
        let notice: Element<'a, Message> = row![
            text(n.as_str()).size(13).color(Color { a: t, ..theme::TEXT_MUTED }).width(Fill),
            button(icons::x(14.0, theme::TEXT_MUTED)).padding(4).style(theme::plain_icon_button).on_press(m(Msg::DismissNotice)),
        ]
        .align_y(Alignment::Center)
        .into();
        col = col.push(space::vertical().height(10)).push(crate::anim::slide_in(t, 16.0, notice));
    }
    container(col.push(body)).padding(iced::Padding { top: 36.0, right: 40.0, bottom: 0.0, left: 40.0 }).width(Fill).height(Fill).into()
}

fn tool<'a>(icon: iced::widget::svg::Svg<'a>, label: &'a str, msg: Message) -> Element<'a, Message> {
    button(row![icon, text(label).size(13).font(theme::SEMIBOLD)].spacing(7).align_y(Alignment::Center))
        .padding([8, 12])
        .style(|_, status| button::Style {
            background: Some(iced::Background::Color(Color { a: if matches!(status, button::Status::Hovered | button::Status::Pressed) { 0.16 } else { 0.07 }, ..Color::WHITE })),
            text_color: theme::TEXT,
            border: iced::border::rounded(8),
            ..Default::default()
        })
        .on_press(msg)
        .into()
}

fn nav_arrow<'a>(next: bool, enabled: bool) -> Element<'a, Message> {
    let mut icon = icons::chevron_left(26.0, Color { a: if enabled { 1.0 } else { 0.25 }, ..Color::WHITE });
    if next {
        icon = icon.rotation(iced::Radians(std::f32::consts::PI));
    }
    let b = button(container(icon).center(44)).padding(0).style(|_, status| button::Style {
        background: Some(iced::Background::Color(Color { a: if matches!(status, button::Status::Hovered | button::Status::Pressed) { 0.6 } else { 0.35 }, ..Color::BLACK })),
        border: iced::border::rounded(22),
        ..Default::default()
    });
    if enabled { b.on_press(m(Msg::Step(if next { 1 } else { -1 }))).into() } else { b.into() }
}

/// Full-window lightbox for the open screenshot. Arrow keys step, Escape closes (see `subscription`).
pub fn lightbox<'a>(s: &'a State, instances: &'a [Instance], t: f32) -> Option<Element<'a, Message>> {
    let path = s.viewer.as_ref()?;
    let pos_in_visible = s.visible_indices.iter().position(|&i| s.cached.get(i).is_some_and(|c| &c.info.path == path));
    let shot = pos_in_visible
        .and_then(|pos| s.cached.get(s.visible_indices[pos]))
        .or_else(|| s.cached.iter().find(|c| &c.info.path == path))?;
    let (pos, total) = (pos_in_visible.unwrap_or(0), s.visible_indices.len());

    let info = column![
        text(shot.info.name.as_str()).size(14).font(theme::BOLD).color(theme::TEXT).wrapping(iced::widget::text::Wrapping::None),
        text(format!(
            "{} · {} · {} of {}",
            source_name(&shot.source_id, instances),
            shot.lightbox_time,
            pos + 1,
            total.max(1)
        ))
        .size(12)
        .color(theme::TEXT_MUTED),
    ]
    .spacing(2)
    .width(Fill)
    .clip(true);
    let p = || shot.info.path.clone();
    let top = row![
        info,
        tool(icons::image(15.0, theme::TEXT), "Open", m(Msg::OpenFile(p()))),
        tool(icons::folder(15.0, theme::TEXT), "Show in folder", m(Msg::OpenFolder(p()))),
        tool(icons::copy(15.0, theme::TEXT), "Copy", m(Msg::Copy(p()))),
        tool(icons::trash(15.0, theme::RED_SOFT), "Delete", m(Msg::AskDelete(p()))),
        button(icons::x(20.0, theme::TEXT)).padding(8).style(theme::plain_icon_button).on_press(m(Msg::Close)),
    ]
    .spacing(8)
    .align_y(Alignment::Center);

    // Lightbox uses the full-resolution capture handle (never the downscaled thumbnail).
    let picture = iced::widget::opaque(container(image(shot.full_handle.clone()).width(Fill).height(Fill).content_fit(ContentFit::Contain)).width(Fill).height(Fill).padding([0, 8]));
    let middle = row![
        nav_arrow(false, pos_in_visible.is_some_and(|i| i > 0)),
        picture,
        nav_arrow(true, pos_in_visible.is_some_and(|i| i + 1 < total)),
    ]
    .spacing(8)
    .align_y(Alignment::Center)
    .height(Fill);

    let mut content = column![iced::widget::opaque(top), middle].spacing(16).height(Fill);
    if let Some(n) = &s.notice {
        content = content.push(container(text(n.as_str()).size(13).color(theme::TEXT_MUTED)).center_x(Fill));
    }
    let backdrop = crate::anim::backdrop(t, 0.92, Some(Message::Shots(Msg::Close)));
    let card: Element<'a, Message> = container(content).padding(24).width(Fill).height(Fill).into();
    Some(crate::anim::modal(t, backdrop, card))
}
