//! "Change skin" flow opened from the Accounts tab: pick a 64×64 PNG, spin the
//! 3D preview, then Okay uploads it to Mojang's official skin API (or Cancel backs out).
use crate::{settings, theme, Message};
use iced::widget::{button, column, container, image, mouse_area, row, space, text};
use iced::{Alignment, Color, Element, Fill, Length, Task};
use std::path::Path;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub enum Model {
    #[default]
    Classic,
    Slim,
}

impl Model {
    fn key(self) -> &'static str {
        match self {
            Model::Classic => "classic",
            Model::Slim => "slim",
        }
    }
}

#[derive(Default)]
pub struct State {
    account: Option<leather_core::Account>,
    path: Option<String>,
    skin: Option<Vec<u8>>,
    model: Model,
    preview: Option<image::Handle>,
    yaw: f32,
    pitch: f32,
    dragging: bool,
    last_cursor: Option<(f32, f32)>,
    pub open: bool,
    pub busy: bool,
    pub error: String,
    pub notice: String,
    pub notice_ok: bool,
}

#[derive(Debug, Clone)]
pub enum Msg {
    Open,
    Change,
    Picked(Option<String>),
    Model(Model),
    Tick,
    DragStart,
    DragEnd,
    DragMove(f32, f32),
    Okay,
    Uploaded(Result<(String, String), String>),
    Cancel,
}

impl State {
    pub fn needs_tick(&self) -> bool {
        self.open && self.skin.is_some() && !self.dragging
    }

    fn pick_dialog() -> Task<Message> {
        Task::perform(
            async {
                rfd::AsyncFileDialog::new()
                    .set_title("Choose a skin to change to (64×64 PNG)")
                    .add_filter("Minecraft skin PNG", &["png"])
                    .pick_file()
                    .await
                    .map(|f| f.path().to_string_lossy().to_string())
            },
            |p| Message::Skin(Msg::Picked(p)),
        )
    }

    fn refresh_preview(&mut self) {
        if let Some(skin) = &self.skin {
            let handle = render_preview(skin, self.model, self.yaw, self.pitch);
            self.preview = Some(handle);
        }
    }

    fn clear_skin(&mut self) {
        self.path = None;
        self.skin = None;
        self.preview = None;
        self.yaw = 0.0;
        self.pitch = 0.25;
        self.dragging = false;
        self.last_cursor = None;
    }

