//! Launch / install progress animation: an eased percentage, an indeterminate shimmer for steps with no
//! percent, and an appear value for fading the progress card in and out. Ticked by `Message::Anim`, which
//! is only subscribed while something is busy or still fading (see `Launcher::subscription`), so an idle
//! launcher never redraws on a timer.
use iced::time::Instant;
use iced::widget::{column, container, mouse_area, progress_bar, row, space, text};
use iced::{Background, Color, Element, Fill, FillPortion, Theme};

/// 30 fps is smooth enough for a bar and cheap on the software renderer.
pub const FRAME: std::time::Duration = std::time::Duration::from_millis(33);
/// Page switches ease over ~160ms, so tick those at 60 fps.
pub const SMOOTH_FRAME: std::time::Duration = std::time::Duration::from_millis(16);
/// How long the incoming page takes to fade in and rise into place.
const PAGE_SECONDS: f32 = 0.16;
const PAGE_RISE: f32 = 8.0;

/// Fade-and-rise for main-window page switches. Idle when no switch is running, so the launcher
/// never redraws on a timer between page changes.
#[derive(Debug, Clone, Default)]
pub struct Ease {
    active: bool,
    t: f32,
    last: Option<Instant>,
}

impl Ease {
    pub fn start(&mut self) {
        if !crate::theme::animations() {
            self.active = false;
            self.last = None;
            return;
        }
        self.active = true;
        self.t = 0.0;
        self.last = None;
    }

    pub fn active(&self) -> bool {
        self.active
    }

    pub fn tick(&mut self, now: Instant) {
        if !self.active {
            return;
        }
        if !crate::theme::animations() {
            self.active = false;
            self.last = None;
            return;
        }
        let dt = self.last.map_or(0.0, |l| now.saturating_duration_since(l).as_secs_f32().min(0.1));
        self.last = Some(now);
        self.t = (self.t + dt / PAGE_SECONDS).min(1.0);
        if self.t >= 1.0 {
            self.active = false;
            self.last = None;
        }
    }

    /// Eased progress, 0 at the start and 1 once settled.
    pub fn eased(&self) -> f32 {
        if self.active { 1.0 - (1.0 - self.t).powi(3) } else { 1.0 }
    }

    /// Wraps the page body: the incoming page fades in from the app background while rising a few
    /// pixels. Only wraps while a switch is active, so an idle page costs nothing.
    // shortcut: fade-from-backdrop + top-padding rise (no old-page crossfade or true transform);
    // iced 0.14 has no opacity/translation layer. Upgrade to a custom widget if that polish matters.
    pub fn wrap<'a, M: 'a>(&self, body: Element<'a, M>) -> Element<'a, M> {
        if !self.active {
            return body;
        }
        let eased = self.eased();
        let alpha = 1.0 - eased;
        let rise = PAGE_RISE * alpha;
        let shifted: Element<'a, M> = container(body)
            .width(Fill)
            .height(Fill)
            .padding(iced::Padding { top: rise, ..Default::default() })
            .into();
        let veil: Element<'a, M> = container(space::horizontal())
            .width(Fill)
            .height(Fill)
            .style(move |t: &Theme| {
                let mut s = crate::theme::app_background(t);
                s.background = s.background.map(|b| fade(b, alpha));
                s
            })
            .into();
        iced::widget::stack![shifted, veil].into()
    }
}

/// Dimmed overlay behind a modal, fading in with `t`; catches clicks when `dismiss` is set.
pub fn backdrop<'a>(t: f32, alpha: f32, dismiss: Option<crate::Message>) -> Element<'a, crate::Message> {
    let layer = mouse_area(
        container(space::horizontal())
            .width(Fill)
            .height(Fill)
            .style(move |_| container::Style {
                background: Some(Color { a: alpha * t, ..Color::BLACK }.into()),
                ..Default::default()
            }),
    );
    match dismiss {
        Some(msg) => layer.on_press(msg).into(),
        None => layer.into(),
    }
}

/// Center a modal card over `backdrop`, settling it from 14px below at 3% scale. Keeps the float
/// wrapper at rest too so widget state (text focus, scroll) survives the end of the animation.
pub fn modal<'a, M: 'a>(t: f32, backdrop: Element<'a, M>, card: Element<'a, M>) -> Element<'a, M> {
    let k = (1.0 - t).max(0.0);
    let dy = k * 14.0;
    let scale = 1.0 + k * 0.03;
    let card = iced::widget::float(container(card).center(Fill))
        .scale(scale)
        .translate(move |_, _| iced::Vector::new(0.0, dy));
    iced::widget::opaque(iced::widget::stack![backdrop, card])
}

