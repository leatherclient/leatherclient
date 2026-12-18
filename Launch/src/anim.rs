//! Launch / install progress animation: an eased percentage, an indeterminate shimmer for steps with no
//! percent, and an appear value for fading the progress card in and out. Ticked by `Message::Anim`, which
//! is only subscribed while something is busy or still fading (see `Launcher::subscription`), so an idle
//! launcher never redraws on a timer.
use iced::time::Instant;
use iced::widget::{column, container, progress_bar, row, space, text};
use iced::{Background, Color, Element, Fill, FillPortion, Theme};

/// 30 fps is smooth enough for a bar and cheap on the software renderer.
pub const FRAME: std::time::Duration = std::time::Duration::from_millis(33);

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