    pub fn update(&mut self, msg: Msg, account: Option<&leather_core::Account>, discord_token: Option<&str>) -> Task<Message> {
        match msg {
            Msg::Open => {
                self.notice.clear();
                self.error.clear();
                let Some(acc) = account.cloned() else { return Task::none() };
                let online = acc.account_type == "msa" || acc.account_type == "microsoft";
                if !online && discord_token.is_none() {
                    self.notice = "Sign in to Leather Network with Discord to change skins for offline accounts.".into();
                    self.notice_ok = false;
                    return Task::none();
                }
                self.account = Some(acc);
                self.open = false;
                self.busy = false;
                self.clear_skin();
                self.model = Model::Classic;
                Self::pick_dialog()
            }
            Msg::Change => {
                if self.busy {
                    return Task::none();
                }
                Self::pick_dialog()
            }
            Msg::Picked(Some(path)) => {
                self.error.clear();
                match load_skin(Path::new(&path)) {
                    Ok(skin) => {
                        self.skin = Some(skin);
                        self.path = Some(path);
                        self.yaw = 0.0;
                        self.pitch = 0.25;
                        self.dragging = false;
                        self.last_cursor = None;
                        self.refresh_preview();
                        self.open = true;
                    }
                    Err(e) => {
                        self.error = e;
                        self.clear_skin();
                        self.open = true;
                    }
                }
                Task::none()
            }
            Msg::Picked(None) => Task::none(),
            Msg::Model(model) => {
                self.model = model;
                self.refresh_preview();
                Task::none()
            }
            Msg::Tick => {
                if self.open && !self.dragging && self.skin.is_some() {
                    self.yaw = (self.yaw + 0.028) % std::f32::consts::TAU;
                    self.refresh_preview();
                }
                Task::none()
            }
            Msg::DragStart => {
                self.dragging = true;
                self.last_cursor = None;
                Task::none()
            }
            Msg::DragEnd => {
                self.dragging = false;
                self.last_cursor = None;
                Task::none()
            }
            Msg::DragMove(x, y) => {
                if self.dragging {
                    if let Some((lx, ly)) = self.last_cursor {
                        self.yaw -= (x - lx) * 0.012;
                        self.pitch = (self.pitch + (y - ly) * 0.008).clamp(-0.5, 1.0);
                        self.refresh_preview();
                    }
                    self.last_cursor = Some((x, y));
                }
                Task::none()
            }
            Msg::Okay => {
                if self.busy {
                    return Task::none();
                }
                let Some(acc) = self.account.clone() else { return Task::none() };
                let Some(path) = self.path.clone() else { return Task::none() };
                let model = self.model.key().to_string();
                let token = discord_token.map(str::to_string);
                self.busy = true;
                self.error.clear();
                Task::perform(
                    async move {
                        let png = std::fs::read(&path).map_err(|e| format!("Could not read skin file: {e}"))?;
                        if acc.account_type == "msa" || acc.account_type == "microsoft" {
                            leather_core::upload_minecraft_skin(&acc.uuid, &acc.account_type, &model, &png).await?;
                        } else {
                            let discord_token = token.ok_or_else(|| {
                                "Sign in to Leather Network with Discord first to set a custom skin for offline accounts."
                                    .to_string()
                            })?;
                            leather_core::upload_leather_skin(&acc.username, &acc.account_type, &discord_token, &model, &png).await?;
                        }
                        Ok((acc.username, acc.account_type))
                    },
                    |r| Message::Skin(Msg::Uploaded(r)),
                )
            }
            Msg::Uploaded(result) => {
                self.busy = false;
                match result {
                    Ok((name, account_type)) => {
                        self.open = false;
                        self.clear_skin();
                        self.error.clear();
                        self.notice = if account_type == "msa" || account_type == "microsoft" {
                            format!("Skin updated on Mojang for {name}.")
                        } else {
                            format!("Custom skin saved for {name}.")
                        };
                        self.notice_ok = true;
                    }
                    Err(e) => self.error = e,
                }
                Task::none()
            }
            Msg::Cancel => {
                if self.busy {
                    return Task::none();
                }
                self.open = false;
                self.clear_skin();
                self.error.clear();
                Task::none()
            }
        }
    }
}

fn load_skin(path: &Path) -> Result<Vec<u8>, String> {
    let img = ::image::open(path).map_err(|e| format!("Could not read image: {e}"))?.to_rgba8();
    if img.dimensions() != (64, 64) {
        let (w, h) = img.dimensions();
        return Err(format!("Skin must be a 64×64 PNG (this one is {w}×{h})."));
    }
    Ok(img.into_raw())
}

// ---------------------------------------------------------------------------
// Software 3D renderer: cuboids textured from the 64×64 skin, orthographic.
// ---------------------------------------------------------------------------

struct Face {
    corners: [[f32; 3]; 4],
    uv: [[f32; 2]; 4],
    normal: [f32; 3],
    shade: f32,
}

