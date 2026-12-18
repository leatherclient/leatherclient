//! A "background-size: cover" image that clips itself to its own bounds.
//!
//! iced's stock `Image` with `ContentFit::Cover` overflows its box and relies on the renderer to clip it.
//! The software (tiny-skia) renderer ignores the per-image clip rect and only clips at layer
//! boundaries, so the overflow painted over the sidebar. Drawing inside `with_layer(bounds)` fixes that.
use iced::advanced::image;
use iced::advanced::layout::{self, Layout};
use iced::advanced::renderer;
use iced::advanced::widget::{self, Widget};
use iced::{mouse, Element, Length, Rectangle, Size};

pub struct CoverImage {
    handle: image::Handle,
}

pub fn cover<'a, Message, Theme, Renderer>(handle: image::Handle) -> Element<'a, Message, Theme, Renderer>
where
    Renderer: image::Renderer<Handle = image::Handle> + 'a,
    Message: 'a,
    Theme: 'a,
{
    Element::new(CoverImage { handle })
}

impl<Message, Theme, Renderer> Widget<Message, Theme, Renderer> for CoverImage
where
    Renderer: image::Renderer<Handle = image::Handle>,
{
    fn size(&self) -> Size<Length> {
        Size::new(Length::Fill, Length::Fill)
    }

    fn layout(&mut self, _tree: &mut widget::Tree, _renderer: &Renderer, limits: &layout::Limits) -> layout::Node {
        layout::Node::new(limits.width(Length::Fill).height(Length::Fill).max())
    }

    fn draw(
        &self,
        _tree: &widget::Tree,
        renderer: &mut Renderer,
        _theme: &Theme,
        _style: &renderer::Style,
        layout: Layout<'_>,
        _cursor: mouse::Cursor,
        _viewport: &Rectangle,
    ) {
        let bounds = layout.bounds();
        let natural = renderer.measure_image(&self.handle).unwrap_or_default();
        if natural.width == 0 || natural.height == 0 {
            return;
        }
        let scale = (bounds.width / natural.width as f32).max(bounds.height / natural.height as f32);
        let size = Size::new(natural.width as f32 * scale, natural.height as f32 * scale);
        let rect = Rectangle {
            x: bounds.center_x() - size.width / 2.0,
            y: bounds.center_y() - size.height / 2.0,
            width: size.width,
            height: size.height,
        };
        renderer.with_layer(bounds, |renderer| {
            renderer.draw_image(image::Image::new(self.handle.clone()), rect, bounds);
        });
    }
}