/// Pop a dropdown menu in from 8px below at 4% scale.
pub fn popup<'a, M: 'a>(t: f32, menu: impl Into<Element<'a, M>>) -> Element<'a, M> {
    let k = (1.0 - t).max(0.0);
    let dy = k * 8.0;
    let scale = 1.0 + k * 0.04;
    iced::widget::float(menu)
        .scale(scale)
        .translate(move |_, _| iced::Vector::new(0.0, dy))
        .into()
}

/// Slide a toast element in from `dx` pixels to the right; pair with colour alpha for fades.
pub fn slide_in<'a, M: 'a>(t: f32, dx: f32, el: Element<'a, M>) -> Element<'a, M> {
    let dx = dx * (1.0 - t).max(0.0);
    iced::widget::float(el)
        .translate(move |_, _| iced::Vector::new(dx, 0.0))
        .into()
}

#[derive(Debug, Clone, Default)]
pub struct Progress {
    /// The percentage drawn, easing toward the real one.
    pub shown: f32,
    /// Seconds since the animation started; drives the shimmer.
    pub phase: f32,
    /// 0 = hidden, 1 = fully shown.
    pub appear: f32,
    last: Option<Instant>,
}

/// Frame-rate independent exponential approach.
fn approach(cur: f32, target: f32, rate: f32, dt: f32) -> f32 {
    let next = cur + (target - cur) * (1.0 - (-rate * dt).exp());
    if (next - target).abs() < 0.05 { target } else { next }
}

impl Progress {
    /// True while there is anything left to draw (busy, or the card still fading out).
    pub fn active(&self, busy: bool) -> bool {
        busy || self.appear > 0.0
    }

    /// `target` is the real percent, or `None` when the step has no percent.
    pub fn tick(&mut self, now: Instant, busy: bool, target: Option<f32>) {
        let real = self.last.map_or(0.0, |l| now.saturating_duration_since(l).as_secs_f32()).min(0.1);
        self.last = Some(now);
        self.phase = (self.phase + real) % 1000.0;
        // "Animations" off in Settings: jump straight to the target instead of easing.
        let dt = if crate::theme::animations() { real } else { 10.0 };
        let appear = approach(self.appear, if busy { 1.0 } else { 0.0 }, 9.0, dt);
        self.appear = if appear < 0.01 { 0.0 } else { appear };
        match target {
            // A new download phase starting over from 0 snaps back instead of rewinding slowly.
            Some(t) if t + 1.0 < self.shown => self.shown = t,
            Some(t) => self.shown = approach(self.shown, t, 6.0, dt),
            None => {}
        }
        if self.appear == 0.0 && !busy {
            *self = Self::default();
        }
    }

    /// Ease-out cubic of `appear`, for slide distances.
    pub fn eased(&self) -> f32 {
        1.0 - (1.0 - self.appear).powi(3)
    }
}

fn with_alpha(c: Color, a: f32) -> Color {
    Color { a: c.a * a, ..c }
}

/// `bg` with every colour's alpha scaled by `a` (for fading theme styles in and out).
fn fade(bg: Background, a: f32) -> Background {
    match bg {
        Background::Color(c) => Background::Color(with_alpha(c, a)),
        Background::Gradient(iced::Gradient::Linear(mut l)) => {
            for stop in l.stops.iter_mut().flatten() {
                stop.color = with_alpha(stop.color, a);
            }
            Background::Gradient(iced::Gradient::Linear(l))
        }
    }
}

/// `.progress-bar` / `.progress-fill`: a 10% white track and a fill that follows the runtime accent
/// (the web launcher's violet gradient, re-based on `theme::brand()`).
fn track(_: &Theme) -> progress_bar::Style {
    let b = crate::theme::brand();
    let lift = |v: f32| v + (1.0 - v) * 0.25;
    progress_bar::Style {
        background: Background::Color(Color { a: 0.1, ..Color::WHITE }),
        bar: Background::Gradient(
            iced::gradient::Linear::new(std::f32::consts::FRAC_PI_2)
                .add_stop(0.0, b)
                .add_stop(1.0, Color::from_rgb(lift(b.r), lift(b.g), lift(b.b)))
                .into(),
        ),
        border: iced::border::rounded(3),
    }
}

/// The progress bar for `p`: determinate when `determinate`, otherwise a shimmer sweeping across.
pub fn bar<'a, M: 'a>(p: &Progress, determinate: bool, height: f32, alpha: f32) -> Element<'a, M> {
    if determinate {
        return progress_bar(0.0..=100.0, p.shown)
            .girth(height)
            .style(move |t: &Theme| {
                let s = track(t);
                progress_bar::Style { background: fade(s.background, alpha), bar: fade(s.bar, alpha), border: iced::border::rounded(height / 2.0) }
            })
            .into();
    }
    // A 35%-wide glow that eases across the track every 1.4 s.
    const SEG: f32 = 0.35;
    let t = (p.phase / 1.4).fract();
    let t = t * t * (3.0 - 2.0 * t);
    let left = t * (1.0 + SEG) - SEG;
    let (a, b) = (left.max(0.0), (left + SEG).min(1.0));
    let portion = |x: f32| (x * 1000.0).round() as u16;
    let glow = move |_: &Theme| {
        let c = crate::theme::brand();
        Background::Gradient(
            iced::gradient::Linear::new(std::f32::consts::FRAC_PI_2)
                .add_stop(0.0, with_alpha(c, 0.0))
                .add_stop(0.5, with_alpha(c, alpha))
                .add_stop(1.0, with_alpha(c, 0.0))
                .into(),
        )
    };
    let mut r = row![].height(height).width(Fill);
    if portion(a) > 0 {
        r = r.push(space::horizontal().width(FillPortion(portion(a))));
    }
    if portion(b - a) > 0 {
        r = r.push(
            container(space::horizontal())
                .width(FillPortion(portion(b - a)))
                .height(Fill)
                .style(move |t: &Theme| container::Style { background: Some(glow(t)), border: iced::border::rounded(height / 2.0), ..Default::default() }),
        );
    }
    if portion(1.0 - b) > 0 {
        r = r.push(space::horizontal().width(FillPortion(portion(1.0 - b))));
    }
    container(r)
        .width(Fill)
        .height(height)
        .clip(true)
        .style(move |t: &Theme| container::Style { background: Some(fade(track(t).background, alpha)), border: iced::border::rounded(height / 2.0), ..Default::default() })
        .into()
}

/// `theme::progress_card`, faded by `alpha`.
pub fn card_style(alpha: f32) -> impl Fn(&Theme) -> container::Style {
    move |t| {
        let mut s = crate::theme::progress_card(t);
        s.background = s.background.map(|b| fade(b, alpha));
        s.border.color = with_alpha(s.border.color, alpha);
        s.shadow.color = with_alpha(s.shadow.color, alpha);
        s
    }
}

/// "Launching", "Launching.", ... cycling once a second, for steps with no percent.
pub fn dots(p: &Progress) -> &'static str {
    ["", ".", "..", "..."][((p.phase * 3.0) as usize) % 4]
}