#[allow(clippy::too_many_arguments)]
fn add_box(faces: &mut Vec<Face>, x0: f32, x1: f32, y0: f32, y1: f32, z0: f32, z1: f32, ox: f32, oy: f32, w: f32, h: f32, d: f32) {
    // Regions inside the 64×64 texture, per Minecraft's box net layout.
    let top = (ox + d, oy, w, d);
    let bottom = (ox + d + w, oy, w, d);
    let right = (ox, oy + d, d, h);
    let front = (ox + d, oy + d, w, h);
    let left = (ox + d + w, oy + d, d, h);
    let back = (ox + d + w + d, oy + d, w, h);

    let face = |corners: [[f32; 3]; 4], normal: [f32; 3], shade: f32, r: (f32, f32, f32, f32)| Face {
        corners,
        uv: [[r.0, r.1 + r.3], [r.0 + r.2, r.1 + r.3], [r.0 + r.2, r.1], [r.0, r.1]],
        normal,
        shade,
    };

    faces.push(face(
        [[x0, y0, z1], [x1, y0, z1], [x1, y1, z1], [x0, y1, z1]],
        [0.0, 0.0, 1.0],
        1.0,
        front,
    ));
    faces.push(face(
        [[x1, y0, z0], [x0, y0, z0], [x0, y1, z0], [x1, y1, z0]],
        [0.0, 0.0, -1.0],
        0.8,
        back,
    ));
    faces.push(face(
        [[x0, y0, z0], [x0, y0, z1], [x0, y1, z1], [x0, y1, z0]],
        [-1.0, 0.0, 0.0],
        0.88,
        right,
    ));
    faces.push(face(
        [[x1, y0, z1], [x1, y0, z0], [x1, y1, z0], [x1, y1, z1]],
        [1.0, 0.0, 0.0],
        0.88,
        left,
    ));
    faces.push(face(
        [[x0, y1, z1], [x1, y1, z1], [x1, y1, z0], [x0, y1, z0]],
        [0.0, 1.0, 0.0],
        1.06,
        top,
    ));
    faces.push(face(
        [[x0, y0, z0], [x1, y0, z0], [x1, y0, z1], [x0, y0, z1]],
        [0.0, -1.0, 0.0],
        0.6,
        bottom,
    ));
}

fn build_faces(model: Model) -> Vec<Face> {
    let aw = if model == Model::Slim { 3.0 } else { 4.0 };
    let mut faces = Vec::with_capacity(72);

    let part = |faces: &mut Vec<Face>, x0: f32, x1: f32, y0: f32, y1: f32, z0: f32, z1: f32, ox: f32, oy: f32, w: f32, h: f32, d: f32, overlay: bool| {
        let grow = if overlay { 0.35 } else { 0.0 };
        add_box(
            faces,
            x0 - grow,
            x1 + grow,
            y0 - grow,
            y1 + grow,
            z0 - grow,
            z1 + grow,
            ox,
            oy,
            w,
            h,
            d,
        );
    };

    // Head + hat
    part(&mut faces, -4.0, 4.0, 24.0, 32.0, -4.0, 4.0, 0.0, 0.0, 8.0, 8.0, 8.0, false);
    part(&mut faces, -4.0, 4.0, 24.0, 32.0, -4.0, 4.0, 32.0, 0.0, 8.0, 8.0, 8.0, true);
    // Body + jacket
    part(&mut faces, -4.0, 4.0, 12.0, 24.0, -2.0, 2.0, 16.0, 16.0, 8.0, 12.0, 4.0, false);
    part(&mut faces, -4.0, 4.0, 12.0, 24.0, -2.0, 2.0, 16.0, 32.0, 8.0, 12.0, 4.0, true);
    // Right arm (character's right = -x)
    part(&mut faces, -4.0 - aw, -4.0, 12.0, 24.0, -2.0, 2.0, 40.0, 16.0, aw, 12.0, 4.0, false);
    part(&mut faces, -4.0 - aw, -4.0, 12.0, 24.0, -2.0, 2.0, 40.0, 32.0, aw, 12.0, 4.0, true);
    // Left arm
    part(&mut faces, 4.0, 4.0 + aw, 12.0, 24.0, -2.0, 2.0, 32.0, 48.0, aw, 12.0, 4.0, false);
    part(&mut faces, 4.0, 4.0 + aw, 12.0, 24.0, -2.0, 2.0, 48.0, 48.0, aw, 12.0, 4.0, true);
    // Right leg
    part(&mut faces, -4.0, 0.0, 0.0, 12.0, -2.0, 2.0, 0.0, 16.0, 4.0, 12.0, 4.0, false);
    part(&mut faces, -4.0, 0.0, 0.0, 12.0, -2.0, 2.0, 0.0, 32.0, 4.0, 12.0, 4.0, true);
    // Left leg
    part(&mut faces, 0.0, 4.0, 0.0, 12.0, -2.0, 2.0, 16.0, 48.0, 4.0, 12.0, 4.0, false);
    part(&mut faces, 0.0, 4.0, 0.0, 12.0, -2.0, 2.0, 0.0, 48.0, 4.0, 12.0, 4.0, true);
    faces
}

