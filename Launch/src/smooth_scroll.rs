//! Smooth eased mouse-wheel scrolling for iced `Scrollable` widgets.
//!
//! Wraps a `scrollable(...)` and intercepts discrete mouse-wheel notches (`ScrollDelta::Lines`),
//! feeding frame-rate-independent exponentially decayed `ScrollDelta::Pixels` steps into the inner
//! scrollable on `RedrawRequested`. Touchpad pixel deltas and scrollbar drags pass straight through,
//! `theme::animations() == false` disables easing completely, and zero redraws are requested once
//! the scroll settles.
use iced::advanced::layout::{self, Layout};
use iced::advanced::renderer;
use iced::advanced::widget::{self, Operation, Tree, Widget};
use iced::advanced::{Clipboard, Shell};
use iced::time::Instant;
use iced::{keyboard, mouse, window, Element, Event, Length, Rectangle, Size, Theme};

/// Pixels scrolled per wheel notch (matches iced's stock 60px feel with a slightly silkier glide).
const PIXELS_PER_LINE: f32 = 64.0;
/// Exponential decay rate (1/s): reaches ~99% of target in ~300 ms.
const DECAY_RATE: f32 = 15.0;
/// Cap accumulated impulse so frantic wheel flicks stay responsive instead of coasting forever.
const MAX_REMAINING: f32 = 1200.0;
/// Snap to rest below half a pixel so redraws stop cleanly.
const SETTLE_EPSILON: f32 = 0.5;

#[derive(Debug, Default)]
struct SmoothState {
    remaining_x: f32,
    remaining_y: f32,
    last_frame: Option<Instant>,
    shift: bool,
}

impl SmoothState {
    fn is_moving(&self) -> bool {
        self.remaining_x != 0.0 || self.remaining_y != 0.0
    }

    fn stop(&mut self) {
        self.remaining_x = 0.0;
        self.remaining_y = 0.0;
        self.last_frame = None;
    }

    fn add_lines(&mut self, x: f32, y: f32) {
        let (x, y) = if cfg!(target_os = "macos") && self.shift { (y, x) } else { (x, y) };
        let (dx, dy) = if self.shift { (y, x) } else { (x, y) };
        self.remaining_x = (self.remaining_x + dx * PIXELS_PER_LINE).clamp(-MAX_REMAINING, MAX_REMAINING);
        self.remaining_y = (self.remaining_y + dy * PIXELS_PER_LINE).clamp(-MAX_REMAINING, MAX_REMAINING);
    }

    /// Advances the easing by `dt` seconds and returns `(step_x, step_y)` to feed into the scrollable.
    fn step(&mut self, dt: f32) -> (f32, f32) {
        let factor = 1.0 - (-DECAY_RATE * dt).exp();
        let mut sx = self.remaining_x * factor;
        let mut sy = self.remaining_y * factor;
        if (self.remaining_x - sx).abs() < SETTLE_EPSILON {
            sx = self.remaining_x;
            self.remaining_x = 0.0;
        } else {
            self.remaining_x -= sx;
        }
        if (self.remaining_y - sy).abs() < SETTLE_EPSILON {
            sy = self.remaining_y;
            self.remaining_y = 0.0;
        } else {
            self.remaining_y -= sy;
        }
        if !self.is_moving() {
            self.last_frame = None;
        }
        (sx, sy)
    }
}

pub struct SmoothScroll<'a, Message> {
    content: Element<'a, Message>,
}

