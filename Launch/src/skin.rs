//! "Change skin" flow opened from the Accounts tab: pick a 64×64 PNG, spin the
//! 3D preview, then Okay uploads it to Mojang's official skin API (or Cancel backs out).
use crate::{icons, theme, Message};
use iced::widget::{button, column, container, image, mouse_area, row, scrollable, space, text, text_input};
use iced::{Alignment, Color, Element, Fill, Length, Task};
use serde::{Deserialize, Serialize};
use std::collections::BTreeMap;
use std::collections::hash_map::DefaultHasher;
use std::hash::{Hash, Hasher};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicU64, Ordering};

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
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

    fn label(self) -> &'static str {
        match self {
            Model::Classic => "Classic",
            Model::Slim => "Slim",
        }
    }
}

#[derive(Default, Serialize, Deserialize)]
struct SkinIndex {
    skins: Vec<SkinEntry>,
    #[serde(default)]
    worn: BTreeMap<String, WornSkin>,
}

#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
struct WornSkin {
    id: String,
    #[serde(default)]
    model: Model,
}

#[derive(Clone, Serialize, Deserialize)]
struct SkinEntry {
    id: String,
    name: String,
    model: Model,
    #[serde(default)]
    favorite: bool,
}

#[derive(Clone)]
struct PendingSkin {
    png: Vec<u8>,
    rgba: Vec<u8>,
    name: String,
    model: Model,
    favorite: bool,
    preview: image::Handle,
}

#[derive(Clone)]
struct SavedSkin {
    id: String,
    name: String,
    model: Model,
    favorite: bool,
    png: Vec<u8>,
    rgba: Vec<u8>,
    preview: image::Handle,
}

#[derive(Clone)]
struct SkinSave {
    id: String,
    png: Vec<u8>,
    name: String,
    model: Model,
    favorite: bool,
    worn_account: Option<String>,
}

#[derive(Debug, Clone)]
pub struct AppliedSkin {
    account_id: String,
    account_name: String,
    account_type: String,
    id: String,
    model: Model,
}

#[derive(Default)]
pub struct State {
    account: Option<leather_core::Account>,
    png: Option<Vec<u8>>,
    name: String,
    skin: Option<Vec<u8>>,
    model: Model,
    preview: Option<image::Handle>,
    yaw: f32,
    pitch: f32,
    target_yaw: f32,
    target_pitch: f32,
    dragging: bool,
    last_cursor: Option<(f32, f32)>,
    rendering: bool,
    render_dirty: bool,
    render_gen: u64,
    library: Vec<SavedSkin>,
    selected_id: Option<String>,
    pending: Option<PendingSkin>,
    modal_error: String,
    renaming: bool,
    rename_value: String,
    confirm_delete: bool,
    worn: Option<WornSkin>,
    pending_save: Option<SkinSave>,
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
    PendingInput(String),
    PendingFavorite,
    PendingModel(Model),
    PendingConfirm,
    PendingCancel,
    Select(String),
    Model(Model),
    StartRename,
    RenameInput(String),
    RenameSubmit,
    RenameCancel,
    ToggleFavorite,
    Delete,
    ConfirmDelete,
    CancelDelete,
    DragStart,
    DragEnd,
    DragMove(f32, f32),
    AnimTick,
    Rendered(u64, image::Handle),
    Okay,
    Uploaded(Result<AppliedSkin, String>),
    RetrySave,
    Cancel,
}

fn skins_dir(launcher_dir: &Path) -> PathBuf {
    launcher_dir.join("skins")
}

fn skin_id(png: &[u8]) -> String {
    let mut h = DefaultHasher::new();
    png.hash(&mut h);
    format!("{:016x}", h.finish())
}

fn valid_skin_id(id: &str) -> bool {
    id.len() == 16 && id.bytes().all(|b| b.is_ascii_hexdigit())
}

fn account_key(account: &leather_core::Account) -> String {
    if account.id.is_empty() {
        format!("{}:{}", account.account_type, account.uuid)
    } else {
        account.id.clone()
    }
}

fn decode_skin(png: &[u8]) -> Result<Vec<u8>, String> {
    let img = ::image::load_from_memory(png).map_err(|e| format!("Could not read image: {e}"))?.to_rgba8();
    if img.dimensions() != (64, 64) {
        let (w, h) = img.dimensions();
        return Err(format!("Skin must be a 64×64 PNG (this one is {w}×{h})."));
    }
    Ok(img.into_raw())
}

fn recovered_name(id: &str) -> String {
    format!("Recovered {}", &id[..8])
}

fn surviving_png_entries(dir: &Path) -> Vec<SkinEntry> {
    let Ok(entries) = std::fs::read_dir(dir) else { return Vec::new() };
    let mut recovered: Vec<SkinEntry> = Vec::new();
    for entry in entries.flatten() {
        let path = entry.path();
        if !path.extension().and_then(|e| e.to_str()).is_some_and(|e| e.eq_ignore_ascii_case("png")) {
            continue;
        }
        let Some(id) = path.file_stem().and_then(|s| s.to_str()) else { continue };
        if !valid_skin_id(id) || recovered.iter().any(|e| e.id == id) {
            continue;
        }
        let Ok(png) = std::fs::read(&path) else { continue };
        if decode_skin(&png).is_err() {
            continue;
        }
        recovered.push(SkinEntry {
            id: id.to_string(),
            name: recovered_name(id),
            model: Model::Classic,
            favorite: false,
        });
    }
    recovered.sort_by(|a, b| a.id.cmp(&b.id));
    recovered
}

fn merge_recovered(index: &mut SkinIndex, dir: &Path) {
    for entry in surviving_png_entries(dir) {
        if !index.skins.iter().any(|existing| existing.id == entry.id) {
            index.skins.push(entry);
        }
    }
}

enum IndexRead {
    Valid(SkinIndex),
    Missing,
    Unreadable(String),
}

fn read_index(dir: &Path) -> IndexRead {
    let path = dir.join("index.json");
    match std::fs::read_to_string(&path) {
        Err(e) if e.kind() == std::io::ErrorKind::NotFound => IndexRead::Missing,
        Err(e) => IndexRead::Unreadable(e.to_string()),
        Ok(text) => match serde_json::from_str::<SkinIndex>(&text) {
            Ok(index) => IndexRead::Valid(index),
            Err(e) => IndexRead::Unreadable(e.to_string()),
        },
    }
}