/// The main window's `.global-progress-overlay`: "INSTALL STATUS" / "INSTANCE STATUS", the current
/// step, and a 6px bar. Fades in and slides 20px in from the right (`slideInRight`).
pub fn card<'a, M: 'a>(p: &Progress, installing: bool, message: &'a str, busy: bool) -> Element<'a, M> {
    let a = if busy && p.appear == 0.0 && !crate::theme::animations() { 1.0 } else { p.appear };
    let title = if installing { "INSTALL STATUS" } else { "INSTANCE STATUS" };
    let mut head = row![text(title).size(14).font(crate::theme::BOLD).color(with_alpha(crate::theme::TEXT, a)).width(Fill)].align_y(iced::Alignment::Center);
    if installing {
        head = head.push(text(format!("{}%", p.shown.round() as u32)).size(12).font(crate::theme::SEMIBOLD).color(with_alpha(crate::theme::TEXT_MUTED, a)));
    }
    let card = container(
        column![
            column![head, text(message).size(12).color(with_alpha(crate::theme::TEXT_MUTED, a)).wrapping(iced::widget::text::Wrapping::None)].spacing(4),
            bar(p, installing, 6.0, a),
        ]
        .spacing(12),
    )
    .width(320)
    .padding(16)
    .clip(true)
    .style(card_style(a));
    let slide = 20.0 * (1.0 - p.eased());
    container(card).width(Fill).align_x(iced::Alignment::End).padding(iced::Padding { top: 64.0, right: 24.0 - slide, ..Default::default() }).into()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn page_switch_eases_and_settles() {
        let mut s = Ease { active: true, t: 0.0, last: None };
        let t0 = Instant::now();
        s.tick(t0);
        assert!(s.active());
        s.tick(t0 + std::time::Duration::from_millis(80));
        let mid = s.eased();
        assert!(s.active() && mid > 0.0 && mid < 1.0);
        s.tick(t0 + std::time::Duration::from_millis(160));
        assert!(!s.active());
        assert_eq!(s.eased(), 1.0);
    }
}