const FB_W: u32 = 320;
const FB_H: u32 = 480;

fn render_preview(skin: &[u8], model: Model, yaw: f32, pitch: f32) -> image::Handle {
    let faces = build_faces(model);
    let mut color = vec![[0.0f32; 4]; (FB_W * FB_H) as usize];
    let mut depth = vec![f32::NEG_INFINITY; (FB_W * FB_H) as usize];

    let (sy, cy) = yaw.sin_cos();
    let (sp, cp) = pitch.sin_cos();
    let scale = 12.8f32;
    let cx = FB_W as f32 * 0.5;
    let base_y = 440.0f32;
    let center_y = 16.0f32;

    let transform = |p: [f32; 3]| -> [f32; 3] {
        let x1 = p[0] * cy - p[2] * sy;
        let z1 = p[0] * sy + p[2] * cy;
        let y1 = p[1] - center_y;
        let y2 = y1 * cp - z1 * sp;
        let z2 = y1 * sp + z1 * cp;
        [x1, y2 + center_y, z2]
    };
    let rotate_normal = |n: [f32; 3]| -> [f32; 3] {
        let x1 = n[0] * cy - n[2] * sy;
        let z1 = n[0] * sy + n[2] * cy;
        let y2 = n[1] * cp - z1 * sp;
        let z2 = n[1] * sp + z1 * cp;
        [x1, y2, z2]
    };

    for face in &faces {
        let normal = rotate_normal(face.normal);
        if normal[2] <= 0.001 {
            continue;
        }
        let mut pts = [[0.0f32; 3]; 4]; // screen x, screen y, depth
        for i in 0..4 {
            let t = transform(face.corners[i]);
            pts[i] = [cx + t[0] * scale, base_y - t[1] * scale, t[2]];
        }
        let p = |i: usize| -> [f32; 2] { [pts[i][0], pts[i][1]] };
        let uvs = face.uv;
        let px_screen: [[f32; 2]; 4] = [p(0), p(1), p(2), p(3)];
        let edge = |a: [f32; 2], b: [f32; 2], px: f32, py: f32| -> f32 {
            (b[0] - a[0]) * (py - a[1]) - (b[1] - a[1]) * (px - a[0])
        };
        let tri_dir = |a: [f32; 2], b: [f32; 2], c: [f32; 2]| -> f32 {
            (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0])
        };
        let mut tri_area = [0.0f32; 2];
        for (ti, &(a, b, c)) in [(0, 1, 2), (0, 2, 3)].iter().enumerate() {
            tri_area[ti] = tri_dir(px_screen[a], px_screen[b], px_screen[c]);
        }

        let mut min_x = pts[0][0].min(pts[1][0]).min(pts[2][0]).min(pts[3][0]).floor().max(0.0) as i32;
        let mut max_x = pts[0][0].max(pts[1][0]).max(pts[2][0]).max(pts[3][0]).ceil().min((FB_W - 1) as f32) as i32;
        let mut min_y = pts[0][1].min(pts[1][1]).min(pts[2][1]).min(pts[3][1]).floor().max(0.0) as i32;
        let mut max_y = pts[0][1].max(pts[1][1]).max(pts[2][1]).max(pts[3][1]).ceil().min((FB_H - 1) as f32) as i32;
        if min_x < 0 { min_x = 0; }
        if min_y < 0 { min_y = 0; }
        if max_x >= FB_W as i32 { max_x = FB_W as i32 - 1; }
        if max_y >= FB_H as i32 { max_y = FB_H as i32 - 1; }
        if min_x > max_x || min_y > max_y {
            continue;
        }

        for py in min_y..=max_y {
            for px in min_x..=max_x {
                let fx = px as f32 + 0.5;
                let fy = py as f32 + 0.5;
                let mut hit: Option<(usize, f32, f32, f32)> = None;
                for (ti, &(a, b, c)) in [(0, 1, 2), (0, 2, 3)].iter().enumerate() {
                    let d = tri_area[ti];
                    if d.abs() < 1e-6 {
                        continue;
                    }
                    let w0 = edge(px_screen[b], px_screen[c], fx, fy) / d;
                    let w1 = edge(px_screen[c], px_screen[a], fx, fy) / d;
                    let w2 = edge(px_screen[a], px_screen[b], fx, fy) / d;
                    if w0 >= -0.001 && w1 >= -0.001 && w2 >= -0.001 {
                        hit = Some((ti, w0, w1, w2));
                        break;
                    }
                }
                let Some((ti, w0, w1, w2)) = hit else { continue };
                let (a, b, c) = if ti == 0 { (0, 1, 2) } else { (0, 2, 3) };
                let u = w0 * uvs[a][0] + w1 * uvs[b][0] + w2 * uvs[c][0];
                let v = w0 * uvs[a][1] + w1 * uvs[b][1] + w2 * uvs[c][1];
                let depth_val = w0 * pts[a][2] + w1 * pts[b][2] + w2 * pts[c][2];
                let idx = (py as u32 * FB_W + px as u32) as usize;
                if depth_val <= depth[idx] - 0.75 {
                    continue;
                }
                let tx = (u.floor() as i32).clamp(0, 63) as u32;
                let ty = (v.floor() as i32).clamp(0, 63) as u32;
                let ti_px = ((ty * 64 + tx) * 4) as usize;
                let alpha = skin[ti_px + 3] as f32 / 255.0;
                if alpha < 0.04 {
                    continue;
                }
                let r = (skin[ti_px] as f32 / 255.0) * face.shade;
                let g = (skin[ti_px + 1] as f32 / 255.0) * face.shade;
                let b = (skin[ti_px + 2] as f32 / 255.0) * face.shade;
                let dst = &mut color[idx];
                let inv = 1.0 - alpha;
                dst[0] = r * alpha + dst[0] * inv;
                dst[1] = g * alpha + dst[1] * inv;
                dst[2] = b * alpha + dst[2] * inv;
                dst[3] = alpha + dst[3] * inv;
                if alpha >= 0.5 && depth_val > depth[idx] {
                    depth[idx] = depth_val;
                }
            }
        }
    }

    // Downsample 2× (box filter, premultiplied) to 120×180.
    let ow = FB_W / 2;
    let oh = FB_H / 2;
    let mut out = vec![0u8; (ow * oh * 4) as usize];
    for y in 0..oh {
        for x in 0..ow {
            let mut r = 0.0f32;
            let mut g = 0.0f32;
            let mut b = 0.0f32;
            let mut a = 0.0f32;
            for dy in 0..2 {
                for dx in 0..2 {
                    let c = color[((y * 2 + dy) * FB_W + (x * 2 + dx)) as usize];
                    r += c[0];
                    g += c[1];
                    b += c[2];
                    a += c[3];
                }
            }
            r *= 0.25;
            g *= 0.25;
            b *= 0.25;
            a *= 0.25;
            let oi = ((y * ow + x) * 4) as usize;
            if a > 0.001 {
                out[oi] = ((r / a).clamp(0.0, 1.0) * 255.0).round() as u8;
                out[oi + 1] = ((g / a).clamp(0.0, 1.0) * 255.0).round() as u8;
                out[oi + 2] = ((b / a).clamp(0.0, 1.0) * 255.0).round() as u8;
                out[oi + 3] = (a.clamp(0.0, 1.0) * 255.0).round() as u8;
            }
        }
    }
    image::Handle::from_rgba(ow, oh, out)
}