fn load_library(launcher_dir: &Path) -> Vec<SavedSkin> {
    let dir = skins_dir(launcher_dir);
    let mut index = match read_index(&dir) {
        IndexRead::Valid(index) => index,
        IndexRead::Missing | IndexRead::Unreadable(_) => SkinIndex::default(),
    };
    merge_recovered(&mut index, &dir);
    let mut skins: Vec<SavedSkin> = index
        .skins
        .into_iter()
        .filter(|e| valid_skin_id(&e.id))
        .filter_map(|e| {
            let png = std::fs::read(dir.join(format!("{}.png", e.id))).ok()?;
            let rgba = decode_skin(&png).ok()?;
            let preview = render_preview(&rgba, e.model, -0.35, 0.25);
            Some(SavedSkin { id: e.id, name: e.name, model: e.model, favorite: e.favorite, png, rgba, preview })
        })
        .collect();
    skins.sort_by_key(|s| !s.favorite);
    skins
}

fn load_worn(launcher_dir: &Path, account_id: &str) -> Option<WornSkin> {
    match read_index(&skins_dir(launcher_dir)) {
        IndexRead::Valid(index) => index.worn.get(account_id).cloned(),
        IndexRead::Missing | IndexRead::Unreadable(_) => None,
    }
}

fn load_index_for_update(dir: &Path) -> Result<SkinIndex, String> {
    let mut index = match read_index(dir) {
        IndexRead::Valid(index) => index,
        IndexRead::Missing => SkinIndex::default(),
        IndexRead::Unreadable(reason) => {
            return Err(format!(
                "The saved-skin index is unreadable ({reason}); refusing to overwrite it."
            ));
        }
    };
    merge_recovered(&mut index, dir);
    Ok(index)
}

static TEMP_COUNTER: AtomicU64 = AtomicU64::new(0);

fn atomic_replace(path: &Path, mut write: impl FnMut(&mut std::fs::File) -> std::io::Result<()>) -> std::io::Result<()> {
    let parent = path.parent().unwrap_or_else(|| Path::new("."));
    let name = path.file_name().and_then(|n| n.to_str()).unwrap_or("file");
    let seq = TEMP_COUNTER.fetch_add(1, Ordering::Relaxed);
    let tmp = parent.join(format!(".{name}.tmp-{}-{seq}", std::process::id()));
    let result = (|| {
        let mut file = std::fs::OpenOptions::new().write(true).create_new(true).open(&tmp)?;
        write(&mut file)?;
        file.sync_all()?;
        drop(file);
        std::fs::rename(&tmp, path)
    })();
    if result.is_err() {
        let _ = std::fs::remove_file(&tmp);
    }
    result
}

fn write_atomic(path: &Path, bytes: &[u8]) -> std::io::Result<()> {
    atomic_replace(path, |file| std::io::Write::write_all(file, bytes))
}

fn save_index(dir: &Path, index: &SkinIndex) -> Result<(), String> {
    std::fs::create_dir_all(dir).map_err(|e| format!("Could not create skins folder: {e}"))?;
    let json = serde_json::to_string_pretty(index).map_err(|e| format!("Could not save saved skins: {e}"))?;
    write_atomic(&dir.join("index.json"), json.as_bytes()).map_err(|e| format!("Could not save saved skins: {e}"))
}

fn edit_index(launcher_dir: &Path, f: impl FnOnce(&mut SkinIndex)) -> Result<(), String> {
    let dir = skins_dir(launcher_dir);
    let mut index = load_index_for_update(&dir)?;
    f(&mut index);
    save_index(&dir, &index)
}

fn save_skin(launcher_dir: &Path, save: &SkinSave) -> Result<(), String> {
    if !valid_skin_id(&save.id) {
        return Err("Invalid skin id.".into());
    }
    let dir = skins_dir(launcher_dir);
    let mut index = load_index_for_update(&dir)?;
    std::fs::create_dir_all(&dir).map_err(|e| format!("Could not create skins folder: {e}"))?;
    write_atomic(&dir.join(format!("{}.png", save.id)), &save.png)
        .map_err(|e| format!("Could not save skin file: {e}"))?;
    if let Some(entry) = index.skins.iter_mut().find(|e| e.id == save.id) {
        entry.name = save.name.clone();
        entry.model = save.model;
        entry.favorite = save.favorite;
    } else {
        index.skins.push(SkinEntry {
            id: save.id.clone(),
            name: save.name.clone(),
            model: save.model,
            favorite: save.favorite,
        });
    }
    if let Some(account_id) = &save.worn_account {
        index.worn.insert(
            account_id.clone(),
            WornSkin { id: save.id.clone(), model: save.model },
        );
    }
    save_index(&dir, &index)
}

fn wearing(worn: Option<&WornSkin>, selected_id: Option<&str>, model: Model) -> bool {
    matches!((worn, selected_id), (Some(w), Some(id)) if w.id == id && w.model == model)
}

fn provider_success_notice(account_name: &str, account_type: &str) -> String {
    if account_type == "msa" || account_type == "microsoft" {
        format!("Skin updated on Mojang for {account_name}.")
    } else {
        format!("Custom skin saved for {account_name}.")
    }
}

impl State {
    pub fn is_dragging(&self) -> bool {
        self.dragging
    }

    pub fn is_animating(&self) -> bool {
        self.skin.is_some() && (self.dragging || (self.target_yaw - self.yaw).abs() > 0.0005 || (self.target_pitch - self.pitch).abs() > 0.0005)
    }

    fn pending_for_active(&self) -> Option<&SkinSave> {
        let key = self.account.as_ref().map(account_key)?;
        self.pending_save.as_ref().filter(|p| p.worn_account.as_deref() == Some(key.as_str()))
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
        self.target_yaw = self.yaw;
        self.target_pitch = self.pitch;
        self.render_gen += 1;
        self.render_dirty = false;
        if let Some(skin) = &self.skin {
            let handle = render_preview(skin, self.model, self.yaw, self.pitch);
            self.preview = Some(handle);
        }
    }

    fn start_render(&mut self) -> Task<Message> {
        if self.rendering {
            self.render_dirty = true;
            return Task::none();
        }
        let Some(skin) = self.skin.clone() else { return Task::none() };
        self.rendering = true;
        self.render_dirty = false;
        self.render_gen += 1;
        let gen = self.render_gen;
        let model = self.model;
        let (yaw, pitch) = (self.yaw, self.pitch);
        Task::perform(
            async move { render_preview(&skin, model, yaw, pitch) },
            move |handle| Message::Skin(Msg::Rendered(gen, handle)),
        )
    }

    fn clear_skin(&mut self) {
        self.png = None;
        self.name.clear();
        self.skin = None;
        self.preview = None;
        self.selected_id = None;
        self.yaw = 0.0;
        self.pitch = 0.25;
        self.target_yaw = self.yaw;
        self.target_pitch = self.pitch;
        self.dragging = false;
        self.last_cursor = None;
        self.render_gen += 1;
        self.render_dirty = false;
        self.pending = None;
        self.modal_error.clear();
        self.renaming = false;
        self.rename_value.clear();
        self.confirm_delete = false;
    }