/// Wraps a `scrollable(...)` (or any widget) with eased mouse-wheel scrolling.
pub fn smooth<'a, Message: 'a>(content: impl Into<Element<'a, Message>>) -> Element<'a, Message> {
    Element::new(SmoothScroll { content: content.into() })
}

impl<'a, Message> Widget<Message, Theme, iced::Renderer> for SmoothScroll<'a, Message> {
    fn tag(&self) -> widget::tree::Tag {
        widget::tree::Tag::of::<SmoothState>()
    }

    fn state(&self) -> widget::tree::State {
        widget::tree::State::new(SmoothState::default())
    }

    fn children(&self) -> Vec<Tree> {
        vec![Tree::new(&self.content)]
    }

    fn diff(&self, tree: &mut Tree) {
        tree.diff_children(std::slice::from_ref(&self.content));
    }

    fn size(&self) -> Size<Length> {
        self.content.as_widget().size()
    }

    fn size_hint(&self) -> Size<Length> {
        self.content.as_widget().size_hint()
    }

    fn layout(&mut self, tree: &mut Tree, renderer: &iced::Renderer, limits: &layout::Limits) -> layout::Node {
        self.content.as_widget_mut().layout(&mut tree.children[0], renderer, limits)
    }

    fn operate(&mut self, tree: &mut Tree, layout: Layout<'_>, renderer: &iced::Renderer, operation: &mut dyn Operation) {
        self.content.as_widget_mut().operate(&mut tree.children[0], layout, renderer, operation);
    }

    fn update(
        &mut self,
        tree: &mut Tree,
        event: &Event,
        layout: Layout<'_>,
        cursor: mouse::Cursor,
        renderer: &iced::Renderer,
        clipboard: &mut dyn Clipboard,
        shell: &mut Shell<'_, Message>,
        viewport: &Rectangle,
    ) {
        let state = tree.state.downcast_mut::<SmoothState>();

        if let Event::Keyboard(keyboard::Event::ModifiersChanged(m)) = event {
            state.shift = m.shift();
        }

        // Handle smooth-scroll animation step on vsync redraw (only while in motion).
        if let Event::Window(window::Event::RedrawRequested(now)) = event {
            if state.is_moving() {
                if !crate::theme::animations() {
                    let (sx, sy) = (state.remaining_x, state.remaining_y);
                    state.stop();
                    let synthetic = Event::Mouse(mouse::Event::WheelScrolled {
                        delta: mouse::ScrollDelta::Pixels { x: sx, y: sy },
                    });
                    let mut msgs = Vec::new();
                    let mut sub_shell = Shell::new(&mut msgs);
                    let synthetic_cursor = mouse::Cursor::Available(layout.bounds().center());
                    self.content.as_widget_mut().update(
                        &mut tree.children[0],
                        &synthetic,
                        layout,
                        synthetic_cursor,
                        renderer,
                        clipboard,
                        &mut sub_shell,
                        viewport,
                    );
                    for msg in msgs {
                        shell.publish(msg);
                    }
                } else if state.last_frame != Some(*now) {
                    let dt = state
                        .last_frame
                        .map_or(1.0 / 60.0, |prev| now.saturating_duration_since(prev).as_secs_f32())
                        .clamp(0.001, 0.05);
                    state.last_frame = Some(*now);
                    let (sx, sy) = state.step(dt);
                    let synthetic = Event::Mouse(mouse::Event::WheelScrolled {
                        delta: mouse::ScrollDelta::Pixels { x: sx, y: sy },
                    });
                    let mut msgs = Vec::new();
                    let mut sub_shell = Shell::new(&mut msgs);
                    let synthetic_cursor = mouse::Cursor::Available(layout.bounds().center());
                    self.content.as_widget_mut().update(
                        &mut tree.children[0],
                        &synthetic,
                        layout,
                        synthetic_cursor,
                        renderer,
                        clipboard,
                        &mut sub_shell,
                        viewport,
                    );
                    for msg in msgs {
                        shell.publish(msg);
                    }
                    if state.is_moving() {
                        shell.request_redraw();
                    }
                }
            }
            // Still forward RedrawRequested to inner widget cleanly.
            self.content
                .as_widget_mut()
                .update(&mut tree.children[0], event, layout, cursor, renderer, clipboard, shell, viewport);
            return;
        }

        // Cancel coasting immediately if user starts dragging/clicking inside the scrollable.
        if let Event::Mouse(mouse::Event::ButtonPressed(_)) = event {
            if cursor.is_over(layout.bounds()) {
                state.stop();
            }
        }

        // Intercept discrete mouse-wheel notches when animations are enabled.
        if let Event::Mouse(mouse::Event::WheelScrolled { delta: mouse::ScrollDelta::Lines { x, y } }) = event {
            if !shell.is_event_captured() && cursor.is_over(layout.bounds()) && crate::theme::animations() {
                state.add_lines(*x, *y);
                if state.is_moving() {
                    shell.capture_event();
                    shell.request_redraw();
                    return;
                }
            }
        }

        self.content
            .as_widget_mut()
            .update(&mut tree.children[0], event, layout, cursor, renderer, clipboard, shell, viewport);
    }

    fn mouse_interaction(&self, tree: &Tree, layout: Layout<'_>, cursor: mouse::Cursor, viewport: &Rectangle, renderer: &iced::Renderer) -> mouse::Interaction {
        self.content.as_widget().mouse_interaction(&tree.children[0], layout, cursor, viewport, renderer)
    }

    fn draw(
        &self,
        tree: &Tree,
        renderer: &mut iced::Renderer,
        theme: &Theme,
        style: &renderer::Style,
        layout: Layout<'_>,
        cursor: mouse::Cursor,
        viewport: &Rectangle,
    ) {
        self.content.as_widget().draw(&tree.children[0], renderer, theme, style, layout, cursor, viewport);
    }

    fn overlay<'b>(
        &'b mut self,
        tree: &'b mut Tree,
        layout: Layout<'b>,
        renderer: &iced::Renderer,
        viewport: &Rectangle,
        translation: iced::Vector,
    ) -> Option<iced::advanced::overlay::Element<'b, Message, Theme, iced::Renderer>> {
        self.content.as_widget_mut().overlay(&mut tree.children[0], layout, renderer, viewport, translation)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn smooth_scroll_settles_and_stops_idle_redraws() {
        let mut s = SmoothState::default();
        assert!(!s.is_moving());

        s.add_lines(0.0, -3.0);
        assert!(s.is_moving());

        let mut total_y = 0.0f32;
        let mut frames = 0;
        while s.is_moving() && frames < 120 {
            let (_, sy) = s.step(1.0 / 60.0);
            total_y += sy;
            frames += 1;
        }
        assert!(!s.is_moving(), "smooth scroll should settle cleanly");
        assert!(frames > 5 && frames < 60, "expected ~20-35 frames at 60Hz, got {frames}");
        assert!((total_y - (-3.0 * PIXELS_PER_LINE)).abs() < 0.01);
    }
}
