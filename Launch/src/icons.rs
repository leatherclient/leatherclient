//! Lucide icons (the same set the web launcher used), embedded as SVG.
use iced::widget::svg::{self, Svg};
use iced::widget::svg as svg_widget;
use iced::{Color, Length};

macro_rules! icon_fn {
    ($name:ident, $file:literal) => {
        pub fn $name<'a>(size: f32, color: Color) -> Svg<'a> {
            static HANDLE: std::sync::OnceLock<svg::Handle> = std::sync::OnceLock::new();
            let handle = HANDLE.get_or_init(|| svg::Handle::from_memory(include_bytes!(concat!("../assets/icons/", $file, ".svg")).as_slice())).clone();
            svg_widget::Svg::new(handle)
                .width(Length::Fixed(size))
                .height(Length::Fixed(size))
                .style(move |_, _| svg::Style { color: Some(color) })
        }
    };
}

icon_fn!(play, "play");
icon_fn!(layers, "layers");
icon_fn!(compass, "compass");
icon_fn!(camera, "camera");
icon_fn!(sliders, "sliders");
icon_fn!(users, "users");
icon_fn!(newspaper, "newspaper");
icon_fn!(flask, "flask-conical");
icon_fn!(code, "code-2");
icon_fn!(settings, "settings");
icon_fn!(chevron_down, "chevron-down");
icon_fn!(square, "square");
icon_fn!(minus, "minus");
icon_fn!(x, "x");
icon_fn!(user, "user");
icon_fn!(search, "search");
icon_fn!(plus, "plus");
icon_fn!(package, "package");
icon_fn!(folder, "folder");
icon_fn!(terminal, "terminal");
icon_fn!(trash, "trash-2");
icon_fn!(download, "download");
icon_fn!(chevron_up, "chevron-up");
icon_fn!(refresh, "refresh-cw");
icon_fn!(copy, "copy");
icon_fn!(check_circle, "check-circle-2");
icon_fn!(image_off, "image-off");
icon_fn!(image, "image");
icon_fn!(sun, "sun");
icon_fn!(sparkles, "sparkles");
icon_fn!(shirt, "shirt");
icon_fn!(chevron_left, "chevron-left");
icon_fn!(star, "star");
icon_fn!(pencil, "pencil");