    fn select(&mut self, id: &str) -> bool {
        let Some(item) = self.library.iter().find(|x| x.id == id).cloned() else { return false };
        self.clear_skin();
        self.selected_id = Some(item.id);
        self.name = item.name;
        self.model = item.model;
        self.png = Some(item.png);
        self.skin = Some(item.rgba);
        self.yaw = -0.35;
        self.pitch = 0.25;
        self.target_yaw = self.yaw;
        self.target_pitch = self.pitch;
        self.preview = Some(item.preview);
        true
    }

    pub fn update(&mut self, msg: Msg, account: Option<&leather_core::Account>, discord_token: Option<&str>, launcher_dir: &Path) -> Task<Message> {
        match msg {
            Msg::Open => {
                if self.busy {
                    return Task::none();
                }
                self.notice.clear();
                self.error.clear();
                let Some(acc) = account.cloned() else { return Task::none() };
                let online = acc.account_type == "msa" || acc.account_type == "microsoft";
                if !online && discord_token.is_none() {
                    self.notice = "Sign in to Leather Network with Discord to change skins for offline accounts.".into();
                    self.notice_ok = false;
                    return Task::none();
                }
                let key = account_key(&acc);
                self.account = Some(acc);
                self.open = true;
                self.busy = false;
                self.library = load_library(launcher_dir);
                self.worn = load_worn(launcher_dir, &key);
                if let Some(p) = self.pending_save.as_ref().filter(|p| p.worn_account.as_deref() == Some(key.as_str())) {
                    self.worn = Some(WornSkin { id: p.id.clone(), model: p.model });
                }
                self.clear_skin();
                self.model = Model::Classic;
                if let Some(id) = self.worn.as_ref().map(|w| w.id.clone()) {
                    if self.library.iter().any(|s| s.id == id) {
                        self.select(&id);
                    }
                }
                Task::none()
            }
            Msg::Change => {
                if self.busy {
                    return Task::none();
                }
                self.notice.clear();
                self.error.clear();
                Self::pick_dialog()
            }
            Msg::Picked(Some(path)) => {
                self.error.clear();
                self.notice.clear();
                let png = match std::fs::read(&path) {
                    Ok(b) => b,
                    Err(e) => {
                        self.error = format!("Could not read skin file: {e}");
                        return Task::none();
                    }
                };
                match decode_skin(&png) {
                    Ok(skin) => {
                        let name = Path::new(&path)
                            .file_stem()
                            .map(|n| n.to_string_lossy().to_string())
                            .unwrap_or_else(|| "Skin".into());
                        let preview = render_preview(&skin, Model::Classic, -0.35, 0.25);
                        self.pending = Some(PendingSkin {
                            png,
                            rgba: skin,
                            name: name.chars().take(32).collect(),
                            model: Model::Classic,
                            favorite: false,
                            preview,
                        });
                        self.modal_error.clear();
                        self.renaming = false;
                        self.confirm_delete = false;
                        self.open = true;
                        return Task::batch([
                            iced::widget::operation::focus("skin-pending-name"),
                            iced::widget::operation::select_all("skin-pending-name"),
                        ]);
                    }
                    Err(e) => {
                        self.error = e;
                        self.open = true;
                    }
                }
                Task::none()
            }
            Msg::Picked(None) => Task::none(),
            Msg::PendingInput(value) => {
                if let Some(p) = &mut self.pending {
                    p.name = value.chars().take(32).collect();
                }
                self.modal_error.clear();
                Task::none()
            }
            Msg::PendingFavorite => {
                if let Some(p) = &mut self.pending {
                    p.favorite = !p.favorite;
                }
                Task::none()
            }
            Msg::PendingModel(model) => {
                if let Some(p) = &mut self.pending {
                    p.model = model;
                    p.preview = render_preview(&p.rgba, model, -0.35, 0.25);
                }
                Task::none()
            }
            Msg::PendingConfirm => {
                let Some(p) = self.pending.as_ref() else { return Task::none() };
                let name = p.name.trim().to_string();
                if name.is_empty() {
                    self.modal_error = "Skin name cannot be empty.".into();
                    return Task::none();
                }
                let Some(p) = self.pending.take() else { return Task::none() };
                let save = SkinSave {
                    id: skin_id(&p.png),
                    png: p.png.clone(),
                    name,
                    model: p.model,
                    favorite: p.favorite,
                    worn_account: None,
                };
                if let Err(e) = save_skin(launcher_dir, &save) {
                    self.pending = Some(p);
                    self.modal_error = e;
                    return Task::none();
                }
                self.library = load_library(launcher_dir);
                self.clear_skin();
                if self.select(&save.id) {
                    self.open = true;
                }
                self.error.clear();
                self.notice.clear();
                Task::none()
            }
            Msg::PendingCancel => {
                self.pending = None;
                self.modal_error.clear();
                Task::none()
            }
            Msg::Select(id) => {
                if self.busy {
                    return Task::none();
                }
                self.error.clear();
                self.notice.clear();
                if self.select(&id) {
                    self.open = true;
                }
                Task::none()
            }
            Msg::Model(model) => {
                if self.busy {
                    return Task::none();
                }
                self.model = model;
                self.refresh_preview();
                Task::none()
            }
            Msg::StartRename => {
                if self.busy {
                    return Task::none();
                }
                let Some(item) = self.selected_id.as_deref().and_then(|id| self.library.iter().find(|i| i.id == id)) else {
                    return Task::none();
                };
                self.renaming = true;
                self.rename_value = item.name.clone();
                self.confirm_delete = false;
                self.modal_error.clear();
                Task::batch([
                    iced::widget::operation::focus("skin-rename"),
                    iced::widget::operation::select_all("skin-rename"),
                ])
            }
            Msg::RenameInput(value) => {
                self.rename_value = value.chars().take(32).collect();
                self.modal_error.clear();
                Task::none()
            }
            Msg::RenameSubmit => {
                if !self.renaming || self.busy {
                    return Task::none();
                }
                let name = self.rename_value.trim().to_string();
                if name.is_empty() {
                    self.modal_error = "Skin name cannot be empty.".into();
                    return Task::none();
                }
                let Some(id) = self.selected_id.clone() else { return Task::none() };
                if let Err(e) = edit_index(launcher_dir, |index| {
                    if let Some(e) = index.skins.iter_mut().find(|e| e.id == id) {
                        e.name = name.clone();
                    }
                }) {
                    self.modal_error = e;
                    return Task::none();
                }
                if let Some(item) = self.library.iter_mut().find(|i| i.id == id) {
                    item.name = name.clone();
                }
                self.name = name;
                self.renaming = false;
                self.confirm_delete = false;
                self.modal_error.clear();
                self.error.clear();
                Task::none()
            }
            Msg::RenameCancel => {
                self.renaming = false;
                self.rename_value.clear();
                self.modal_error.clear();
                Task::none()
            }
            Msg::ToggleFavorite => {
                if self.busy {
                    return Task::none();
                }
                let Some(id) = self.selected_id.clone() else { return Task::none() };
                let Some(favorite) = self.library.iter().find(|i| i.id == id).map(|i| !i.favorite) else { return Task::none() };
                if let Err(e) = edit_index(launcher_dir, |index| {
                    if let Some(e) = index.skins.iter_mut().find(|e| e.id == id) {
                        e.favorite = favorite;
                    }
                }) {
                    self.error = e;
                    return Task::none();
                }
                if let Some(item) = self.library.iter_mut().find(|i| i.id == id) {
                    item.favorite = favorite;
                }
                self.library.sort_by_key(|s| !s.favorite);
                self.confirm_delete = false;
                self.error.clear();
                Task::none()
            }
            Msg::Delete => {
                if self.busy || self.selected_id.is_none() {
                    return Task::none();
                }
                self.confirm_delete = true;
                self.renaming = false;
                self.modal_error.clear();
                Task::none()
            }
            Msg::ConfirmDelete => {
                if self.busy {
                    return Task::none();
                }
                let Some(id) = self.selected_id.clone() else {
                    self.confirm_delete = false;
                    return Task::none();
                };
                let dir = skins_dir(launcher_dir);
                let mut index = match load_index_for_update(&dir) {
                    Ok(index) => index,
                    Err(e) => {
                        self.error = e;
                        self.confirm_delete = false;
                        return Task::none();
                    }
                };
                index.skins.retain(|e| e.id != id);
                if let Err(e) = std::fs::remove_file(dir.join(format!("{id}.png"))) {
                    if e.kind() != std::io::ErrorKind::NotFound {
                        self.error = format!("Could not delete skin file: {e}");
                        self.confirm_delete = false;
                        return Task::none();
                    }
                }
                let save_error = save_index(&dir, &index).err();
                self.library.retain(|s| s.id != id);
                self.clear_skin();
                match save_error {
                    Some(e) => self.error = e,
                    None => self.error.clear(),
                }
                self.notice.clear();
                if let Some(next) = self.library.first().map(|s| s.id.clone()) {
                    self.select(&next);
                }
                Task::none()
            }
            Msg::CancelDelete => {
                self.confirm_delete = false;
                Task::none()
            }
            Msg::DragStart => {
                self.dragging = true;
                self.target_yaw = self.yaw;
                self.target_pitch = self.pitch;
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
                    let prev = self.last_cursor.replace((x, y));
                    if let Some((lx, ly)) = prev {
                        self.target_yaw -= (x - lx) * 0.010;
                        self.target_pitch = (self.target_pitch + (y - ly) * 0.006).clamp(-0.5, 1.0);
                    }
                }
                Task::none()
            }
            Msg::AnimTick => {
                let dy = self.target_yaw - self.yaw;
                let dp = self.target_pitch - self.pitch;
                if dy.abs() < 0.0005 && dp.abs() < 0.0005 {
                    if self.yaw != self.target_yaw || self.pitch != self.target_pitch {
                        self.yaw = self.target_yaw;
                        self.pitch = self.target_pitch;
                        return self.start_render();
                    }
                    return Task::none();
                }
                self.yaw += dy * 0.3;
                self.pitch += dp * 0.3;
                self.start_render()
            }
            Msg::Rendered(gen, handle) => {
                self.rendering = false;
                if gen == self.render_gen {
                    self.preview = Some(handle);
                }
                if self.render_dirty {
                    return self.start_render();
                }
                Task::none()
            }
            Msg::Okay => {
                if self.busy {
                    return Task::none();
                }
                let Some(acc) = self.account.clone() else { return Task::none() };
                let Some(png) = self.png.clone() else { return Task::none() };
                let uploaded_model = self.model;
                let model = uploaded_model.key().to_string();
                let token = discord_token.map(str::to_string);
                let applied = AppliedSkin {
                    account_id: account_key(&acc),
                    account_name: acc.username.clone(),
                    account_type: acc.account_type.clone(),
                    id: skin_id(&png),
                    model: uploaded_model,
                };
                self.busy = true;
                self.error.clear();
                self.notice.clear();
                Task::perform(
                    async move {
                        if acc.account_type == "msa" || acc.account_type == "microsoft" {
                            leather_core::upload_minecraft_skin(&acc.uuid, &acc.account_type, &model, &png).await?;
                        } else {
                            let discord_token = token.ok_or_else(|| {
                                "Sign in to Leather Network with Discord first to set a custom skin for offline accounts."
                                    .to_string()
                            })?;
                            leather_core::upload_leather_skin(&acc.username, &acc.account_type, &discord_token, &model, &png).await?;
                        }
                        Ok(applied)
                    },
                    |r| Message::Skin(Msg::Uploaded(r)),
                )
            }
            Msg::Uploaded(result) => {
                self.busy = false;
                match result {
                    Ok(applied) => {
                        let provider_notice = provider_success_notice(&applied.account_name, &applied.account_type);
                        if self.account.as_ref().map(account_key).as_deref() == Some(applied.account_id.as_str()) {
                            self.worn = Some(WornSkin { id: applied.id.clone(), model: applied.model });
                        }
                        let skin_name = if self.name.is_empty() { applied.account_name.clone() } else { self.name.clone() };
                        let favorite = self.library.iter().find(|s| s.id == applied.id).is_some_and(|s| s.favorite);
                        let Some(png) = self.png.clone() else {
                            self.open = true;
                            self.error = "Skin applied, but the selected image was lost before saving it to your library.".into();
                            return Task::none();
                        };
                        let save = SkinSave {
                            id: applied.id.clone(),
                            png,
                            name: skin_name,
                            model: applied.model,
                            favorite,
                            worn_account: Some(applied.account_id.clone()),
                        };
                        match save_skin(launcher_dir, &save) {
                            Ok(()) => {
                                self.pending_save = None;
                                self.library = load_library(launcher_dir);
                                if self.account.as_ref().map(account_key).as_deref() == Some(applied.account_id.as_str()) {
                                    self.worn = load_worn(launcher_dir, &applied.account_id)
                                        .or(Some(WornSkin { id: applied.id.clone(), model: applied.model }));
                                }
                                self.clear_skin();
                                if self.library.iter().any(|s| s.id == applied.id) {
                                    self.select(&applied.id);
                                }
                                self.open = true;
                                self.notice = provider_notice;
                                self.notice_ok = true;
                                self.error.clear();
                            }
                            Err(e) => {
                                self.pending_save = Some(save);
                                self.open = true;
                                self.notice = provider_notice;
                                self.notice_ok = true;
                                self.error = format!("Skin applied, but could not save it to your library: {e}");
                            }
                        }
                    }
                    Err(e) => self.error = e,
                }
                Task::none()
            }
            Msg::RetrySave => {
                if self.busy {
                    return Task::none();
                }
                let Some(save) = self.pending_for_active().cloned() else { return Task::none() };
                match save_skin(launcher_dir, &save) {
                    Ok(()) => {
                        self.pending_save = None;
                        self.library = load_library(launcher_dir);
                        if let Some(key) = save.worn_account.as_deref() {
                            if self.account.as_ref().map(account_key).as_deref() == Some(key) {
                                self.worn = load_worn(launcher_dir, key)
                                    .or(Some(WornSkin { id: save.id.clone(), model: save.model }));
                            }
                        }
                        self.open = true;
                        self.error.clear();
                        if self.notice.is_empty() || !self.notice_ok {
                            self.notice = "Skin saved to your library.".into();
                            self.notice_ok = true;
                        }
                    }
                    Err(e) => self.error = format!("Could not save skin to your library: {e}"),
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

// shortcut: preview rasterizes on a background worker at 240x360 and is redrawn at most every
// 16 ms with smoothed drag rotation; move to a GPU renderer if a higher resolution or frame rate is needed.
const FB_W: u32 = 240;
const FB_H: u32 = 360;

fn render_preview(skin: &[u8], model: Model, yaw: f32, pitch: f32) -> image::Handle {
    let faces = build_faces(model);
    let mut color = vec![[0.0f32; 4]; (FB_W * FB_H) as usize];
    let mut depth = vec![f32::NEG_INFINITY; (FB_W * FB_H) as usize];

    let (sy, cy) = yaw.sin_cos();
    let (sp, cp) = pitch.sin_cos();
    let scale = 9.6f32;
    let cx = FB_W as f32 * 0.5;
    let base_y = 330.0f32;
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
        for (pt, corner) in pts.iter_mut().zip(face.corners) {
            let t = transform(corner);
            *pt = [cx + t[0] * scale, base_y - t[1] * scale, t[2]];
        }
        let uvs = face.uv;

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

        // Precompute linear barycentric weights per triangle so the inner loop only adds.
        let mut tri_ok = [false; 2];
        let mut tri_idx = [[0usize; 3]; 2];
        let mut w0_coef = [[0.0f32; 3]; 2]; // dx, dy, const
        let mut w1_coef = [[0.0f32; 3]; 2];
        for (ti, &(a, b, c)) in [(0usize, 1usize, 2usize), (0, 2, 3)].iter().enumerate() {
            let pa = [pts[a][0], pts[a][1]];
            let pb = [pts[b][0], pts[b][1]];
            let pc = [pts[c][0], pts[c][1]];
            let d = (pb[0] - pa[0]) * (pc[1] - pa[1]) - (pb[1] - pa[1]) * (pc[0] - pa[0]);
            if d.abs() < 1e-6 {
                continue;
            }
            let inv = 1.0 / d;
            tri_ok[ti] = true;
            tri_idx[ti] = [a, b, c];
            w0_coef[ti] = [
                -(pc[1] - pb[1]) * inv,
                (pc[0] - pb[0]) * inv,
                ((pc[1] - pb[1]) * pb[0] - (pc[0] - pb[0]) * pb[1]) * inv,
            ];
            w1_coef[ti] = [
                (pc[1] - pa[1]) * inv,
                (pa[0] - pc[0]) * inv,
                ((pa[1] - pc[1]) * pc[0] - (pa[0] - pc[0]) * pc[1]) * inv,
            ];
        }

        for py in min_y..=max_y {
            let fy = py as f32 + 0.5;
            let fx0 = min_x as f32 + 0.5;
            let mut cur_w0 = [w0_coef[0][0] * fx0 + w0_coef[0][1] * fy + w0_coef[0][2], w0_coef[1][0] * fx0 + w0_coef[1][1] * fy + w0_coef[1][2]];
            let mut cur_w1 = [w1_coef[0][0] * fx0 + w1_coef[0][1] * fy + w1_coef[0][2], w1_coef[1][0] * fx0 + w1_coef[1][1] * fy + w1_coef[1][2]];
            for px in min_x..=max_x {
                let mut hit: Option<(usize, usize, usize, f32, f32, f32)> = None;
                for (ti, (&ok, idx)) in tri_ok.iter().zip(tri_idx.iter()).enumerate() {
                    if !ok {
                        continue;
                    }
                    let w0 = cur_w0[ti];
                    let w1 = cur_w1[ti];
                    let w2 = 1.0 - w0 - w1;
                    if w0 >= -0.001 && w1 >= -0.001 && w2 >= -0.001 {
                        hit = Some((idx[0], idx[1], idx[2], w0, w1, w2));
                        break;
                    }
                }
                cur_w0[0] += w0_coef[0][0];
                cur_w0[1] += w0_coef[1][0];
                cur_w1[0] += w1_coef[0][0];
                cur_w1[1] += w1_coef[1][0];
                let Some((a, b, c, w0, w1, w2)) = hit else { continue };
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

    let mut out = vec![0u8; (FB_W * FB_H * 4) as usize];
    let (chunks, _) = out.as_chunks_mut::<4>();
    for (c, px) in color.iter().zip(chunks) {
        let a = c[3];
        if a > 0.001 {
            px[0] = ((c[0] / a).clamp(0.0, 1.0) * 255.0).round() as u8;
            px[1] = ((c[1] / a).clamp(0.0, 1.0) * 255.0).round() as u8;
            px[2] = ((c[2] / a).clamp(0.0, 1.0) * 255.0).round() as u8;
            px[3] = (a.clamp(0.0, 1.0) * 255.0).round() as u8;
        }
    }
    image::Handle::from_rgba(FB_W, FB_H, out)
}

fn short_name(name: &str) -> String {
    if name.chars().count() > 16 {
        format!("{}…", name.chars().take(15).collect::<String>())
    } else {
        name.to_string()
    }
}

pub fn view(s: &State) -> Element<'_, Message> {
    let account = s.account.as_ref().map_or("", |a| a.username.as_str());
    let model_pill = |label: &'static str, on: bool, model: Model| -> Element<'static, Message> {
        button(text(label).size(12).font(theme::MEDIUM))
            .padding([5, 16])
            .style(theme::segment(on))
            .on_press(Message::Skin(Msg::Model(model)))
            .into()
    };

    let current_name = if s.name.is_empty() { "Nothing selected".to_string() } else { short_name(&s.name) };
    let wearing_current = s.preview.is_some()
        && wearing(s.worn.as_ref(), s.selected_id.as_deref(), s.model);

    let selected_saved = s.selected_id.as_deref().and_then(|id| s.library.iter().find(|i| i.id == id));
    let mut title_row = row![text(current_name).size(16).font(theme::BOLD).color(theme::TEXT).wrapping(iced::widget::text::Wrapping::None)]
        .spacing(2)
        .align_y(Alignment::Center);
    if let Some(item) = selected_saved {
        let fav_color = if item.favorite { theme::brand() } else { theme::TEXT_MUTED };
        title_row = title_row
            .push(space::horizontal())
            .push(
                button(icons::pencil(14.0, theme::TEXT_MUTED))
                    .padding(6)
                    .style(theme::plain_icon_button)
                    .on_press(Message::Skin(Msg::StartRename)),
            )
            .push(
                button(icons::star(14.0, fav_color))
                    .padding(6)
                    .style(theme::plain_icon_button)
                    .on_press(Message::Skin(Msg::ToggleFavorite)),
            )
            .push(
                button(icons::trash(14.0, theme::TEXT_MUTED))
                    .padding(6)
                    .style(theme::plain_icon_button)
                    .on_press(Message::Skin(Msg::Delete)),
            );
    }
    let mut panel = column![title_row].spacing(10).width(Fill).height(Fill);
    if let Some(h) = &s.preview {
        let img: Element<'_, Message> = image(h.clone()).width(210).height(315).content_fit(iced::ContentFit::Contain).into();
        let model_track = container(
            row![
                model_pill("Classic", s.model == Model::Classic, Model::Classic),
                model_pill("Slim", s.model == Model::Slim, Model::Slim),
            ]
            .spacing(4),
        )
        .padding(3)
        .style(theme::segment_track);
        panel = panel
            .push(container(mouse_area(img).on_press(Message::Skin(Msg::DragStart))).width(Fill).align_x(Alignment::Center))
            .push(container(model_track).center_x(Fill));
    }
    if !s.notice.is_empty() {
        if s.notice_ok {
            panel = panel.push(
                container(
                    row![icons::check_circle(13.0, theme::GREEN), text(s.notice.as_str()).size(11).color(theme::GREEN)]
                        .spacing(6)
                        .align_y(Alignment::Center),
                )
                .center_x(Fill),
            );
        } else {
            panel = panel.push(container(text(s.notice.as_str()).size(11).color(theme::RED_SOFT).align_x(Alignment::Center)).center_x(Fill));
        }
    }
    if !s.error.is_empty() {
        panel = panel.push(container(text(s.error.as_str()).size(11).color(theme::RED_SOFT).align_x(Alignment::Center)).center_x(Fill));
    }
    if let Some(pending) = s.pending_for_active() {
        panel = panel.push(
            container(
                column![
                    text(format!("{} is applied but not saved locally.", short_name(&pending.name)))
                        .size(11)
                        .color(theme::RED_SOFT)
                        .align_x(Alignment::Center),
                    button(text("Retry save").size(11).font(theme::MEDIUM))
                        .padding([6, 12])
                        .style(theme::lx_button_ghost)
                        .on_press(Message::Skin(Msg::RetrySave)),
                ]
                .spacing(6)
                .align_x(Alignment::Center),
            )
            .center_x(Fill),
        );
    }
    let footer: Option<Element<'_, Message>> = if s.busy {
        Some(
            button(text("Applying...").size(14).font(theme::BOLD).color(Color::BLACK).center().width(Fill))
                .padding([9, 18])
                .width(Fill)
                .style(theme::white_button)
                .into(),
        )
    } else if s.preview.is_some() && !wearing_current {
        Some(
            button(text("Apply skin").size(14).font(theme::BOLD).color(Color::BLACK).center().width(Fill))
                .padding([9, 18])
                .width(Fill)
                .style(theme::white_button)
                .on_press(Message::Skin(Msg::Okay))
                .into(),
        )
    } else if wearing_current {
        Some(
            container(
                row![icons::check_circle(14.0, theme::GREEN), text("Wearing").size(12).font(theme::MEDIUM).color(theme::GREEN)]
                    .spacing(6)
                    .align_y(Alignment::Center),
            )
            .center_x(Fill)
            .into(),
        )
    } else {
        None
    };
    if let Some(footer) = footer {
        panel = panel
            .push(space::vertical())
            .push(container(space::horizontal().height(1)).width(Fill).style(theme::flat(Color { a: 0.06, ..theme::TEXT })))
            .push(container(footer).padding(iced::Padding { top: 14.0, ..Default::default() }));
    }

    let add_tile = container(
        column![
            icons::plus(28.0, if s.busy { theme::TEXT_MUTED } else { theme::TEXT }),
            text("Add skin").size(12).font(theme::MEDIUM).color(if s.busy { theme::TEXT_MUTED } else { theme::TEXT }),
        ]
        .spacing(10)
        .align_x(Alignment::Center),
    )
    .width(Length::Fixed(152.0))
    .height(Length::Fixed(225.0))
    .align_x(Alignment::Center)
    .align_y(Alignment::Center)
    .style(theme::inst_card(false, false));
    let mut cards: Vec<Element<'_, Message>> = vec![if s.busy {
        add_tile.into()
    } else {
        mouse_area(add_tile).on_press(Message::Skin(Msg::Change)).into()
    }];
    for item in &s.library {
        let selected = s.selected_id.as_deref() == Some(item.id.as_str());
        let worn = s.worn.as_ref().is_some_and(|w| w.id == item.id && w.model == item.model);
        let card = container(
            column![
                container(image(item.preview.clone()).width(100).height(150).content_fit(iced::ContentFit::Contain))
                    .width(Fill)
                    .height(160)
                    .align_x(Alignment::Center)
                    .align_y(Alignment::Center)
                    .style(theme::flat(Color { a: 0.25, ..Color::BLACK })),
                text(short_name(&item.name)).size(12).font(theme::MEDIUM).color(theme::TEXT),
                row![
                    icons::star(11.0, if item.favorite { theme::brand() } else { Color { a: 0.0, ..Color::WHITE } }),
                    text(item.model.label()).size(11).color(theme::TEXT_MUTED),
                    space::horizontal(),
                    if worn { text("Wearing").size(10).font(theme::BOLD).color(theme::GREEN) } else { text("").size(10) },
                ]
                .spacing(4)
                .align_y(Alignment::Center),
            ]
            .spacing(8),
        )
        .padding(10)
        .width(Length::Fixed(152.0))
        .style(theme::inst_card(selected, false));
        cards.push(mouse_area(card).on_press(Message::Skin(Msg::Select(item.id.clone()))).into());
    }

    let count = s.library.len();
    let count_line = match count {
        0 => "No saved skins yet".to_string(),
        1 => "1 saved skin".to_string(),
        n => format!("{n} saved skins"),
    };
    let grid: Element<'_, Message> = scrollable(
        container(row(cards).spacing(12).wrap().vertical_spacing(12))
            .padding(iced::Padding { right: 12.0, ..Default::default() }),
    )
    .style(theme::scroll)
    .height(Fill)
    .into();

    let back: Element<'_, Message> = if s.busy {
        button(text("Back").size(13).font(theme::MEDIUM)).padding([7, 12]).style(theme::lx_button_ghost).into()
    } else {
        button(text("Back").size(13).font(theme::MEDIUM))
            .padding([7, 12])
            .style(theme::lx_button_ghost)
            .on_press(Message::Skin(Msg::Cancel))
            .into()
    };