pub fn modal(s: &State) -> Option<Element<'_, Message>> {
    if !s.open {
        return None;
    }
    let name = s.account.as_ref().map(|a| a.username.as_str()).unwrap_or("");
    let model_pill = |label: &'static str, on: bool, model: Model| -> Element<'static, Message> {
        let style: fn(&iced::Theme, button::Status) -> button::Style =
            if on { |t, st| theme::segment(true)(t, st) } else { theme::lx_button_ghost };
        button(text(label).size(12).font(theme::MEDIUM).color(if on { theme::ink_on(theme::brand()) } else { theme::TEXT }))
            .padding([6, 12])
            .style(style)
            .on_press(Message::Skin(Msg::Model(model)))
            .into()
    };

    let preview: Element<'_, Message> = match &s.preview {
        Some(h) => {
            let img: Element<'_, Message> = image(h.clone()).width(180).height(270).content_fit(iced::ContentFit::Contain).into();
            mouse_area(img)
                .on_press(Message::Skin(Msg::DragStart))
                .on_release(Message::Skin(Msg::DragEnd))
                .on_exit(Message::Skin(Msg::DragEnd))
                .on_move(|p: iced::Point| Message::Skin(Msg::DragMove(p.x, p.y)))
                .into()
        }
        None => container(text("").size(14)).width(180).height(270).into(),
    };

    let file_name = s
        .path
        .as_deref()
        .and_then(|p| Path::new(p).file_name())
        .map(|n| n.to_string_lossy().to_string())
        .unwrap_or_else(|| "No file selected".into());
    let change_btn: Element<'_, Message> = if s.busy {
        button(text("Change").size(13).font(theme::MEDIUM)).padding([8, 14]).style(theme::lx_button_ghost).into()
    } else {
        button(text("Change").size(13).font(theme::MEDIUM))
            .padding([8, 14])
            .style(theme::lx_button_ghost)
            .on_press(Message::Skin(Msg::Change))
            .into()
    };

    let side = column![
        row![
            container(text(file_name).size(12).color(theme::TEXT_MUTED)).width(Fill),
            change_btn,
        ]
        .spacing(10)
        .align_y(Alignment::Center)
        .width(Fill),
        row![
            model_pill("Classic", s.model == Model::Classic, Model::Classic),
            model_pill("Slim", s.model == Model::Slim, Model::Slim),
        ]
        .spacing(6),
        text("Drag to rotate").size(11).color(theme::TEXT_MUTED),
    ]
    .spacing(10)
    .width(Length::Fixed(300.0));

    let mut col = column![
        row![
            text("Change skin?").size(22).font(theme::BOLD).color(theme::TEXT),
            if name.is_empty() { text("").size(12) } else { text(format!("for {name}")).size(12).color(theme::TEXT_MUTED) },
        ]
        .spacing(8)
        .align_y(Alignment::Center),
        container(row![preview, side].spacing(24).align_y(Alignment::Center)).center_x(Fill),
    ]
    .spacing(12)
    .align_x(Alignment::Start);
    if !s.error.is_empty() {
        col = col.push(text(s.error.as_str()).size(13).color(theme::RED_SOFT));
    }
    let cancel: Element<'_, Message> = if s.busy {
        button(text("Cancel").size(14).font(theme::MEDIUM)).padding([9, 22]).style(theme::lx_button_ghost).into()
    } else {
        button(text("Cancel").size(14).font(theme::MEDIUM)).padding([9, 22]).style(theme::lx_button_ghost).on_press(Message::Skin(Msg::Cancel)).into()
    };
    let okay: Element<'_, Message> = if s.busy || s.preview.is_none() {
        button(text(if s.busy { "Uploading..." } else { "Okay" }).size(14).font(theme::BOLD).color(Color::BLACK)).padding([9, 22]).style(theme::white_button).into()
    } else {
        button(text("Okay").size(14).font(theme::BOLD).color(Color::BLACK)).padding([9, 22]).style(theme::white_button).on_press(Message::Skin(Msg::Okay)).into()
    };
    col = col.push(row![space::horizontal(), cancel, okay].spacing(10).width(Fill));
    let dismiss = (!s.busy).then(|| Message::Skin(Msg::Cancel));
    Some(settings::modal(container(col).width(Length::Fixed(560.0)), dismiss))
}