    let header = row![
        back,
        column![
            text("Skin changer").size(22).font(theme::BOLD).color(theme::TEXT),
            if account.is_empty() { text("").size(11) } else { text(format!("for {account}")).size(11).color(theme::TEXT_MUTED) },
        ]
        .spacing(2),
    ]
    .spacing(14)
    .align_y(Alignment::Center)
    .width(Fill);

    let library_col = column![
        text(count_line).size(12).color(theme::TEXT_MUTED),
        grid,
    ]
    .spacing(10)
    .width(Fill)
    .height(Fill);

    let body = row![
        container(panel).width(Length::Fixed(300.0)).height(Fill).padding(20).style(theme::setting_card),
        library_col,
    ]
    .spacing(20)
    .height(Fill);

    let page: Element<'_, Message> = container(column![header, body].spacing(18))
        .padding(28)
        .width(Fill)
        .height(Fill)
        .style(theme::app_background)
        .into();

    let dim = || theme::flat(Color { a: 0.7, ..Color::BLACK });
    let overlay: Option<Element<'_, Message>> = if let Some(p) = &s.pending {
        let preview: Element<'_, Message> = container(image(p.preview.clone()).width(130).height(195).content_fit(iced::ContentFit::Contain))
            .width(150)
            .height(215)
            .align_x(Alignment::Center)
            .align_y(Alignment::Center)
            .style(theme::flat(Color { a: 0.35, ..Color::BLACK }))
            .into();
        let pending_pill = |label: &'static str, on: bool, model: Model| -> Element<'static, Message> {
            let style: fn(&iced::Theme, button::Status) -> button::Style =
                if on { |t, st| theme::segment(true)(t, st) } else { theme::lx_button_ghost };
            button(text(label).size(12).font(theme::MEDIUM).color(if on { theme::ink_on(theme::brand()) } else { theme::TEXT }))
                .padding([6, 12])
                .style(style)
                .on_press(Message::Skin(Msg::PendingModel(model)))
                .into()
        };
        let fav_color = if p.favorite { theme::brand() } else { theme::TEXT_MUTED };
        let fav_label = if p.favorite { "Favorited" } else { "Favorite" };
        let mut fields = column![
            text("Skin name").size(11).font(theme::MEDIUM).color(theme::TEXT_MUTED),
            text_input("Skin name", &p.name)
                .id("skin-pending-name")
                .on_input(|v| Message::Skin(Msg::PendingInput(v)))
                .on_submit(Message::Skin(Msg::PendingConfirm))
                .size(13)
                .padding([9, 11])
                .style(theme::lx_input)
                .width(Fill),
            text("Model").size(11).font(theme::MEDIUM).color(theme::TEXT_MUTED),
            row![
                pending_pill("Classic", p.model == Model::Classic, Model::Classic),
                pending_pill("Slim", p.model == Model::Slim, Model::Slim),
            ]
            .spacing(6),
            button(row![icons::star(13.0, fav_color), text(fav_label).size(12).font(theme::MEDIUM).color(theme::TEXT)].spacing(6).align_y(Alignment::Center))
                .padding([8, 12])
                .style(theme::lx_button_ghost)
                .on_press(Message::Skin(Msg::PendingFavorite)),
        ]
        .spacing(9)
        .width(Fill);
        if !s.modal_error.is_empty() {
            fields = fields.push(text(s.modal_error.as_str()).size(12).color(theme::RED_SOFT));
        }
        let modal = column![
            text("Add skin").size(20).font(theme::BOLD).color(theme::TEXT),
            row![preview, fields].spacing(18).align_y(Alignment::Start),
            row![
                space::horizontal(),
                button(text("Cancel").size(13).font(theme::MEDIUM).color(theme::TEXT))
                    .padding([8, 16])
                    .style(theme::lx_button_ghost)
                    .on_press(Message::Skin(Msg::PendingCancel)),
                button(text("Save skin").size(13).font(theme::BOLD).color(Color::BLACK))
                    .padding([8, 18])
                    .style(theme::white_button)
                    .on_press(Message::Skin(Msg::PendingConfirm)),
            ]
            .spacing(8)
            .align_y(Alignment::Center),
        ]
        .spacing(18)
        .width(500);
        Some(
            container(container(modal).padding(24).style(theme::modal_card))
                .center(Fill)
                .style(dim())
                .into(),
        )
    } else if s.renaming {
        let mut modal = column![
            text("Rename skin").size(18).font(theme::BOLD).color(theme::TEXT),
            text_input("Skin name", &s.rename_value)
                .id("skin-rename")
                .on_input(|v| Message::Skin(Msg::RenameInput(v)))
                .on_submit(Message::Skin(Msg::RenameSubmit))
                .size(13)
                .padding([9, 11])
                .style(theme::lx_input)
                .width(Fill),
        ]
        .spacing(12)
        .width(360);
        if !s.modal_error.is_empty() {
            modal = modal.push(text(s.modal_error.as_str()).size(12).color(theme::RED_SOFT));
        }
        let modal = modal.push(
            row![
                space::horizontal(),
                button(text("Cancel").size(13).font(theme::MEDIUM).color(theme::TEXT))
                    .padding([8, 16])
                    .style(theme::lx_button_ghost)
                    .on_press(Message::Skin(Msg::RenameCancel)),
                button(text("Save").size(13).font(theme::BOLD).color(Color::BLACK))
                    .padding([8, 18])
                    .style(theme::white_button)
                    .on_press(Message::Skin(Msg::RenameSubmit)),
            ]
            .spacing(8)
            .align_y(Alignment::Center),
        );
        Some(
            container(container(modal).padding(22).style(theme::modal_card))
                .center(Fill)
                .style(dim())
                .into(),
        )
    } else if s.confirm_delete {
        let name = selected_saved.map_or_else(|| "this skin".to_string(), |i| short_name(&i.name));
        let modal = column![
            text("Delete skin?").size(18).font(theme::BOLD).color(theme::TEXT),
            text(format!("Remove \"{name}\" from your saved skins? This can't be undone.")).size(13).color(theme::TEXT_MUTED),
            row![
                space::horizontal(),
                button(text("Cancel").size(13).font(theme::MEDIUM).color(theme::TEXT))
                    .padding([8, 16])
                    .style(theme::lx_button_ghost)
                    .on_press(Message::Skin(Msg::CancelDelete)),
                button(text("Delete").size(13).font(theme::BOLD))
                    .padding([8, 18])
                    .style(theme::remove_button(true))
                    .on_press(Message::Skin(Msg::ConfirmDelete)),
            ]
            .spacing(8)
            .align_y(Alignment::Center),
        ]
        .spacing(16)
        .width(380);
        Some(
            container(container(modal).padding(22).style(theme::modal_card))
                .center(Fill)
                .style(dim())
                .into(),
        )
    } else {
        None
    };

    match overlay {
        Some(o) => iced::widget::stack![page, iced::widget::opaque(o)].into(),
        None => page,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn temp_dir(tag: &str) -> PathBuf {
        let dir = std::env::temp_dir().join(format!("leather-skin-{tag}-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(&dir).unwrap();
        dir
    }

    fn skin_png(pixel: [u8; 4]) -> Vec<u8> {
        let img = ::image::RgbaImage::from_pixel(64, 64, ::image::Rgba(pixel));
        let mut out = std::io::Cursor::new(Vec::new());
        ::image::DynamicImage::ImageRgba8(img)
            .write_to(&mut out, ::image::ImageFormat::Png)
            .unwrap();
        out.into_inner()
    }

    #[test]
    fn skin_ids_are_strict_hex() {
        assert!(valid_skin_id("0123456789abcdef"));
        assert!(!valid_skin_id("../secret"));
        assert!(!valid_skin_id("0123456789abcde"));
        assert!(!valid_skin_id("0123456789abcdeg"));
    }

    #[test]
    fn atomic_writes_preserve_existing_file_on_failure() {
        let dir = temp_dir("atomic");
        let target = dir.join("index.json");
        std::fs::write(&target, b"old").unwrap();
        let result = atomic_replace(&target, |file| {
            use std::io::Write;
            file.write_all(b"partial")?;
            Err(std::io::Error::new(std::io::ErrorKind::Other, "injected"))
        });
        assert!(result.is_err());
        assert_eq!(std::fs::read(&target).unwrap(), b"old");
        assert_eq!(std::fs::read_dir(&dir).unwrap().flatten().count(), 1);
        write_atomic(&target, b"new").unwrap();
        assert_eq!(std::fs::read(&target).unwrap(), b"new");
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn unreadable_index_is_not_overwritten_and_pngs_recover() {
        let dir = temp_dir("recover");
        let skins = skins_dir(&dir);
        std::fs::create_dir_all(&skins).unwrap();
        let png = skin_png([255, 0, 0, 255]);
        let id = skin_id(&png);
        write_atomic(&skins.join(format!("{id}.png")), &png).unwrap();
        std::fs::write(skins.join("index.json"), b"{broken").unwrap();

        let library = load_library(&dir);
        assert_eq!(library.len(), 1);
        assert_eq!(library[0].id, id);
        assert!(edit_index(&dir, |index| index.skins.clear()).is_err());
        assert_eq!(std::fs::read(skins.join("index.json")).unwrap(), b"{broken");
        let save = SkinSave {
            id: id.clone(),
            png: png.clone(),
            name: "Blocked".into(),
            model: Model::Classic,
            favorite: false,
            worn_account: Some("acct-a".into()),
        };
        assert!(save_skin(&dir, &save).is_err());
        assert_eq!(std::fs::read(skins.join("index.json")).unwrap(), b"{broken");
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn worn_state_is_per_account_and_tracks_uploaded_model() {
        let dir = temp_dir("worn");
        let png = skin_png([1, 2, 3, 255]);
        let id = skin_id(&png);
        save_skin(
            &dir,
            &SkinSave {
                id: id.clone(),
                png: png.clone(),
                name: "Classic look".into(),
                model: Model::Classic,
                favorite: false,
                worn_account: Some("acct-a".into()),
            },
        )
        .unwrap();
        assert_eq!(load_worn(&dir, "acct-a"), Some(WornSkin { id: id.clone(), model: Model::Classic }));
        assert_eq!(load_worn(&dir, "acct-b"), None);

        // Editing the shared library entry does not change what the provider acknowledged.
        save_skin(
            &dir,
            &SkinSave {
                id: id.clone(),
                png: png.clone(),
                name: "Classic look".into(),
                model: Model::Slim,
                favorite: true,
                worn_account: None,
            },
        )
        .unwrap();
        let worn_a = load_worn(&dir, "acct-a");
        assert_eq!(worn_a, Some(WornSkin { id: id.clone(), model: Model::Classic }));
        assert!(wearing(worn_a.as_ref(), Some(&id), Model::Classic));
        assert!(!wearing(worn_a.as_ref(), Some(&id), Model::Slim));
        assert!(!wearing(load_worn(&dir, "acct-b").as_ref(), Some(&id), Model::Classic));
        let index = load_index_for_update(&skins_dir(&dir)).unwrap();
        let entry = index.skins.iter().find(|entry| entry.id == id).unwrap();
        assert_eq!((entry.model, entry.favorite), (Model::Slim, true));

        let other_png = skin_png([9, 9, 9, 255]);
        let other_id = skin_id(&other_png);
        save_skin(
            &dir,
            &SkinSave {
                id: other_id.clone(),
                png: other_png,
                name: "Slim look".into(),
                model: Model::Slim,
                favorite: false,
                worn_account: Some("acct-b".into()),
            },
        )
        .unwrap();
        assert_eq!(load_worn(&dir, "acct-a"), Some(WornSkin { id, model: Model::Classic }));
        assert_eq!(load_worn(&dir, "acct-b"), Some(WornSkin { id: other_id, model: Model::Slim }));
        let _ = std::fs::remove_dir_all(&dir);
    }
}
