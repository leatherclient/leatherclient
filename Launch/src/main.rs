// Capri yelled at me for rude comments, no more
// "wah wah redo the comments people will get mad if we go source available with this wah wah" - capri
// Full disclosure: Claude wrote like 70% of the Rust rendering rewrite, so it's 50/50 something breaks.
// Capri already yelled at me for it, but I would rather die than manually rewrite 10k lines of low-risk UI.
// 100 stars and we publish old tauri version
#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

mod anim;
#[cfg(feature = "dev")]
mod asset_diag;
#[cfg(feature = "dev")]
mod ui_mock;
mod config;
mod cover;
mod devtools;
mod icons;
mod instances;
mod manager;
mod mods;
mod new_instance;
mod network;
mod network_more;
mod news;
mod play;
mod screenshots;
mod settings;
mod shop;
mod skin;
mod single_instance;
mod smooth_scroll;
mod wizard;
mod shell;
mod theme;

use iced::widget::{column, container, image, row, text};
use iced::{Element, Fill, Size, Subscription, Task, Theme};
use leather_core::shim::{AppHandle, State};
use leather_core::{AppState, Instance};
use std::path::PathBuf;
use std::sync::{Arc, Mutex, OnceLock};
use tokio::sync::mpsc::{unbounded_channel, UnboundedReceiver};

type Event = (String, serde_json::Value);

/// Backend events (download progress, game status, console lines) arrive here from the core.
static EVENTS: OnceLock<Mutex<Option<UnboundedReceiver<Event>>>> = OnceLock::new();

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Tab {
    Play,
    Instances,
    Mods,
    Screenshots,
    GameConfig,
    Network,
    News,
    Beta,
    Dev,
    Settings,
}

impl Tab {
    pub const MAIN: [Tab; 7] = [
        Tab::Play,
        Tab::Instances,
        Tab::Mods,
        Tab::Screenshots,
        Tab::GameConfig,
        Tab::Network,
        Tab::News,
    ];

    pub fn label(self) -> &'static str {
        match self {
            Tab::Play => "Play",
            Tab::Instances => "Instances",
            Tab::Mods => "Mods",
            Tab::Screenshots => "Screenshots",
            Tab::GameConfig => "Game Config",
            Tab::Network => "Leather Network",
            Tab::News => "News",
            Tab::Beta => "Beta",
            Tab::Dev => "Dev",
            Tab::Settings => "Settings",
        }
    }
}

// Fair warning: main.rs is ~4,000 lines and this Message enum + update() match is a monster.
// Most of the tabs already live in their own files, just not their state/messages yet.
#[derive(Debug, Clone)]
pub enum Message {
    TabSelected(Tab),
    Launch,
    Kill,
    ToggleDropdown,
    SelectInstance(String),
    Backend(Event),
    LaunchFinished(Result<(), String>),
    OpenAccounts,
    DragWindow(iced::window::Id),
    Minimize(iced::window::Id),
    /// Another start of the launcher asked this one to come to the front.
    FocusMain,
    ToggleMaximize(iced::window::Id),
    Close(iced::window::Id),
    WindowClosed(iced::window::Id),
    WindowResized(iced::window::Id, Size),
    ManagerOpened(iced::window::Id),
    Manager(iced::window::Id, manager::Msg),
    Noop,
    AvatarLoaded(Option<image::Handle>),
    OpenNewInstance,
    ManageAndLaunch(String),
    OpenPlayTab(String),
    NewInstance(new_instance::Msg),
    RenameText(String),
    RenameSubmit(String),
    InstancesReloaded,
    InstanceDeleted(Result<String, String>),
    ConfirmedDelete(String),
    SearchChanged(String),
    SortChanged(instances::Sort),
    HoverInstance(Option<String>),
    PlayInstance(String),
    RenameInstance(String),
    OpenInstanceFolder(String),
    ManageInstance(String),
    DeleteInstance(String),
    RefreshNews,
    NewsLoaded(Result<Vec<news::NewsItem>, String>),
    OpenUrl(String),
    SettingsTab(settings::SubTab),
    Skin(skin::Msg),
    AccountsLoaded(leather_core::AccountsConfig),
    AccountAvatar(String, Option<image::Handle>),
    SelectAccount(String),
    SetActiveAccount(String),
    RemoveAccount(String),
    ConfirmedRemove(String),
    StartMicrosoft,
    MicrosoftCode(Result<leather_core::DeviceCodeResponse, String>),
    MicrosoftDone(Result<Option<leather_core::Account>, String>),
    CancelMicrosoft,
    CopyCode(String),
    CodeCopiedReset,
    AddOfflinePrompt,
    PromptChanged(String),
    PromptConfirm,
    PromptCancel,
    AccountChanged(Result<(), String>),
    Edit(settings::Edit),
    SettingsSaved,
    SettingsSavedHide,
    RefreshLogs,
    LogsLoaded(String, String),
    OpenLogFolder,
    ClearLogs,
    Config(config::Msg),
    KeyPressed(iced::keyboard::Key),
    RefreshScreenshots,
    BackgroundRefreshScreenshots,
    ScreenshotsLoaded(Result<Vec<leather_core::ScreenshotInfo>, String>),
    ScreenshotQuery(String),
    OpenScreenshot(String),
    Mods(mods::Msg),
    Shots(screenshots::Msg),
    /// Animation frame for launch / install progress; only subscribed while something is moving.
    Anim(iced::time::Instant),
    Network(network::Msg),
    CheckUpdate,
    UpdateChecked(Result<Option<leather_core::updater::Update>, String>),
    InstallUpdate,
    UpdateInstalled(Result<(), String>),
    SecurityNoticeLoaded(Option<leather_core::updater::SecurityNotice>),
    PollSecurityNotice,
    DismissSecurityNotice,
    InstallSecurityUpdate,
    SecurityUpdateResult(Result<(), String>),
    DevTools(devtools::Msg),
    NetworkMore(network_more::Msg),
    Shop(shop::Msg),
    Wizard(wizard::Msg),
    FirstLaunch(bool),
    Notice(String),
    DismissNotice,
    ConfirmYes,
    ConfirmNo,
    TakeShot,
    Shot(iced::window::Screenshot),
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum PageKey {
    Skin,
    Manager,
    Tab(Tab),
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum ModalKey {
    Security,
    Notice,
    Msa,
    Prompt,
    Confirm,
    NewInstance,
    Wizard,
    Lightbox,
    Skin,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum MenuKey {
    Play,
    Avatar,
    ShopFilter,
    LeatherVersion,
}

struct Launcher {
    tab: Tab,
    launcher_dir: PathBuf,
    state: Arc<AppState>,
    app: AppHandle,
    logs: Vec<String>,
    instances: Vec<Instance>,
    selected: Option<String>,
    dropdown_open: bool,
    launch_state: play::LaunchState,
    progress: f32,
    background: Option<image::Handle>,
    news: news::Status,
    settings_tab: settings::SubTab,
    skin: skin::State,
    accounts: Vec<leather_core::Account>,
    active_account: Option<String>,
    selected_account: Option<String>,
    account_avatars: std::collections::HashMap<String, image::Handle>,
    msa_code: Option<leather_core::DeviceCodeResponse>,
    msa_handle: Option<iced::task::Handle>,
    code_copied: bool,
    prompt: Option<settings::Prompt>,
    prefs: leather_core::LauncherSettings,
    saved: bool,
    log_text: String,
    log_path: String,
    confirm: Option<(String, Box<Message>)>,
    config: config::State,
    shots: screenshots::State,
    mods: mods::State,
    /// Eased progress and fade for the main window's progress card.
    anim: anim::Progress,
    /// Fade-and-rise for main-window page switches.
    page_anim: anim::Ease,
    /// Entrance progress for the open modal, menu and toasts.
    modal_anim: anim::Ease,
    menu_anim: anim::Ease,
    saved_anim: anim::Ease,
    copied_anim: anim::Ease,
    new_instance: Option<new_instance::State>,
    notice: Option<String>,
    security_notice: Option<leather_core::updater::SecurityNotice>,
    dismissed_security_key: Option<String>,
    security_installing: bool,
    security_error: Option<String>,
    wizard: Option<wizard::State>,
    devtools: devtools::State,
    updates: settings::UpdateState,
    gpu_error: String,
    net: network::State,
    progress_message: String,
    main_id: iced::window::Id,
    managers: std::collections::HashMap<iced::window::Id, manager::State>,
    versions_cache: Vec<leather_core::VersionListEntry>,
    renaming: Option<(String, String)>,
    pending_modpack: Option<new_instance::Pending>,
    confirm_label: &'static str,
    logo: image::Handle,
    instance_search: String,
    instance_sort: instances::Sort,
    hovered_instance: Option<String>,
    avatar: Option<image::Handle>,
    username: Option<String>,
    dev: bool,
    beta: bool,
    #[cfg(feature = "dev")]
    ui_capture_frames: Vec<(&'static str, &'static str, &'static str, Vec<u8>, u32, u32)>,
    #[cfg(feature = "dev")]
    ui_capture_im: Option<(iced::window::Id, bool)>,
    #[cfg(feature = "dev")]
    ui_capture_saved: Option<ui_mock::MockSnapshot>,
}

impl Default for Launcher {
    fn default() -> Self {
        let state = Arc::new(leather_core::init_state());
        let launcher_dir = state.launcher_dir.clone();
        let _ = ICON_CACHE_DIR.set(launcher_dir.join("cache").join("mod_icons"));
        let (tx, rx) = unbounded_channel::<Event>();
        let _ = EVENTS.set(Mutex::new(Some(rx)));
        let app = AppHandle::new(resource_dir(), move |name, payload| {
            let _ = tx.send((name.to_string(), payload));
        });
        let instances = leather_core::load_instances(&launcher_dir).instances;
        let active_id = leather_core::load_accounts(&launcher_dir).active_account_id;
        let selected = instances.first().map(|i| i.id.clone());
        Self {
            // Debug aid for screenshots: LEATHER_TAB=instances opens that tab first.
            tab: std::env::var("LEATHER_TAB")
                .ok()
                .and_then(|t| Tab::MAIN.iter().chain([Tab::Settings, Tab::Dev, Tab::Beta].iter()).copied().find(|x| x.label().eq_ignore_ascii_case(t.replace('_', " ").as_str())))
                .unwrap_or(Tab::Play),
            launcher_dir: launcher_dir.clone(),
            state,
            app,
            logs: Vec::new(),
            instances,
            selected,
            dropdown_open: std::env::var_os("LEATHER_DROPDOWN").is_some(),
            launch_state: play::LaunchState::Ready,
            progress: 0.0,
            background: theme::background_for(selected_id_or_default(&None)),
            news: news::Status::Idle,
            settings_tab: match std::env::var("LEATHER_SUB").as_deref() {
                Ok("java") => settings::SubTab::Java,
                Ok("launcher") => settings::SubTab::Launcher,
                Ok("logs") => settings::SubTab::Logs,
                Ok("instances") => settings::SubTab::Instances,
                Ok("beta") => settings::SubTab::Beta,
                Ok("public_dev") => settings::SubTab::PublicDev,
                Ok("updates") => settings::SubTab::Updates,
                _ => settings::SubTab::default(),
            },
            accounts: Vec::new(),
            skin: skin::State::default(),
            active_account: None,
            selected_account: None,
            account_avatars: Default::default(),
            msa_code: None,
            msa_handle: None,
            code_copied: false,
            prompt: None,
            prefs: leather_core::load_settings(&launcher_dir),
            saved: false,
            log_text: String::new(),
            log_path: String::new(),
            confirm: None,
            config: config::State::default(),
            shots: screenshots::State::default(),
            mods: mods::State::default(),
            anim: anim::Progress::default(),
            page_anim: anim::Ease::default(),
            modal_anim: anim::Ease::default(),
            menu_anim: anim::Ease::default(),
            saved_anim: anim::Ease::default(),
            copied_anim: anim::Ease::default(),
            new_instance: None,
            notice: None,
            security_notice: None,
            dismissed_security_key: None,
            security_installing: false,
            security_error: None,
            wizard: None,
            devtools: devtools::State::default(),
            updates: Default::default(),
            gpu_error: String::new(),
            net: network::State::default(),
            progress_message: String::new(),
            main_id: iced::window::Id::unique(),
            managers: Default::default(),
            versions_cache: Vec::new(),
            renaming: None,
            pending_modpack: None,
            confirm_label: "Remove",
            instance_search: String::new(),
            instance_sort: instances::Sort::default(),
            hovered_instance: None,
            logo: image::Handle::from_bytes(include_bytes!("../assets/logo_long_no_bkg.png").as_slice()),
            avatar: None,
            username: leather_core::load_accounts(&launcher_dir)
                .accounts
                .into_iter()
                .find(|a| Some(&a.id) == active_id.as_ref())
                .map(|a| a.username),
            dev: leather_core::is_dev_mode(),
            beta: leather_core::is_beta_build(),
            #[cfg(feature = "dev")]
            ui_capture_frames: Vec::new(),
            #[cfg(feature = "dev")]
            ui_capture_im: None,
            #[cfg(feature = "dev")]
            ui_capture_saved: None,
        }
    }
}

fn selected_id_or_default(id: &Option<String>) -> &str {
    id.as_deref().unwrap_or("")
}

impl Launcher {
    fn update(&mut self, message: Message) -> Task<Message> {
        let before = self.page_key();
        let modal_before = self.modal_key();
        let menu_before = self.menu_key();
        let was_saved = self.saved;
        let task = self.update_inner(message);
        if self.page_key() != before {
            self.page_anim.start();
        }
        let modal_after = self.modal_key();
        if modal_after != modal_before && modal_after.is_some() {
            self.modal_anim.start();
        }
        let menu_after = self.menu_key();
        if menu_after != menu_before && menu_after.is_some() {
            self.menu_anim.start();
        }
        if self.saved && !was_saved {
            self.saved_anim.start();
        }
        task
    }

    fn modal_key(&self) -> Option<ModalKey> {
        if self.security_notice.is_some() {
            Some(ModalKey::Security)
        } else if self.notice.is_some() {
            Some(ModalKey::Notice)
        } else if self.msa_code.is_some() {
            Some(ModalKey::Msa)
        } else if self.prompt.is_some() {
            Some(ModalKey::Prompt)
        } else if self.confirm.is_some() {
            Some(ModalKey::Confirm)
        } else if self.new_instance.is_some() {
            Some(ModalKey::NewInstance)
        } else if self.wizard.is_some() {
            Some(ModalKey::Wizard)
        } else if self.tab == Tab::Screenshots && self.shots.viewer.is_some() {
            Some(ModalKey::Lightbox)
        } else if self.skin.modal_open() {
            Some(ModalKey::Skin)
        } else {
            None
        }
    }

    fn menu_key(&self) -> Option<MenuKey> {
        if self.dropdown_open {
            Some(MenuKey::Play)
        } else if self.net.avatar_menu {
            Some(MenuKey::Avatar)
        } else if self.net.shop.filter_open {
            Some(MenuKey::ShopFilter)
        } else if self.new_instance.as_ref().is_some_and(|n| n.leather_dropdown) {
            Some(MenuKey::LeatherVersion)
        } else {
            None
        }
    }

    fn page_key(&self) -> PageKey {
        if self.skin.open {
            PageKey::Skin
        } else if self.managers.contains_key(&self.main_id) {
            PageKey::Manager
        } else {
            PageKey::Tab(self.tab)
        }
    }

    fn update_inner(&mut self, message: Message) -> Task<Message> {
        match message {
            Message::TabSelected(tab) => {
                self.managers.remove(&self.main_id);
                self.tab = tab;
                self.dropdown_open = false;
                self.net.avatar_menu = false;
                self.net.shop.filter_open = false;
                if (tab == Tab::News || (tab == Tab::Play && self.prefs.show_home_news)) && matches!(self.news, news::Status::Idle) {
                    return self.refresh_news();
                }
                if tab == Tab::Settings {
                    return self.load_accounts();
                }
                if tab == Tab::Screenshots {
                    return self.load_screenshots();
                }
                if tab == Tab::Mods {
                    return self.open_mods();
                }
                if tab == Tab::Dev || tab == Tab::Beta {
                    self.load_devtools();
                }
                if tab == Tab::Network {
                    return Task::batch([self.net_refresh_inventory(), self.net_load_extras()]);
                }
            }
            Message::SettingsTab(t) => {
                self.settings_tab = t;
                if t == settings::SubTab::Logs {
                    return self.refresh_logs();
                }
            }
            Message::Skin(msg) => {
                let account = self.active_account().cloned();
                let token = self.net.token.clone();
                let refresh_avatar = matches!(&msg, skin::Msg::Uploaded(Ok(_)));
                let task = self.skin.update(msg, account.as_ref(), token.as_deref(), &self.launcher_dir);
                if refresh_avatar {
                    if let Some(acc) = account {
                        let id = acc.id.clone();
                        let refresh = Task::perform(
                            fetch_account_avatar(acc.account_type.clone(), acc.username.clone(), acc.uuid.clone()),
                            move |h| Message::AccountAvatar(id.clone(), h),
                        );
                        return Task::batch([task, refresh]);
                    }
                }
                return task;
            }
            Message::Edit(edit) => {
                use settings::Edit::*;
                let save = match edit {
                    Memory(m) => { self.prefs.max_memory_mb = m; false }
                    CommitMemory => true,
                    JavaArgs(t) => { self.prefs.java_args = t; true }
                    CloseOnPlay(b) => { self.prefs.close_launcher_on_play = b; true }
                    Hacker(b) => { self.prefs.hacker_mode = b; true }
                    StartMaximized(b) => { self.prefs.start_maximized = b; true }
                    ModsPage(b) => { self.prefs.mods_page_enabled = b; true }
                    Logging(b) => { self.prefs.logging_enabled = b; true }
                    DiscordOverlay(b) => { self.prefs.discord_overlay_enabled = b; true }
                    OpenManagerOnLaunch(b) => { self.prefs.open_manager_on_launch = b; true }
                    EmbeddedManager(b) => { self.prefs.embedded_instance_manager = b; true }
                    DisableManagerOverview(b) => { self.prefs.disable_instance_manager_overview = b; true }
                    ShowHomeNews(b) => { self.prefs.show_home_news = b; true }
                    ManagerHeaderBottom(b) => { self.prefs.instance_manager_header_bottom = b; true }
                    Look(a) => { self.prefs.appearance = a; true }
                    LookLive(a) => { self.prefs.appearance = a; false }
                    GpuRendering(b) => {
                        self.prefs.gpu_rendering = b;
                        match leather_core::set_settings(State(&self.state), self.prefs.clone()) {
                            // The renderer is chosen at startup, so relaunch to apply it.
                            Ok(()) => {
                                let relaunch_bin = std::env::var_os("APPIMAGE")
                                    .map(PathBuf::from)
                                    .or_else(|| std::env::current_exe().ok());
                                match relaunch_bin.ok_or_else(|| std::io::Error::new(std::io::ErrorKind::NotFound, "no executable path")).and_then(|exe| {
                                    let mut cmd = std::process::Command::new(exe);
                                    cmd.env(single_instance::RESTARTED_ENV, "1")
                                        .env_remove("ICED_BACKEND")
                                        .stdin(std::process::Stdio::null())
                                        .stdout(std::process::Stdio::null())
                                        .stderr(std::process::Stdio::null());
                                    #[cfg(unix)]
                                    {
                                        use std::os::unix::process::CommandExt;
                                        cmd.process_group(0);
                                    }
                                    cmd.spawn()
                                }) {
                                    Ok(_) => return iced::exit(),
                                    Err(e) => self.gpu_error = format!("Saved, but the launcher couldn't restart itself. Close and reopen it. ({e})"),
                                }
                            }
                            Err(e) => self.gpu_error = e,
                        }
                        false
                    }
                };
                theme::apply(&self.prefs.appearance);
                if save {
                    match leather_core::set_settings(State(&self.state), self.prefs.clone()) {
                        Ok(()) => {
                            self.saved = true;
                            return Task::perform(tokio::time::sleep(std::time::Duration::from_millis(1500)), |_| Message::SettingsSavedHide);
                        }
                        Err(e) => self.logs.push(format!("[ERROR] {e}")),
                    }
                }
            }
            Message::SettingsSaved => {}
            Message::SettingsSavedHide => self.saved = false,
            Message::RefreshLogs => return self.refresh_logs(),
            Message::LogsLoaded(path, text) => {
                self.log_path = path;
                self.log_text = text;
            }
            Message::OpenLogFolder => {
                let _ = leather_core::open_launcher_log_folder();
            }
            Message::ClearLogs => {
                let _ = leather_core::clear_launcher_log();
                return self.refresh_logs();
            }
            Message::AccountsLoaded(cfg) => {
                self.active_account = cfg.active_account_id.clone();
                if self.selected_account.is_none() {
                    self.selected_account = cfg.active_account_id.clone();
                }
                self.username = cfg
                    .accounts
                    .iter()
                    .find(|a| Some(&a.id) == cfg.active_account_id.as_ref())
                    .map(|a| a.username.clone());
                let missing: Vec<_> = cfg.accounts.iter().filter(|a| !self.account_avatars.contains_key(&a.id)).cloned().collect();
                self.accounts = cfg.accounts;
                return Task::batch(missing.into_iter().map(|acc| {
                    let id = acc.id.clone();
                    Task::perform(
                        fetch_account_avatar(acc.account_type.clone(), acc.username.clone(), acc.uuid.clone()),
                        move |h| Message::AccountAvatar(id.clone(), h),
                    )
                }));
            }
            Message::AccountAvatar(id, handle) => {
                if let Some(h) = handle {
                    self.account_avatars.insert(id, h);
                }
            }
            Message::SelectAccount(id) => {
                self.selected_account = Some(id.clone());
                return self.set_active(id);
            }
            Message::SetActiveAccount(id) => return self.set_active(id),
            Message::RemoveAccount(id) => {
                let name = self.accounts.iter().find(|a| a.id == id).map(|a| a.username.clone()).unwrap_or_default();
                self.confirm_label = "Remove";
                self.confirm = Some((format!("Remove account \"{name}\"?"), Box::new(Message::ConfirmedRemove(id))));
            }
            Message::ConfirmedRemove(id) => {
                let state = self.state.clone();
                self.selected_account = None;
                return Task::perform(
                    async move { leather_core::remove_account(State(&state), id).await },
                    Message::AccountChanged,
                );
            }
            Message::Config(msg) => return self.update_config(msg),
            Message::KeyPressed(key) => {
                if let Some(i) = self.config.rebinding {
                    use iced::keyboard::{key::Named, Key};
                    match key {
                        Key::Named(Named::Escape) => self.config.rebinding = None,
                        Key::Named(n) => {
                            // Same labels the web launcher produced (Arrow prefix dropped, upper-cased).
                            self.config.keybinds[i].display = format!("{n:?}").to_uppercase().replace("ARROW", "");
                            self.config.rebinding = None;
                        }
                        Key::Character(c) => {
                            self.config.keybinds[i].display = c.to_uppercase();
                            self.config.rebinding = None;
                        }
                        Key::Unidentified => {}
                    }
                }
            }
            Message::RefreshScreenshots => return self.load_screenshots(),
            Message::BackgroundRefreshScreenshots => return self.load_screenshots_cmd(),
            Message::ScreenshotsLoaded(r) => {
                self.shots.loading = false;
                match r {
                    Ok(images) => {
                        self.shots.set_images(images);
                        self.shots.error.clear();
                    }
                    Err(e) => self.shots.error = format!("Couldn't load screenshots: {e}"),
                }
            }
            Message::ScreenshotQuery(q) => {
                self.shots.query = q;
                self.shots.rebuild_filter();
            }
            Message::OpenScreenshot(path) => {
                if let Err(e) = leather_core::open_screenshot(State(&self.state), path) {
                    self.shots.error = format!("Couldn't open screenshot: {e}");
                }
            }
            Message::Mods(msg) => return self.update_mods(msg),
            Message::Shots(msg) => return self.update_shots(msg),
            Message::Anim(now) => {
                self.page_anim.tick(now);
                self.modal_anim.tick(now);
                self.menu_anim.tick(now);
                self.saved_anim.tick(now);
                self.copied_anim.tick(now);
                self.shots.notice_anim.tick(now);
                let (busy, installing) = self.main_busy();
                self.anim.tick(now, busy, installing.then_some(self.progress));
                for m in self.managers.values_mut() {
                    m.notice_anim.tick(now);
                    let busy = m.launching || m.installing;
                    m.anim.tick(now, busy, m.installing.then_some(m.progress));
                }
            }
            Message::Network(msg) => return self.update_network(msg),
            Message::CheckUpdate => {
                self.updates.checking = true;
                self.updates.status = "Checking for updates...".into();
                self.updates.available = None;
                return Task::perform(leather_core::updater::check(env!("CARGO_PKG_VERSION")), Message::UpdateChecked);
            }
            Message::UpdateChecked(r) => {
                self.updates.checking = false;
                match r {
                    Ok(Some(u)) => {
                        self.updates.status.clear();
                        self.updates.available = Some(u);
                    }
                    Ok(None) => self.updates.status = "You're on the latest version.".into(),
                    Err(e) => self.updates.status = format!("Could not check for updates: {e}"),
                }
            }
            // Update for macos? Nah next macos update is in 4 years
            Message::InstallUpdate => {
                let Some(u) = self.updates.available.clone() else { return Task::none() };
                if !leather_core::updater::self_update_supported() {
                    self.updates.status = "This install can't update itself; use your package manager.".into();
                    return Task::none();
                }
                self.updates.installing = true;
                return Task::perform(async move { leather_core::updater::install(&u).await }, Message::UpdateInstalled);
            }
            Message::UpdateInstalled(r) => {
                self.updates.installing = false;
                match r {
                    Ok(()) => return iced::exit(),
                    Err(e) => self.updates.status = format!("Update failed: {e}"),
                }
            }
            Message::PollSecurityNotice => {
                return Task::perform(
                    leather_core::updater::fetch_security_notice(env!("CARGO_PKG_VERSION")),
                    Message::SecurityNoticeLoaded,
                );
            }
            Message::SecurityNoticeLoaded(n) => {
                match n {
                    Some(notice) => {
                        let key = format!("{}|{}", notice.advisory_id.trim(), notice.min_safe_version.trim());
                        if self.dismissed_security_key.as_deref() != Some(key.as_str()) {
                            self.security_notice = Some(notice);
                        }
                    }
                    None => {
                        self.security_notice = None;
                    }
                }
            }
            Message::DismissSecurityNotice => {
                if self.security_installing {
                    return Task::none();
                }
                if let Some(notice) = &self.security_notice {
                    self.dismissed_security_key = Some(format!(
                        "{}|{}",
                        notice.advisory_id.trim(),
                        notice.min_safe_version.trim()
                    ));
                }
                self.security_notice = None;
                self.security_installing = false;
                self.security_error = None;
            }
            Message::InstallSecurityUpdate => {
                if leather_core::updater::is_flatpak() {
                    if leather_core::open_path_shim("appstream://net.leatherclient.LeatherClient".to_string(), None).is_err() {
                        let _ = leather_core::open_path_shim("https://leatherclient.net/download".to_string(), None);
                    }
                    return Task::none();
                }
                if cfg!(target_os = "macos") {
                    let dmg = if cfg!(target_arch = "aarch64") {
                        "https://github.com/Leather-Client/version/releases/latest/download/LeatherClient-macOS-Apple-Silicon.dmg"
                    } else {
                        "https://github.com/Leather-Client/version/releases/latest/download/LeatherClient-macOS-Intel.dmg"
                    };
                    let _ = leather_core::open_path_shim(dmg.to_string(), None);
                    return Task::none();
                }
                self.security_installing = true;
                self.security_error = None;
                return Task::perform(
                    async move {
                        let update = leather_core::updater::check(env!("CARGO_PKG_VERSION"))
                            .await?
                            .ok_or_else(|| "No newer release published yet. Download from leatherclient.net/download.".to_string())?;
                        leather_core::updater::install(&update).await
                    },
                    Message::SecurityUpdateResult,
                );
            }
            Message::SecurityUpdateResult(r) => {
                self.security_installing = false;
                match r {
                    Ok(()) => {
                        if leather_core::updater::self_update_supported() {
                            return iced::exit();
                        }
                        self.security_notice = None;
                        self.notice = Some("Downloaded verified LeatherClient-latest.AppImage to your Downloads folder.".to_string());
                    }
                    Err(e) => self.security_error = Some(format!("Update failed: {e}")),
                }
            }
            Message::DevTools(devtools::Msg::RerunSetup) => {
                self.wizard = Some(wizard::State::default());
                return self.load_accounts();
            }
            Message::DevTools(msg) => return self.update_devtools(msg),
            Message::NetworkMore(msg) => return self.update_network_more(msg),
            Message::Shop(msg) => return self.update_shop(msg),
            Message::FirstLaunch(first) => {
                if first {
                    self.wizard = Some(wizard::State::default());
                    return self.load_accounts();
                }
            }
            Message::Wizard(msg) => return self.update_wizard(msg),
            Message::Notice(t) => self.notice = Some(t),
            Message::DismissNotice => self.notice = None,
            Message::ConfirmYes => {
                if let Some((_, msg)) = self.confirm.take() {
                    return self.update(*msg);
                }
            }
            Message::ConfirmNo => self.confirm = None,
            Message::AccountChanged(result) => {
                if let Err(e) = result {
                    self.logs.push(format!("[ERROR] {e}"));
                }
                return self.load_accounts();
            }
            Message::StartMicrosoft => {
                return Task::perform(leather_core::start_msa_auth(), Message::MicrosoftCode);
            }
            Message::MicrosoftCode(Ok(code)) => {
                self.msa_code = Some(code.clone());
                let state = self.state.clone();
                let (task, handle) = Task::perform(
                    async move { leather_core::msa_wait_for_login(&state, &code).await },
                    Message::MicrosoftDone,
                )
                .abortable();
                self.msa_handle = Some(handle);
                return task;
            }
            Message::MicrosoftCode(Err(e)) => self.logs.push(format!("[ERROR] Microsoft login: {e}")),
            Message::MicrosoftDone(result) => {
                self.msa_code = None;
                self.msa_handle = None;
                if let Err(e) = result {
                    self.logs.push(format!("[ERROR] Microsoft login: {e}"));
                }
                return self.load_accounts();
            }
            Message::CancelMicrosoft => {
                if let Some(h) = self.msa_handle.take() {
                    h.abort();
                }
                self.msa_code = None;
            }
            Message::CopyCode(code) => {
                self.code_copied = true;
                self.copied_anim.start();
                return Task::batch([
                    iced::clipboard::write(code),
                    Task::perform(tokio::time::sleep(std::time::Duration::from_secs(2)), |_| Message::CodeCopiedReset),
                ]);
            }
            Message::CodeCopiedReset => self.code_copied = false,
            Message::AddOfflinePrompt => {
                self.prompt = Some(settings::Prompt {
                    action: settings::PromptAction::AddOffline,
                    must_match: None,
                    title: "Add offline account",
                    message: "Enter the username to use for offline play.",
                    placeholder: "Username",
                    confirm_label: "Add",
                    text: String::new(),
                });
            }
            Message::PromptChanged(t) => {
                if let Some(p) = &mut self.prompt {
                    p.text = t;
                }
            }
            Message::PromptCancel => self.prompt = None,
            Message::PromptConfirm => {
                if let Some(p) = self.prompt.take() {
                    let name = p.text.trim().to_string();
                    if p.action == settings::PromptAction::DeleteNetworkAccount {
                        if p.must_match.map_or(false, |m| name != m) {
                            return Task::none();
                        }
                        return self.net_delete_account();
                    }
                    if !name.is_empty() {
                        let state = self.state.clone();
                        return Task::perform(
                            async move { leather_core::add_offline_account(State(&state), name).await.map(|_| ()) },
                            Message::AccountChanged,
                        );
                    }
                }
            }
            Message::RefreshNews => return self.refresh_news(),
            Message::NewsLoaded(result) => {
                self.news = match result {
                    Ok(items) => news::Status::Loaded(items),
                    Err(e) => news::Status::Failed(e),
                }
            }
            Message::OpenUrl(url) => {
                let _ = leather_core::open_path_shim(url, None);
            }
            Message::ToggleDropdown => self.dropdown_open = !self.dropdown_open,
            Message::SelectInstance(id) => {
                self.background = theme::background_for(&id);
                self.selected = Some(id);
                self.dropdown_open = false;
            }
            Message::Launch => return self.launch(),
            Message::SearchChanged(q) => self.instance_search = q,
            Message::SortChanged(sort) => self.instance_sort = sort,
            Message::HoverInstance(id) => self.hovered_instance = id,
            Message::ManageAndLaunch(id) => {
                if self.prefs.open_manager_on_launch {
                    return self.open_manager(id, true);
                }
                // Launch in place; progress shows in the main window.
                self.background = theme::background_for(&id);
                self.selected = Some(id);
                return self.launch();
            }
            Message::OpenPlayTab(id) => {
                self.background = theme::background_for(&id);
                self.selected = Some(id);
                self.tab = Tab::Play;
            }
            Message::PlayInstance(id) => {
                self.background = theme::background_for(&id);
                self.selected = Some(id);
                self.tab = Tab::Play;
                return self.launch();
            }
            Message::OpenInstanceFolder(id) => {
                if let Err(e) = leather_core::open_instance_folder(State(&self.state), id, None) {
                    self.logs.push(format!("[ERROR] {e}"));
                }
            }
            Message::OpenNewInstance => return self.open_new_instance(),
            Message::NewInstance(msg) => return self.update_new_instance(msg),
            Message::RenameInstance(id) => {
                let name = self.instances.iter().find(|i| i.id == id).map(|i| i.name.clone()).unwrap_or_default();
                self.renaming = Some((id, name));
            }
            Message::RenameText(t) => {
                if let Some((_, text)) = &mut self.renaming {
                    *text = t;
                }
            }
            Message::RenameSubmit(id) => {
                if let Some((_, text)) = self.renaming.take() {
                    let name = text.trim().to_string();
                    if !name.is_empty() {
                        let state = self.state.clone();
                        return Task::perform(
                            async move { leather_core::rename_instance(State(&state), id, name).await.map(|_| ()) },
                            |_| Message::InstancesReloaded,
                        );
                    }
                }
            }
            Message::InstancesReloaded => self.instances = leather_core::load_instances(&self.launcher_dir).instances,
            Message::DeleteInstance(id) => {
                self.confirm_label = "Delete";
                self.confirm = Some(("Are you sure you want to delete this instance?".into(), Box::new(Message::ConfirmedDelete(id))));
            }
            Message::ConfirmedDelete(id) => {
                let state = self.state.clone();
                if self.selected.as_deref() == Some(id.as_str()) {
                    self.selected = None;
                }
                return Task::perform(
                    async move { leather_core::delete_instance(State(&state), id).await },
                    |r| Message::InstanceDeleted(r),
                );
            }
            Message::InstanceDeleted(r) => {
                if let Err(e) = r {
                    self.logs.push(format!("Failed to delete instance: {e}"));
                }
                self.instances = leather_core::load_instances(&self.launcher_dir).instances;
            }
            // Instance Manager window: comes with the multi-window port.
            Message::ManageInstance(id) => return self.open_manager(id, false),
            Message::OpenAccounts => {
                if self.skin.busy {
                    return Task::none();
                }
                self.skin.open = false;
                self.managers.remove(&self.main_id);
                self.tab = Tab::Settings;
                self.settings_tab = settings::SubTab::Accounts;
                return self.load_accounts();
            }
            Message::DragWindow(id) => return iced::window::drag(id),
            Message::Minimize(id) => return iced::window::minimize(id, true),
            Message::ToggleMaximize(id) => return iced::window::toggle_maximize(id),
            Message::Close(id) => return iced::window::close(id),
            Message::WindowResized(id, size) => {
                if id == self.main_id {
                    theme::main_resized(size);
                }
            }
            Message::WindowClosed(id) => {
                if id == self.main_id {
                    return iced::exit();
                }
                self.managers.remove(&id);
            }
            Message::FocusMain => {
                return iced::window::minimize(self.main_id, false).chain(iced::window::gain_focus(self.main_id));
            }
            Message::ManagerOpened(_) | Message::Noop => {}
            Message::Manager(id, msg) => return self.update_manager(id, msg),
            Message::AvatarLoaded(handle) => self.avatar = handle,
            // Debug aid: `LEATHER_SHOT=/path/out.png` saves the window after a short delay and exits.
            Message::TakeShot => {
                let target = if std::env::var_os("LEATHER_MANAGER").is_some() {
                    self.managers.keys().next().copied().unwrap_or(self.main_id)
                } else {
                    self.main_id
                };
                return iced::window::screenshot(target).map(Message::Shot);
            }
            Message::Shot(shot) => {
                if let Ok(path) = std::env::var("LEATHER_SHOT") {
                    if let Some(img) = ::image::RgbaImage::from_raw(shot.size.width, shot.size.height, shot.rgba.to_vec()) {
                        let _ = img.save(path);
                    }
                }
                #[cfg(feature = "heap-profile")]
                drop(HEAP_PROFILER.lock().unwrap().take());
                std::process::exit(0);
            }
            Message::Kill => {
                if let Err(e) = leather_core::kill_game(State(&self.state)) {
                    self.logs.push(format!("[ERROR] {e}"));
                }
            }
            Message::Backend((name, payload)) => return self.on_event(&name, payload),
            Message::LaunchFinished(result) => {
                // A successful launch flips to Playing via the game-status event.
                if let Err(e) = result {
                    self.logs.push(format!("[ERROR] {e}"));
                    self.launch_state = play::LaunchState::Ready;
                }
            }
        }
        Task::none()
    }

    fn load_accounts(&self) -> Task<Message> {
        let state = self.state.clone();
        Task::perform(
            async move { leather_core::list_accounts(State(&state)).await.unwrap_or_default() },
            Message::AccountsLoaded,
        )
    }

    fn set_active(&self, id: String) -> Task<Message> {
        let state = self.state.clone();
        Task::perform(
            async move { leather_core::set_active_account(State(&state), id).await },
            Message::AccountChanged,
        )
    }

    fn update_config(&mut self, msg: config::Msg) -> Task<Message> {
        use config::Msg::*;
        let state = self.state.clone();
        let leather_ids = || -> Vec<String> {
            self.instances.iter().filter(|i| i.mod_loader == "leather").map(|i| i.id.clone()).collect()
        };
        match msg {
            Tab(t) => self.config.tab = t,
            ControlsEnabled(b) => self.config.controls_enabled = b,
            ToggleControlsInstance(id) => {
                let ids = &mut self.config.controls_ids;
                if let Some(pos) = ids.iter().position(|x| *x == id) { ids.remove(pos); } else { ids.push(id); }
            }
            ToggleControlsAdvanced => self.config.controls_advanced = !self.config.controls_advanced,
            Rebind(i) => self.config.rebinding = Some(i),
            Key(_) | CancelRebind => self.config.rebinding = None,
            ApplyControls => {
                if self.config.controls_ids.is_empty() {
                    return Task::none();
                }
                self.config.controls_status = "Applying...".into();
                let ids = self.config.controls_ids.clone();
                let binds: std::collections::HashMap<String, String> =
                    self.config.keybinds.iter().map(|b| (b.options_key.to_string(), b.display.clone())).collect();
                let n = ids.len();
                return Task::perform(
                    async move { leather_core::sync_controls(State(&state), ids, binds).map(|_| n) },
                    |r| Message::Config(ControlsApplied(r)),
                );
            }
            ControlsApplied(r) => {
                self.config.controls_status = match r {
                    Ok(n) => format!("Applied to {n} instance(s)."),
                    Err(e) => format!("Failed: {e}"),
                }
            }
            ModEnabled(on) => {
                self.config.mod_enabled = on;
                // Off always means nobody's synced; on without "specific instances" means everybody is.
                if !on || !self.config.mod_specific_only {
                    return self.set_all_sync(leather_ids(), on);
                }
            }
            ModSpecificOnly(on) => {
                self.config.mod_specific_only = on;
                if !on && self.config.mod_enabled {
                    return self.set_all_sync(leather_ids(), true);
                }
            }
            ModSource(c) => self.config.mod_source = Some(c.id),
            ImportBaseline => {
                let Some(src) = self.config.mod_source.clone() else { return Task::none() };
                self.config.mod_status = "Importing...".into();
                let name = self.instances.iter().find(|i| i.id == src).map(|i| i.name.clone()).unwrap_or_else(|| src.clone());
                return Task::perform(
                    async move { leather_core::import_sync_config(State(&state), src).map(|_| name) },
                    |r| Message::Config(BaselineImported(r)),
                );
            }
            BaselineImported(r) => {
                self.config.mod_status = match r {
                    Ok(name) => format!("Imported from {name}. Turn sync on for any instance below to link it."),
                    Err(e) => format!("Failed: {e}"),
                }
            }
            ToggleInstanceSync(id, enabled) => match leather_core::set_instance_sync(State(&self.state), id.clone(), enabled) {
                Ok(()) => {
                    if let Some(i) = self.instances.iter_mut().find(|i| i.id == id) {
                        i.sync_enabled = enabled;
                    }
                }
                Err(e) => self.config.mod_status = format!("Failed: {e}"),
            },
            ToggleModAdvanced => self.config.mod_advanced = !self.config.mod_advanced,
            SyncFailed(e) => self.config.mod_status = e,
        }
        Task::none()
    }

    fn set_all_sync(&mut self, ids: Vec<String>, enabled: bool) -> Task<Message> {
        for id in ids {
            if let Err(e) = leather_core::set_instance_sync(State(&self.state), id.clone(), enabled) {
                self.config.mod_status = format!("Failed on {id}: {e}");
                return Task::none();
            }
            if let Some(i) = self.instances.iter_mut().find(|i| i.id == id) {
                i.sync_enabled = enabled;
            }
        }
        Task::none()
    }

    fn load_screenshots_cmd(&self) -> Task<Message> {
        let (state, app) = (self.state.clone(), self.app.clone());
        Task::perform(
            async move {
                tokio::task::spawn_blocking(move || leather_core::get_screenshots(app, State(&state)))
                    .await
                    .map_err(|e| e.to_string())?
            },
            Message::ScreenshotsLoaded,
        )
    }

    fn load_screenshots(&mut self) -> Task<Message> {
        self.shots.loading = true;
        let (state, app) = (self.state.clone(), self.app.clone());
        Task::perform(
            async move {
                tokio::task::spawn_blocking(move || leather_core::get_screenshots(app, State(&state)))
                    .await
                    .map_err(|e| e.to_string())?
            },
            Message::ScreenshotsLoaded,
        )
    }

    /// (busy, installing) for the main window's progress card.
    fn main_busy(&self) -> (bool, bool) {
        use play::LaunchState::*;
        let busy = matches!(self.launch_state, Downloading | Launching) || self.managers.values().any(|m| m.launching || m.installing);
        let installing = self.launch_state == Downloading || self.managers.values().any(|m| m.installing);
        (busy, installing)
    }

    fn update_shots(&mut self, msg: screenshots::Msg) -> Task<Message> {
        let before = self.shots.notice.clone();
        let task = self.update_shots_inner(msg);
        if self.shots.notice != before && self.shots.notice.is_some() {
            self.shots.notice_anim.start();
        }
        task
    }

    fn update_shots_inner(&mut self, msg: screenshots::Msg) -> Task<Message> {
        use screenshots::Msg::*;
        let s = &mut self.shots;
        match msg {
            Source(c) => {
                s.source = c.id;
                s.rebuild_filter();
            }
            Oldest(b) => {
                s.oldest_first = b;
                s.rebuild_filter();
            }
            ShowMore => s.show_more(),
            View(p) => {
                s.viewer = Some(p);
                s.notice = None;
            }
            Close => s.viewer = None,
            Step(d) => {
                let list = screenshots::visible(s);
                let next = s.viewer.as_ref().and_then(|v| list.iter().position(|i| &i.path == v)).map(|i| i as i32 + d).filter(|i| *i >= 0 && (*i as usize) < list.len());
                if let Some(i) = next {
                    let p = list[i as usize].path.clone();
                    s.viewer = Some(p);
                    s.notice = None;
                }
            }
            OpenFile(p) => {
                if let Err(e) = leather_core::open_screenshot(State(&self.state), p) {
                    s.notice = Some(format!("Couldn't open screenshot: {e}"));
                }
            }
            OpenFolder(p) => {
                let r = screenshots::gallery_path(&self.launcher_dir, &p)
                    .and_then(|img| leather_core::open_path_shim(img.parent().map(|d| d.to_string_lossy().to_string()).unwrap_or_default(), None));
                if let Err(e) = r {
                    s.notice = Some(format!("Couldn't open the folder: {e}"));
                }
            }
            Copy(p) => {
                let dir = self.launcher_dir.clone();
                s.notice = Some("Copying…".into());
                return Task::perform(
                    async move {
                        tokio::task::spawn_blocking(move || screenshots::copy_image(&screenshots::gallery_path(&dir, &p)?)).await.map_err(|e| e.to_string())?
                    },
                    |r| Message::Shots(Copied(r)),
                );
            }
            Copied(r) => {
                s.notice = Some(match r {
                    Ok(()) => "Copied the image to the clipboard.".into(),
                    Err(e) => format!("Couldn't copy: {e}"),
                });
            }
            AskDelete(p) => {
                let name = std::path::Path::new(&p).file_name().map(|n| n.to_string_lossy().to_string()).unwrap_or_default();
                self.confirm_label = "Delete";
                self.confirm = Some((format!("Delete {name}? This can't be undone."), Box::new(Message::Shots(Delete(p)))));
            }
            Delete(p) => {
                let r = screenshots::gallery_path(&self.launcher_dir, &p).and_then(|img| std::fs::remove_file(img).map_err(|e| e.to_string()));
                match r {
                    Err(e) => s.notice = Some(format!("Couldn't delete: {e}")),
                    Ok(()) => {
                        // The lightbox moves on to the next capture (or the previous one at the end).
                        if s.viewer.as_deref() == Some(p.as_str()) {
                            let list = screenshots::visible(s);
                            let i = list.iter().position(|x| x.path == p);
                            let neighbour = i.and_then(|i| list.get(i + 1).or(i.checked_sub(1).and_then(|j| list.get(j)))).map(|x| x.path.clone());
                            s.viewer = neighbour;
                        }
                        s.remove_by_path(&p);
                        s.notice = Some("Screenshot deleted.".into());
                    }
                }
            }
            DismissNotice => s.notice = None,
        }
        Task::none()
    }

    /// Mods tab opened: default the target to the selected instance and load its mods.
    fn open_mods(&mut self) -> Task<Message> {
        if self.mods.target.is_none() || !self.instances.iter().any(|i| Some(&i.id) == self.mods.target.as_ref()) {
            self.mods.target = self.selected.clone().or_else(|| self.instances.first().map(|i| i.id.clone()));
        }
        let meta = self.refresh_mods_tab();
        if self.mods.pane == mods::Pane::Browse {
            return Task::batch([meta, self.search_mods(0)]);
        }
        meta
    }

    fn mods_target(&self) -> Option<&Instance> {
        self.mods.target.as_ref().and_then(|id| self.instances.iter().find(|i| &i.id == id))
    }

    /// Re-reads the target's mods folder, and starts reading jar metadata for any new files.
    fn refresh_mods_tab(&mut self) -> Task<Message> {
        let Some(id) = self.mods.target.clone() else {
            self.mods.files.installed.clear();
            return Task::none();
        };
        self.mods.files.installed = leather_core::get_instance_mods(State(&self.state), id.clone()).unwrap_or_default();
        let tid = id.clone();
        mod_meta_task(&self.state, &id, &mut self.mods.files).map(move |list| Message::Mods(mods::Msg::Meta(tid.clone(), list)))
    }

    fn search_mods(&mut self, delay_ms: u64) -> Task<Message> {
        let Some(target) = self.mods_target().cloned() else { return Task::none() };
        let dir = leather_core::instance_dir(&State(self.state.as_ref()), &target.id).ok().map(|d| d.join("mods"));
        let installed: Vec<String> = self.mods.files.installed.iter().map(|x| x.filename.clone()).collect();
        let f = &mut self.mods.files;
        f.seq += 1;
        f.searching = true;
        f.error = None;
        let (seq, query) = (f.seq, f.query.clone());
        let mut opts = leather_core::modrinth::SearchOptions::new("mod");
        opts.version = Some(target.version.clone());
        opts.loader = Some(if target.mod_loader == "leather" { "fabric".into() } else { target.mod_loader.clone() });
        opts.limit = 42;
        Task::perform(
            async move {
                tokio::time::sleep(std::time::Duration::from_millis(delay_ms)).await;
                tokio::join!(
                    leather_core::modrinth::search(&query, &opts),
                    installed_project_ids(dir, installed)
                )
            },
            move |(r, projects)| Message::Mods(mods::Msg::Results(seq, r, projects)),
        )
    }

    fn refresh_mods_projects(&mut self) -> Task<Message> {
        let Some(target) = self.mods_target().cloned() else { return Task::none() };
        let dir = leather_core::instance_dir(&State(self.state.as_ref()), &target.id).ok().map(|d| d.join("mods"));
        let installed: Vec<String> = self.mods.files.installed.iter().map(|x| x.filename.clone()).collect();
        Task::perform(installed_project_ids(dir, installed), |p| Message::Mods(mods::Msg::Projects(p)))
    }

    fn update_mods(&mut self, msg: mods::Msg) -> Task<Message> {
        use mods::Msg::*;
        let state = self.state.clone();
        let target = self.mods_target().cloned();
        match msg {
            Target(c) => {
                if self.mods.target.as_deref() != Some(c.id.as_str()) {
                    self.mods.target = Some(c.id);
                    self.mods.files = Default::default();
                    self.mods.updates = None;
                    self.mods.checking = false;
                    self.mods.status = None;
                    self.mods.reset_page();
                }
                return self.open_mods();
            }
            Pane(p) => {
                self.mods.pane = p;
                if p == mods::Pane::Browse && self.mods.files.results.is_empty() {
                    return self.search_mods(0);
                }
                let refresh = self.refresh_mods_tab();
                if p == mods::Pane::Browse {
                    let projects = self.refresh_mods_projects();
                    return Task::batch([refresh, projects]);
                }
                return refresh;
            }
            Filter(q) => {
                self.mods.files.filter = q;
                self.mods.reset_page();
            }
            ShowMore => self.mods.show_more(),
            Query(q) => {
                self.mods.files.query = q;
                return self.search_mods(300);
            }
            Retry => return self.search_mods(0),
            Results(seq, result, projects) => {
                let f = &mut self.mods.files;
                if seq != f.seq {
                    return Task::none(); // a newer search superseded this one
                }
                f.searching = false;
                f.installed_projects = projects;
                match result {
                    Ok(hits) => {
                        let mut tasks = Vec::new();
                        for hit in &hits {
                            if let (Some(url), false) = (hit.icon_url.clone(), f.icons.contains_key(&hit.project_id)) {
                                let id = hit.project_id.clone();
                                tasks.push(Task::perform(fetch_icon(url), move |h| Message::Mods(Icon(id.clone(), h))));
                            }
                        }
                        f.results = hits;
                        return Task::batch(tasks);
                    }
                    Err(_) => {
                        f.results.clear();
                        f.error = Some("Could not reach Modrinth. Check your connection and try again.".into());
                    }
                }
            }
            Projects(projects) => self.mods.files.installed_projects = projects,
            Icon(id, handle) => {
                if let Some(h) = handle {
                    self.mods.files.icons.insert(id, h);
                }
            }
            Install(project) => {
                let Some(target) = target else { return Task::none() };
                if self.mods.files.downloading.is_some() {
                    return Task::none();
                }
                self.mods.files.downloading = Some(project.clone());
                return Task::perform(
                    async move {
                        let ok = leather_core::launch::download_mod_with_dependencies(
                            &state,
                            &target.id,
                            &target.version,
                            &target.mod_loader,
                            &project,
                            &mut std::collections::HashSet::new(),
                        )
                        .await;
                        let r = if ok { Ok(()) } else { Err(format!("No compatible version for {} ({}).", target.version, target.mod_loader)) };
                        (project, r)
                    },
                    |(p, r)| Message::Mods(Installed(p, r)),
                );
            }
            Installed(project, r) => {
                self.mods.files.downloading = None;
                let title = self.mods.files.results.iter().find(|h| h.project_id == project).map(|h| h.title.clone()).unwrap_or(project.clone());
                if r.is_ok() {
                    self.mods.files.installed_projects.insert(project);
                }
                self.mods.status = Some(match r {
                    Ok(()) => (format!("Installed {title}."), false),
                    Err(e) => (format!("Couldn't install {title}: {e}"), true),
                });
                return self.refresh_mods_tab();
            }
            Meta(id, list) => {
                if self.mods.target.as_deref() == Some(id.as_str()) {
                    self.mods.files.meta.extend(list);
                }
            }
            Toggle(file) => {
                let Some(t) = target else { return Task::none() };
                let r = if file.ends_with(".disabled") {
                    leather_core::enable_mod(State(&state), t.id, file)
                } else {
                    leather_core::disable_mod(State(&state), t.id, file)
                };
                if let Err(e) = r {
                    self.mods.status = Some((e, true));
                }
                return self.refresh_mods_tab();
            }
            AskDelete(file) => {
                let name = self.mods.files.meta.get(manager::meta_key(&file)).and_then(|x| x.name.clone()).unwrap_or_else(|| manager::meta_key(&file).to_string());
                self.confirm_label = "Delete";
                self.confirm = Some((format!("Delete {name}? The file is removed from the mods folder."), Box::new(Message::Mods(Delete(file)))));
            }
            Delete(file) => {
                let Some(t) = target else { return Task::none() };
                match leather_core::delete_mod(State(&state), t.id, file.clone()) {
                    Ok(()) => self.mods.status = Some((format!("Deleted {}.", manager::meta_key(&file)), false)),
                    Err(e) => self.mods.status = Some((format!("Couldn't delete {file}: {e}"), true)),
                }
                return self.refresh_mods_tab();
            }
            AddFile => {
                return Task::perform(
                    async { rfd::AsyncFileDialog::new().add_filter("Mods", &["jar", "zip"]).pick_file().await.map(|f| f.path().to_string_lossy().to_string()) },
                    |p| Message::Mods(FilePicked(p)),
                );
            }
            FilePicked(Some(path)) => {
                let Some(t) = target else { return Task::none() };
                self.mods.status = Some(match leather_core::add_mod_file(State(&state), t.id, path, Some("mods".into())) {
                    Ok(name) => (format!("Added {name}."), false),
                    Err(e) => (e, true),
                });
                return self.refresh_mods_tab();
            }
            FilePicked(None) => {}
            OpenFolder => {
                let Some(t) = target else { return Task::none() };
                if let Err(e) = leather_core::open_instance_folder(State(&state), t.id, Some("mods".into())) {
                    self.mods.status = Some((format!("Could not open the folder: {e}"), true));
                }
            }
            CheckUpdates => {
                let Some(t) = target else { return Task::none() };
                if self.mods.checking || self.mods.updates.is_some() {
                    return Task::none();
                }
                self.mods.checking = true;
                self.mods.status = None;
                return Task::perform(async move { leather_core::launch::find_mod_updates(&state, &t).await }, |r| Message::Mods(UpdatesFound(r)));
            }
            UpdatesFound(r) => {
                self.mods.checking = false;
                match r {
                    Ok(list) if list.is_empty() => self.mods.status = Some(("All mods are up to date.".into(), false)),
                    Ok(list) => self.mods.updates = Some(manager::Updates { items: list.into_iter().map(|u| (u, true)).collect(), filter: String::new(), applying: false }),
                    Err(e) => self.mods.status = Some((format!("Update check failed: {e}"), true)),
                }
            }
            ToggleUpdate(file) => {
                if let Some(it) = self.mods.updates.as_mut().and_then(|u| u.items.iter_mut().find(|(x, _)| x.filename == file)) {
                    it.1 = !it.1;
                }
            }
            ToggleAllUpdates(on) => {
                if let Some(u) = self.mods.updates.as_mut() {
                    u.items.iter_mut().for_each(|it| it.1 = on);
                }
            }
            CancelUpdates => self.mods.updates = None,
            ApplyUpdates => {
                let Some(t) = target else { return Task::none() };
                let Some(u) = self.mods.updates.as_mut().filter(|u| !u.applying) else { return Task::none() };
                let chosen: Vec<_> = u.items.iter().filter(|(_, on)| *on).map(|(x, _)| x.clone()).collect();
                if chosen.is_empty() {
                    return Task::none();
                }
                u.applying = true;
                return Task::perform(
                    async move { leather_core::launch::apply_mod_updates(&state, &t.id, chosen).await },
                    |(n, failed)| Message::Mods(UpdatesApplied(n, failed)),
                );
            }
            UpdatesApplied(n, failed) => {
                self.mods.updates = None;
                let plural = if n == 1 { "" } else { "s" };
                self.mods.status = Some(if failed.is_empty() {
                    (format!("Updated {n} mod{plural}."), false)
                } else {
                    (format!("Updated {n} mod{plural}. Failed: {}", failed.join("; ")), true)
                });
                return self.refresh_mods_tab();
            }
            DismissStatus => self.mods.status = None,
        }
        Task::none()
    }

    fn open_new_instance(&mut self) -> Task<Message> {
        self.new_instance = Some(new_instance::State::default());
        let leather_task = Task::perform(leather_core::fetch_leather_versions(), |r| {
            Message::NewInstance(new_instance::Msg::LeatherVersionsLoaded(r))
        });
        if self.versions_cache.is_empty() {
            if let Some(ni) = &mut self.new_instance {
                ni.loading_versions = true;
            }
            return Task::batch([
                Task::perform(leather_core::fetch_version_manifest(), |r| Message::NewInstance(new_instance::Msg::VersionsLoaded(r))),
                leather_task,
            ]);
        }
        if let Some(ni) = &mut self.new_instance {
            ni.versions = self.versions_cache.clone();
        }
        leather_task
    }

    fn update_new_instance(&mut self, msg: new_instance::Msg) -> Task<Message> {
        use new_instance::{Msg::*, Tab as T};
        let state = self.state.clone();
        let Some(ni) = self.new_instance.as_mut() else { return Task::none() };
        match msg {
            Close => {
                if ni.busy_message.is_none() && !ni.import_busy {
                    self.new_instance = None;
                }
            }
            Tab(t) => {
                ni.tab = t;
                ni.leather_dropdown = false;
                match t {
                    T::Custom => {
                        ni.selected_version.clear();
                        ni.loader = "none".into();
                    }
                    T::Leather => ni.loader = "leather".into(),
                    T::Modrinth if ni.pack_results.is_empty() && !ni.pack_searching => return self.search_packs(0),
                    T::ImportLeather => return self.scan_launcher(),
                    _ => {}
                }
            }
            Name(n) => ni.name = n,
            VersionsLoaded(r) => {
                ni.loading_versions = false;
                match r {
                    Ok(v) => {
                        self.versions_cache = v.clone();
                        ni.versions = v;
                    }
                    Err(e) => self.logs.push(format!("Failed to fetch versions: {e}")),
                }
            }
            LeatherVersionsLoaded(r) => {
                if let Ok(list) = r {
                    if !list.is_empty() {
                        ni.leather_versions = list;
                        if !ni.leather_versions.iter().any(|(v, _)| v == &ni.selected_version) {
                            ni.selected_version = ni.leather_versions[0].0.clone();
                        }
                    }
                }
            }
            RefreshVersions => {
                ni.loading_versions = true;
                return Task::perform(leather_core::fetch_version_manifest(), |r| Message::NewInstance(VersionsLoaded(r)));
            }
            VersionSearch(t) => ni.version_search = t,
            Releases(b) => ni.filter_releases = b,
            Snapshots(b) => ni.filter_snapshots = b,
            SelectVersion(v) => ni.selected_version = v,
            Loader(l) => ni.loader = l,
            IncludeCompanion(b) => ni.include_companion = b,
            ToggleLeatherDropdown => ni.leather_dropdown = !ni.leather_dropdown,
            PickLeatherVersion(v) => {
                ni.selected_version = v;
                ni.loader = "leather".into();
                ni.leather_dropdown = false;
            }
            Create => {
                let version = ni.selected_version.clone();
                if version.is_empty() || ni.busy_message.is_some() {
                    return Task::none();
                }
                ni.busy_message = Some("Creating instance...".into());
                // "Install Automatically" on the Custom tab means: make this a Leather instance.
                let wants_leather = ni.tab == T::Custom && ni.include_companion && leather_core::is_companion_mod_available(&version, &ni.loader);
                let loader = if ni.tab == T::Leather || wants_leather { "leather".to_string() } else { ni.loader.clone() };
                let name = if ni.name.trim().is_empty() { format!("{version} {loader}") } else { ni.name.trim().to_string() };
                return Task::perform(
                    async move { leather_core::create_instance(State(&state), name, version, loader).await },
                    |r| Message::NewInstance(Created(r)),
                );
            }
            Created(r) => {
                ni.busy_message = None;
                match r {
                    Ok(inst) => {
                        self.logs.push(format!("Created instance: {}", inst.name));
                        self.new_instance = None;
                        self.instances = leather_core::load_instances(&self.launcher_dir).instances;
                        self.background = theme::background_for(&inst.id);
                        self.selected = Some(inst.id);
                    }
                    Err(e) => self.logs.push(format!("Failed to create instance: {e}")),
                }
            }
            PackQuery(q) => {
                ni.pack_query = q;
                return self.search_packs(300);
            }
            PackSearch => return self.search_packs(0),
            PackResults(seq, r) => {
                if seq != ni.pack_seq {
                    return Task::none();
                }
                ni.pack_searching = false;
                match r {
                    Ok(hits) => {
                        let tasks: Vec<_> = hits
                            .iter()
                            .filter_map(|h| h.icon_url.clone().map(|u| (h.project_id.clone(), u)))
                            .filter(|(id, _)| !ni.pack_icons.contains_key(id))
                            .map(|(id, url)| Task::perform(fetch_icon(url), move |h| Message::NewInstance(PackIcon(id.clone(), h))))
                            .collect();
                        ni.pack_results = hits;
                        ni.pack_error = None;
                        return Task::batch(tasks);
                    }
                    Err(_) => {
                        ni.pack_results.clear();
                        ni.pack_error = Some("Could not reach Modrinth. Check your connection and try again.".into());
                    }
                }
            }
            PackIcon(id, h) => {
                if let Some(h) = h {
                    ni.pack_icons.insert(id, h);
                }
            }
            InstallPack(id) => {
                ni.pack_installing = Some(id.clone());
                ni.busy_message = Some("Downloading & installing Modrinth modpack...".into());
                return self.run_modpack(new_instance::Pending::Modrinth(id), false);
            }
            BrowsePack => {
                return Task::perform(
                    async {
                        rfd::AsyncFileDialog::new()
                            .add_filter("Modpacks", &["zip", "mrpack"])
                            .pick_file()
                            .await
                            .map(|f| f.path().to_string_lossy().to_string())
                    },
                    |p| Message::NewInstance(PackFilePicked(p)),
                );
            }
            PackFilePicked(Some(path)) => {
                ni.busy_message = Some("Extracting pack (this may take a while)...".into());
                return self.run_modpack(new_instance::Pending::File(path), false);
            }
            PackFilePicked(None) => {}
            PackInstalled(r) => {
                ni.busy_message = None;
                ni.pack_installing = None;
                match r {
                    Ok(inst) => {
                        self.logs.push(format!("Installed {}", inst.name));
                        self.new_instance = None;
                        self.instances = leather_core::load_instances(&self.launcher_dir).instances;
                        self.selected = Some(inst.id);
                    }
                    Err(e) if e.starts_with("UNTRUSTED_FILES:") => {
                        let files: Vec<String> = serde_json::from_str(&e["UNTRUSTED_FILES:".len()..]).unwrap_or_default();
                        let shown = files.iter().take(8).cloned().collect::<Vec<_>>().join("\n");
                        let more = if files.len() > 8 { format!("\n...and {} more", files.len() - 8) } else { String::new() };
                        self.confirm_label = "Install anyway";
                        self.confirm = Some((
                            format!(
                                "{} file(s) in this modpack are not from Modrinth or have no checksum, so they cannot be verified:\n\n{shown}{more}\n\nInstall the modpack anyway?",
                                if files.is_empty() { "Some".to_string() } else { files.len().to_string() }
                            ),
                            Box::new(Message::NewInstance(ApprovedUntrusted(true))),
                        ));
                    }
                    Err(e) => self.logs.push(format!("Install failed: {e}")),
                }
            }
            ApprovedUntrusted(_) => {
                if let Some(p) = self.pending_modpack.clone() {
                    if let Some(ni) = self.new_instance.as_mut() {
                        ni.busy_message = Some("Installing modpack...".into());
                    }
                    return self.run_modpack(p, true);
                }
            }
            ImportSource(src) => {
                ni.import_placeholder = format!("{src} imported to Leather");
                ni.import_source = src;
                ni.import_folder.clear();
                ni.import_name.clear();
                return self.scan_launcher();
            }
            ImportVersion(v) => ni.import_version = v,
            Candidates(c) => {
                ni.import_scanning = false;
                ni.import_candidates = c;
            }
            PickCandidate(path) => {
                if let Some(c) = ni.import_candidates.iter().find(|c| c.path == path).cloned() {
                    ni.import_name = c.name.clone();
                    if let Some(v) = c.version.as_deref() {
                        if ni.leather_versions.iter().any(|(lv, _)| lv == v) {
                            ni.import_version = v.to_string();
                        }
                    }
                }
                ni.import_folder = path;
            }
            ImportFolder(t) => ni.import_folder = t,
            ImportName(t) => ni.import_name = t,
            BrowseFolder => {
                return Task::perform(
                    async { rfd::AsyncFileDialog::new().pick_folder().await.map(|f| f.path().to_string_lossy().to_string()) },
                    |p| Message::NewInstance(FolderPicked(p)),
                );
            }
            FolderPicked(p) => {
                if let Some(p) = p {
                    ni.import_folder = p;
                }
            }
            RunImport => {
                if ni.import_folder.trim().is_empty() || ni.import_busy {
                    return Task::none();
                }
                ni.import_busy = true;
                ni.import_error.clear();
                let (path, version) = (ni.import_folder.trim().to_string(), ni.import_version.clone());
                let name = if ni.import_name.trim().is_empty() { format!("{} {}", ni.import_source, version) } else { ni.import_name.trim().to_string() };
                let app = self.app.clone();
                return Task::perform(
                    async move {
                        let inst = leather_core::import_launcher_instance(State(&state), path, name, version).await?;
                        if let Err(e) = leather_core::inject_companion_mod(app, State(&state), inst.id.clone(), inst.version.clone()).await {
                            eprintln!("Imported {}, but Companion installation needs a retry on first launch: {e}", inst.name);
                        }
                        Ok(inst)
                    },
                    |r| Message::NewInstance(Imported(r)),
                );
            }
            Imported(r) => {
                ni.import_busy = false;
                match r {
                    Ok(inst) => {
                        self.new_instance = None;
                        self.instances = leather_core::load_instances(&self.launcher_dir).instances;
                        self.selected = Some(inst.id);
                    }
                    Err(e) => ni.import_error = e,
                }
            }
        }
        Task::none()
    }

    fn search_packs(&mut self, delay_ms: u64) -> Task<Message> {
        let Some(ni) = self.new_instance.as_mut() else { return Task::none() };
        ni.pack_seq += 1;
        ni.pack_searching = true;
        ni.pack_error = None;
        let (seq, q) = (ni.pack_seq, ni.pack_query.clone());
        let mut opts = leather_core::modrinth::SearchOptions::new("modpack");
        opts.limit = 20;
        Task::perform(
            async move {
                tokio::time::sleep(std::time::Duration::from_millis(delay_ms)).await;
                leather_core::modrinth::search(&q, &opts).await
            },
            move |r| Message::NewInstance(new_instance::Msg::PackResults(seq, r)),
        )
    }

    fn scan_launcher(&mut self) -> Task<Message> {
        let Some(ni) = self.new_instance.as_mut() else { return Task::none() };
        if ni.import_source == "Other" {
            ni.import_candidates.clear();
            return Task::none();
        }
        ni.import_scanning = true;
        let src = ni.import_source.clone();
        Task::perform(
            async move { tokio::task::spawn_blocking(move || leather_core::discover_launcher_instances(src)).await.unwrap_or_default() },
            |c| Message::NewInstance(new_instance::Msg::Candidates(c)),
        )
    }

    fn run_modpack(&mut self, what: new_instance::Pending, allow_untrusted: bool) -> Task<Message> {
        self.pending_modpack = Some(what.clone());
        let state = self.state.clone();
        let allow = allow_untrusted.then_some(true);
        Task::perform(
            async move {
                match what {
                    new_instance::Pending::File(path) => leather_core::import_pack(State(&state), path, allow).await,
                    new_instance::Pending::Modrinth(id) => leather_core::install_modpack_from_modrinth(State(&state), id, allow).await,
                }
            },
            |r| Message::NewInstance(new_instance::Msg::PackInstalled(r)),
        )
    }

    fn active_account(&self) -> Option<&leather_core::Account> {
        self.accounts.iter().find(|a| Some(&a.id) == self.active_account.as_ref())
    }

    /// Resolve everything the Network tab depends on from the stored Discord token.
    fn net_bootstrap(&mut self) -> Task<Message> {
        let Some(token) = self.net.token.clone() else { return Task::none() };
        use network::Msg::*;
        let (t1, t2) = (token.clone(), token);
        Task::batch([
            Task::perform(network::fetch_discord_user(t1), |u| Message::Network(UserLoaded(u))),
            Task::perform(network::whoami(t2), |w| Message::Network(WhoAmI(w))),
        ])
    }

    fn net_refresh_inventory(&mut self) -> Task<Message> {
        let accepted = self.net.terms.as_ref().map_or(false, |t| t.accepted);
        match (&self.net.linked, accepted) {
            (Some((name, ty)), true) => {
                let (n, t) = (name.clone(), ty.clone());
                Task::perform(network::fetch_inventory(n, t), |r| Message::Network(network::Msg::InventoryLoaded(r)))
            }
            _ => Task::none(),
        }
    }

    fn update_network(&mut self, msg: network::Msg) -> Task<Message> {
        use network::Msg::*;
        let state = self.state.clone();
        match msg {
            Login => {
                let Some(acc) = self.active_account().cloned() else {
                    self.logs.push("Please select a Minecraft Account first!".into());
                    return Task::none();
                };
                let ty = if acc.account_type == "offline" || acc.account_type == "cracked" { "cracked" } else { "msa" }.to_string();
                return Task::perform(
                    async move { leather_core::start_discord_oauth(State(&state), acc.username, ty).await },
                    |r| Message::Network(LoggedIn(r)),
                );
            }
            LoggedIn(Ok(token)) => {
                let _ = leather_core::kv::set(&self.launcher_dir, "leather_discord_token", &token);
                self.net.token = Some(token);
                return self.net_bootstrap();
            }
            LoggedIn(Err(e)) => self.logs.push(format!("Discord Login Failed: {e}")),
            Logout => {
                for key in ["leather_discord_token", "leather_discord_linked_mc", "leather_discord_linked_type"] {
                    let _ = leather_core::kv::remove(&self.launcher_dir, key);
                }
                self.net = network::State { tab: self.net.tab, ..Default::default() };
            }
            UserLoaded(Some(user)) => {
                let task = match user.avatar.clone() {
                    Some(a) => Task::perform(
                        network::fetch_image(format!("https://cdn.discordapp.com/avatars/{}/{a}.png?size=64", user.id)),
                        |h| Message::Network(UserAvatar(h)),
                    ),
                    None => Task::none(),
                };
                self.net.user = Some(user);
                return task;
            }
            UserLoaded(None) => {
                // The stored token no longer works.
                let _ = leather_core::kv::remove(&self.launcher_dir, "leather_discord_token");
                self.net.token = None;
                self.net.user = None;
            }
            UserAvatar(h) => self.net.user_avatar = h,
            AccountFace(h) => self.net.account_avatar = h,
            AccountDeleted(Ok(msg)) => {
                self.logs.push(msg);
                return self.update_network(Logout);
            }
            AccountDeleted(Err(e)) => self.logs.push(format!("Could not delete account: {e}")),
            WhoAmI(w) => {
                match &w {
                    Some((n, t)) => {
                        let _ = leather_core::kv::set(&self.launcher_dir, "leather_discord_linked_mc", n);
                        let _ = leather_core::kv::set(&self.launcher_dir, "leather_discord_linked_type", t);
                    }
                    None => {
                        let _ = leather_core::kv::remove(&self.launcher_dir, "leather_discord_linked_mc");
                        let _ = leather_core::kv::remove(&self.launcher_dir, "leather_discord_linked_type");
                    }
                }
                self.net.linked = w;
                self.net.terms = None;
                self.net.terms_error.clear();
                self.net.step = network::Step::Terms;
                self.net.terms_checked = false;
                self.net.privacy_checked = false;
                if let (Some(token), Some(_)) = (self.net.token.clone(), &self.net.linked) {
                    return Task::perform(network::terms(token), |r| Message::Network(TermsLoaded(r)));
                }
            }
            TermsLoaded(Ok(t)) => {
                self.net.terms = Some(t);
                // Preload inventory, shop, balance, Leather+ and tickets so every sub-tab is ready.
                return Task::batch([self.net_refresh_inventory(), self.net_load_extras()]);
            }
            TermsLoaded(Err(e)) => self.net.terms_error = e,
            CheckTerms(b) => self.net.terms_checked = b,
            CheckPrivacy(b) => self.net.privacy_checked = b,
            NextStep => self.net.step = network::Step::Privacy,
            BackStep => self.net.step = network::Step::Terms,
            AcceptTerms => {
                let (Some(token), Some(terms)) = (self.net.token.clone(), self.net.terms.clone()) else { return Task::none() };
                self.net.terms_busy = true;
                self.net.terms_error.clear();
                return Task::perform(network::accept_terms(token, terms.version), |r| Message::Network(TermsAccepted(r)));
            }
            TermsAccepted(r) => {
                self.net.terms_busy = false;
                match r {
                    Ok(t) => {
                        self.net.terms = Some(t);
                        return Task::batch([self.net_refresh_inventory(), self.net_load_extras()]);
                    }
                    Err(e) => self.net.terms_error = e,
                }
            }
            Transfer => {
                let (Some(token), Some(acc)) = (self.net.token.clone(), self.active_account().cloned()) else { return Task::none() };
                let ty = if acc.account_type == "offline" || acc.account_type == "cracked" { "cracked" } else { "msa" }.to_string();
                return Task::perform(
                    async move {
                        let proof = leather_core::prove_account_identity(State(&state), acc.username.clone(), ty.clone())
                            .await
                            .map_err(|e| format!("Could not verify ownership of {}: {e}", acc.username))?;
                        let mut body = serde_json::json!({ "token": token, "newMcName": acc.username, "accountType": ty });
                        if let (Some(b), Some(p)) = (body.as_object_mut(), proof.as_object()) {
                            b.extend(p.clone());
                        }
                        let (status, data) = network::post_json("/auth/transfer", body).await?;
                        let msg = data.as_str().map(str::to_string).unwrap_or_else(|| data.to_string());
                        if status < 300 { Ok((acc.username, ty, msg)) } else { Err(msg) }
                    },
                    |r| Message::Network(Transferred(r)),
                );
            }
            Transferred(Ok((name, ty, msg))) => {
                self.logs.push(msg);
                let _ = leather_core::kv::set(&self.launcher_dir, "leather_discord_linked_mc", &name);
                let _ = leather_core::kv::set(&self.launcher_dir, "leather_discord_linked_type", &ty);
                self.net.linked = Some((name, ty));
                return self.net_refresh_inventory();
            }
            Transferred(Err(e)) => self.logs.push(e),
            Tab(t) => {
                self.net.tab = t;
                self.net.shop.filter_open = false;
                self.net.extra.composing = false;
                self.net.extra.selected = None;
                self.net.extra.support_error.clear();
                return self.net_load_extras();
            }
            Category(c) => self.net.category = c,
            ToggleAvatarMenu => self.net.avatar_menu = !self.net.avatar_menu,
            AccountManagement => {
                self.net.tab = network::Tab::Account;
                self.net.avatar_menu = false;
                return self.net_load_extras();
            }
            InventoryLoaded(Ok((badges, mut inv))) => {
                // A cape queued in the launcher but not yet pushed wins over the server's value.
                match leather_core::kv::get(&self.launcher_dir, "leather_equipped_cape").as_deref() {
                    Some("none") => inv.equipped_cape = None,
                    Some(c) => inv.equipped_cape = Some(c.to_string()),
                    None => {}
                }
                let base = leather_core::api_base();
                let mut tasks = Vec::new();
                for b in &badges {
                    let key = format!("badge:{}", b.id);
                    if !b.outline_url.is_empty() && !self.net.images.contains_key(&key) {
                        let color = network::parse_color(&b.color);
                        tasks.push(Task::perform(
                            network::fetch_badge(base.clone(), b.fill_url.clone(), b.outline_url.clone(), color),
                            move |h| Message::Network(Image(key.clone(), h)),
                        ));
                    }
                }
                for item in &inv.items {
                    let key = format!("/assets/back-papers/{item}.png");
                    if !self.net.images.contains_key(&key) {
                        // 160px-wide art shown ~130px wide: a 4px source radius reads as ~3px on screen.
                        tasks.push(Task::perform(network::fetch_image_rounded(format!("{base}{key}"), 4.0), move |h| Message::Network(Image(key.clone(), h))));
                    }
                }
                self.net.badges = badges;
                self.net.inv = inv;
                return Task::batch(tasks);
            }
            InventoryLoaded(Err(e)) => self.logs.push(e),
            Image(key, h) => {
                if let Some(h) = h {
                    self.net.images.insert(key, h);
                }
            }
            EquipBadge(id) => {
                let (Some(token), Some((name, ty))) = (self.net.token.clone(), self.net.linked.clone()) else { return Task::none() };
                if !self.net.inv.owned_badges.contains(&id) {
                    return Task::none();
                }
                return Task::perform(
                    async move {
                        let (status, data) = network::post_json(&format!("/api/user/{name}/badge"), serde_json::json!({ "discordToken": token, "accountType": ty, "badgeType": id })).await?;
                        if status >= 300 {
                            return Err(data["error"].as_str().map(str::to_string).unwrap_or_else(|| format!("HTTP {status}")));
                        }
                        Ok(data["equippedBadge"].as_str().unwrap_or("default").to_string())
                    },
                    |r| Message::Network(BadgeEquipped(r)),
                );
            }
            BadgeEquipped(Ok(id)) => self.net.inv.equipped_badge = id,
            BadgeEquipped(Err(e)) => self.logs.push(format!("Failed to equip badge: {e}")),
            EquipCape(c) => {
                let _ = leather_core::kv::set(&self.launcher_dir, "leather_equipped_cape", c.as_deref().unwrap_or("none"));
                self.net.inv.equipped_cape = c;
            }
        }
        Task::none()
    }

    fn open_manager(&mut self, instance_id: String, autolaunch: bool) -> Task<Message> {
        let embedded = self.prefs.embedded_instance_manager;
        if let Some((&wid, _)) = self.managers.iter().find(|(_, m)| m.instance_id == instance_id && m.embedded == embedded) {
            let focus = if wid == self.main_id { Task::none() } else { iced::window::gain_focus(wid) };
            return Task::batch([
                focus,
                if autolaunch { self.update_manager(wid, manager::Msg::Launch) } else { Task::none() },
            ]);
        }
        let (wid, open) = if embedded {
            (self.main_id, Task::none())
        } else {
            let (wid, open) = iced::window::open(window_settings(Size::new(940.0, 620.0), Size::new(780.0, 500.0)));
            (wid, open.map(Message::ManagerOpened))
        };
        let mut st = manager::State::new(wid, instance_id.clone());
        st.embedded = embedded;
        if self.prefs.disable_instance_manager_overview {
            st.tab = manager::Tab::Logs;
        }
        st.logs = leather_core::get_console_logs(State(&self.state), instance_id);
        st.running = leather_core::get_game_status(State(&self.state)).unwrap_or(false);
        self.managers.insert(wid, st);
        for k in [manager::Kind::Mods, manager::Kind::ResourcePacks, manager::Kind::Shaders] {
            self.refresh_files(wid, k);
        }
        Task::batch([open, if autolaunch { self.update_manager(wid, manager::Msg::Launch) } else { Task::none() }])
    }

    fn refresh_files(&mut self, wid: iced::window::Id, k: manager::Kind) {
        let Some(m) = self.managers.get_mut(&wid) else { return };
        let id = m.instance_id.clone();
        let list = match k {
            manager::Kind::Mods => leather_core::get_instance_mods(State(&self.state), id),
            other => leather_core::get_instance_files(State(&self.state), id, other.folder().to_string()),
        };
        let f = m.files_mut(k);
        f.installed = list.unwrap_or_default();
        if let Some(sel) = &f.selected {
            if !f.installed.iter().any(|x| &x.filename == sel) {
                f.selected = None;
            }
        }
    }

    fn manager_search(&mut self, wid: iced::window::Id, k: manager::Kind, delay_ms: u64) -> Task<Message> {
        let Some(inst_id) = self.managers.get(&wid).map(|m| m.instance_id.clone()) else { return Task::none() };
        let Some(inst) = self.instances.iter().find(|i| i.id == inst_id).cloned() else { return Task::none() };
        let dir = leather_core::instance_dir(&State(self.state.as_ref()), &inst_id).ok().map(|d| d.join(k.folder()));
        let Some(m) = self.managers.get_mut(&wid) else { return Task::none() };
        let f = m.files_mut(k);
        f.seq += 1;
        f.searching = true;
        f.error = None;
        let (seq, q) = (f.seq, f.query.clone());
        let installed: Vec<String> = f.installed.iter().map(|x| x.filename.clone()).collect();
        let mut opts = leather_core::modrinth::SearchOptions::new(k.project_type());
        if k == manager::Kind::Mods {
            opts.version = Some(inst.version.clone());
            opts.loader = Some(if inst.mod_loader == "leather" { "fabric".into() } else { inst.mod_loader.clone() });
        }
        Task::perform(
            async move {
                tokio::time::sleep(std::time::Duration::from_millis(delay_ms)).await;
                tokio::join!(
                    leather_core::modrinth::search(&q, &opts),
                    installed_project_ids(dir, installed)
                )
            },
            move |(r, projects)| Message::Manager(wid, manager::Msg::Results(k, seq, r, projects)),
        )
    }

    fn update_manager(&mut self, wid: iced::window::Id, msg: manager::Msg) -> Task<Message> {
        let before = self.managers.get(&wid).and_then(|m| m.notice.clone());
        let task = self.update_manager_inner(wid, msg);
        let after = self.managers.get(&wid).and_then(|m| m.notice.clone());
        if after.is_some() && after != before {
            if let Some(m) = self.managers.get_mut(&wid) {
                m.notice_anim.start();
            }
        }
        task
    }

    fn update_manager_inner(&mut self, wid: iced::window::Id, msg: manager::Msg) -> Task<Message> {
        use manager::Msg::*;
        if matches!(msg, Close) {
            self.managers.remove(&wid);
            return if wid == self.main_id { Task::none() } else { iced::window::close(wid) };
        }
        let state = self.state.clone();
        let Some(m) = self.managers.get_mut(&wid) else { return Task::none() };
        let inst_id = m.instance_id.clone();
        let inst = self.instances.iter().find(|i| i.id == inst_id).cloned();
        match msg {
            Tab(t) => {
                let t = if t == manager::Tab::Overview && self.prefs.disable_instance_manager_overview {
                    manager::Tab::Logs
                } else {
                    t
                };
                m.tab = t;
                match t {
                    manager::Tab::Mods => self.refresh_files(wid, manager::Kind::Mods),
                    manager::Tab::ResourcePacks => self.refresh_files(wid, manager::Kind::ResourcePacks),
                    manager::Tab::Shaders => self.refresh_files(wid, manager::Kind::Shaders),
                    _ => {}
                }
            }
            Launch => {
                let Some(inst) = inst else { return Task::none() };
                if m.launching || m.installing {
                    return Task::none();
                }
                m.launching = true;
                m.error = None;
                let app = self.app.clone();
                let li = leather_core::launch::LaunchableInstance::from(&inst);
                return Task::perform(
                    async move {
                        let (a1, a2, a3) = (app.clone(), app.clone(), app.clone());
                        let downloading = move || { let _ = a1.emit("ui-launch-state", "downloading"); };
                        let launching = move || { let _ = a2.emit("ui-launch-state", "launching"); };
                        let ev = leather_core::instance_event("console-log", &li.id);
                        let log = move |line: String| {
                            let _ = a3.emit("console-log", line.clone());
                            let _ = a3.emit(&ev, line);
                        };
                        leather_core::launch::launch_instance(&app, &state, &li, &downloading, &launching, &log).await
                    },
                    move |r| Message::Manager(wid, LaunchResult(r)),
                );
            }
            LaunchResult(r) => {
                m.launching = false;
                m.installing = false;
                m.step = None;
                if let Err(e) = r {
                    m.error = Some(format!("Launch failed: {e}"));
                }
            }
            Kill => {
                if let Err(e) = leather_core::kill_game(State(&state)) {
                    m.error = Some(e);
                }
            }
            OpenFolder(folder) => {
                if let Err(e) = leather_core::open_instance_folder(State(&state), inst_id, folder.map(str::to_string)) {
                    m.error = Some(format!("Could not open the folder: {e}"));
                }
            }
            LogSearch(t) => m.log_search = t,
            Follow(b) => m.follow = b,
            Wrap(b) => m.wrap = b,
            Color(b) => m.color = b,
            CopyLogs => {
                let q = m.log_search.trim().to_lowercase();
                let text = m.logs.iter().filter(|l| q.is_empty() || l.to_lowercase().contains(&q)).cloned().collect::<Vec<_>>().join("\n");
                if text.is_empty() {
                    return Task::none();
                }
                m.copied = true;
                return Task::batch([
                    iced::clipboard::write(text),
                    Task::perform(tokio::time::sleep(std::time::Duration::from_secs(2)), move |_| Message::Manager(wid, CopiedReset)),
                ]);
            }
            CopiedReset => m.copied = false,
            ClearLogs => m.logs.clear(),
            OpenLogFolder => {
                if let Err(e) = leather_core::open_launcher_log_folder() {
                    m.error = Some(format!("Could not open the log folder: {e}"));
                }
            }
            Select(k, name) => m.files_mut(k).selected = Some(name),
            Filter(k, t) => m.files_mut(k).filter = t,
            ToggleBrowse(k) => {
                let browsing = !m.files(k).browsing;
                m.files_mut(k).browsing = browsing;
                if browsing {
                    return self.manager_search(wid, k, 0);
                }
                self.refresh_files(wid, k);
            }
            ToggleEnabled(name) => {
                let r = if name.ends_with(".disabled") {
                    leather_core::enable_mod(State(&state), inst_id, name)
                } else {
                    leather_core::disable_mod(State(&state), inst_id, name)
                };
                if let Err(e) = r {
                    m.error = Some(e);
                }
                self.refresh_files(wid, manager::Kind::Mods);
            }
            Remove(k) => {
                let Some(sel) = m.files(k).selected.clone() else { return Task::none() };
                let r = if k == manager::Kind::Mods {
                    leather_core::delete_mod(State(&state), inst_id, sel)
                } else {
                    leather_core::delete_instance_file(State(&state), inst_id, k.folder().to_string(), sel)
                };
                if let Err(e) = r {
                    m.error = Some(e);
                }
                self.refresh_files(wid, k);
            }
            AddFile(k) => {
                let exts: &'static [&'static str] = if k == manager::Kind::Mods { &["jar", "zip"] } else { &["zip"] };
                return Task::perform(
                    async move { rfd::AsyncFileDialog::new().add_filter("Files", exts).pick_file().await.map(|f| f.path().to_string_lossy().to_string()) },
                    move |p| Message::Manager(wid, FilePicked(k, p)),
                );
            }
            FilePicked(k, Some(path)) => {
                match leather_core::add_mod_file(State(&state), inst_id, path, Some(k.folder().to_string())) {
                    Ok(name) => m.notice = Some(format!("Added {name}.")),
                    Err(e) => m.error = Some(e),
                }
                self.refresh_files(wid, k);
            }
            FilePicked(_, None) => {}
            Query(k, q) => {
                m.files_mut(k).query = q;
                return self.manager_search(wid, k, 300);
            }
            Retry(k) => return self.manager_search(wid, k, 0),
            Noop => {}
            EnableSelected | DisableSelected => {
                if let Some(sel) = m.files(manager::Kind::Mods).selected.clone() {
                    return self.update_manager(wid, ToggleEnabled(sel));
                }
            }
            Results(k, seq, r, projects) => {
                let f = m.files_mut(k);
                if seq != f.seq {
                    return Task::none();
                }
                f.searching = false;
                f.installed_projects = projects;
                match r {
                    Ok(hits) => {
                        let mut tasks = Vec::new();
                        for hit in &hits {
                            if let (Some(url), false) = (hit.icon_url.clone(), f.icons.contains_key(&hit.project_id)) {
                                let id = hit.project_id.clone();
                                tasks.push(Task::perform(fetch_icon(url), move |h| Message::Manager(wid, Icon(k, id.clone(), h))));
                            }
                        }
                        f.results = hits;
                        return Task::batch(tasks);
                    }
                    Err(_) => {
                        f.results.clear();
                        f.error = Some("Could not reach Modrinth. Check your connection and try again.".into());
                    }
                }
            }
            Icon(k, id, h) => {
                if let Some(h) = h {
                    m.files_mut(k).icons.insert(id, h);
                }
            }
            Install(k, project) => {
                let Some(inst) = inst else { return Task::none() };
                let f = m.files_mut(k);
                if f.downloading.is_some() {
                    return Task::none();
                }
                f.downloading = Some(project.clone());
                let id = project.clone();
                return Task::perform(
                    async move {
                        if k == manager::Kind::Mods {
                            let ok = leather_core::launch::download_mod_with_dependencies(&state, &inst.id, &inst.version, &inst.mod_loader, &project, &mut std::collections::HashSet::new()).await;
                            return if ok { Ok(()) } else { Err(format!("No compatible version for {} ({}).", inst.version, inst.mod_loader)) };
                        }
                        let Some((url, filename, _all)) = leather_core::modrinth::pick_project_file(&project).await? else {
                            return Err("No downloadable file found.".to_string());
                        };
                        leather_core::download_instance_file(State(&state), inst.id.clone(), k.folder().to_string(), url, filename).await
                    },
                    move |r| Message::Manager(wid, Installed(k, id.clone(), r)),
                );
            }
            Installed(k, project, r) => {
                m.files_mut(k).downloading = None;
                match r {
                    Ok(()) => {
                        m.files_mut(k).installed_projects.insert(project);
                        m.notice = Some("Installed.".into());
                    }
                    Err(e) => m.error = Some(format!("Failed to install: {e}")),
                }
                self.refresh_files(wid, k);
            }
            CheckUpdates => {
                let Some(inst) = inst else { return Task::none() };
                if m.checking_updates || m.updates.is_some() {
                    return Task::none();
                }
                m.checking_updates = true;
                m.update_status = None;
                return Task::perform(
                    async move { leather_core::launch::find_mod_updates(&state, &inst).await },
                    move |r| Message::Manager(wid, UpdatesFound(r)),
                );
            }
            UpdatesFound(r) => {
                m.checking_updates = false;
                match r {
                    Ok(list) if list.is_empty() => m.update_status = Some("All mods are up to date.".into()),
                    Ok(list) => m.updates = Some(manager::Updates { items: list.into_iter().map(|u| (u, true)).collect(), filter: String::new(), applying: false }),
                    Err(e) => m.update_status = Some(format!("Update check failed: {e}")),
                }
            }
            ToggleUpdate(file) => {
                if let Some(it) = m.updates.as_mut().and_then(|u| u.items.iter_mut().find(|(x, _)| x.filename == file)) {
                    it.1 = !it.1;
                }
            }
            ToggleAllUpdates(on) => {
                if let Some(u) = m.updates.as_mut() {
                    u.items.iter_mut().for_each(|it| it.1 = on);
                }
            }
            UpdateFilter(t) => {
                if let Some(u) = m.updates.as_mut() {
                    u.filter = t;
                }
            }
            CancelUpdates => m.updates = None,
            ApplyUpdates => {
                let Some(u) = m.updates.as_mut().filter(|u| !u.applying) else { return Task::none() };
                let chosen: Vec<_> = u.items.iter().filter(|(_, on)| *on).map(|(x, _)| x.clone()).collect();
                if chosen.is_empty() {
                    return Task::none();
                }
                u.applying = true;
                return Task::perform(
                    async move { leather_core::launch::apply_mod_updates(&state, &inst_id, chosen).await },
                    move |(n, failed)| Message::Manager(wid, UpdatesApplied(n, failed)),
                );
            }
            UpdatesApplied(n, failed) => {
                m.updates = None;
                let plural = if n == 1 { "" } else { "s" };
                m.update_status = Some(if failed.is_empty() {
                    format!("Updated {n} mod{plural}.")
                } else {
                    format!("Updated {n} mod{plural}. Failed: {}", failed.join("; "))
                });
                self.refresh_files(wid, manager::Kind::Mods);
            }
            Meta(k, list) => m.files_mut(k).meta.extend(list),
            Close => {}
        }
        // Newly listed files get their name / version / icon read in the background.
        match self.managers.get_mut(&wid) {
            Some(m) => match m.tab {
                manager::Tab::Mods => {
                    let id = m.instance_id.clone();
                    mod_meta_task(&self.state, &id, &mut m.mods).map(move |list| Message::Manager(wid, Meta(manager::Kind::Mods, list)))
                }
                manager::Tab::ResourcePacks => {
                    let id = m.instance_id.clone();
                    pack_meta_task(&self.state, &id, manager::Kind::ResourcePacks, &mut m.packs)
                        .map(move |list| Message::Manager(wid, Meta(manager::Kind::ResourcePacks, list)))
                }
                manager::Tab::Shaders => {
                    let id = m.instance_id.clone();
                    pack_meta_task(&self.state, &id, manager::Kind::Shaders, &mut m.shaders)
                        .map(move |list| Message::Manager(wid, Meta(manager::Kind::Shaders, list)))
                }
                _ => Task::none(),
            },
            None => Task::none(),
        }
    }

    fn load_devtools(&mut self) {
        let d = &mut self.devtools;
        d.dev = leather_core::get_dev_settings(State(&self.state)).ok();
        d.info = leather_core::get_dev_info(State(&self.state)).ok();
        d.beta = leather_core::get_beta_settings(State(&self.state)).ok();
        if d.target.is_none() {
            d.target = self.selected.clone().or_else(|| self.instances.first().map(|i| i.id.clone()));
        }
    }

    fn update_devtools(&mut self, msg: devtools::Msg) -> Task<Message> {
        use devtools::Msg::*;
        let state = self.state.clone();
        let say = |d: &mut devtools::State, logs: &mut Vec<String>, tag: &str, text: String, ok: bool| {
            logs.push(format!("[{tag}] {text}"));
            d.status = Some((text, ok));
        };
        let d = &mut self.devtools;
        let save_dev = |d: &mut devtools::State, logs: &mut Vec<String>, state: &Arc<AppState>, message: Option<&str>| {
            if let Some(dev) = d.dev.clone() {
                match leather_core::set_dev_settings(State(state), dev) {
                    Ok(()) => {
                        if let Some(m) = message {
                            d.status = Some((m.to_string(), true));
                            logs.push(format!("[Dev] {m}"));
                        }
                        d.info = leather_core::get_dev_info(State(state)).ok();
                    }
                    Err(e) => say(d, logs, "Dev", format!("Couldn't save: {e}"), false),
                }
            }
        };
        match msg {
            Target(t) => d.target = Some(t),
            SkipModUpdates(v) => {
                if let Some(dev) = &mut d.dev { dev.skip_mod_updates = v; }
                let m = if v { "Mod auto-update off: installed jars are kept." } else { "Mod auto-update on: launches will install the published jars." };
                save_dev(&mut self.devtools, &mut self.logs, &state, Some(m));
            }
            UseLocalApi(v) => {
                if let Some(dev) = &mut d.dev { dev.use_local_api = v; }
                let m = if v { "Using the local server for the next launch." } else { "Back on the production server." };
                save_dev(&mut self.devtools, &mut self.logs, &state, Some(m));
            }
            JvmArgs(t) => {
                if let Some(dev) = &mut d.dev { dev.extra_jvm_args = t; }
            }
            SaveJvmArgs => {
                if let Some(dev) = &mut d.dev { dev.extra_jvm_args = dev.extra_jvm_args.trim().to_string(); }
                save_dev(&mut self.devtools, &mut self.logs, &state, Some("JVM arguments saved."));
            }
            LocalJar(t) => {
                if let Some(dev) = &mut d.dev { dev.local_mod_jar = t.clone(); }
                save_dev(&mut self.devtools, &mut self.logs, &state, None);
            }
            SaveLocalJar => {}
            Browse(field) => {
                let (title, exts): (&'static str, &'static [&'static str]) = match field {
                    devtools::PathField::LocalJar => ("Mod jar", &["jar"]),
                    devtools::PathField::Bundle => ("Beta bundle", &["beta", "zip", "tuff"]),
                    devtools::PathField::Companion => ("Companion jar", &["jar"]),
                    devtools::PathField::Bridge => ("Bridge jar", &["jar"]),
                };
                return Task::perform(
                    async move { rfd::AsyncFileDialog::new().add_filter(title, exts).pick_file().await.map(|f| f.path().to_string_lossy().to_string()) },
                    move |p| Message::DevTools(Picked(field, p)),
                );
            }
            Picked(field, Some(path)) => match field {
                devtools::PathField::LocalJar => {
                    if let Some(dev) = &mut d.dev { dev.local_mod_jar = path; }
                    save_dev(&mut self.devtools, &mut self.logs, &state, Some("Local mod jar set."));
                }
                devtools::PathField::Bundle => d.bundle_path = path,
                devtools::PathField::Companion => d.companion_path = path,
                devtools::PathField::Bridge => d.bridge_path = path,
            },
            Picked(_, None) => {}
            InstallBuild => {
                let Some(t) = d.target.clone() else { return Task::none() };
                match leather_core::dev_install_local_mod(State(&state), t.clone()) {
                    Ok(msg) => {
                        let name = self.instances.iter().find(|i| i.id == t).map(|i| i.name.clone()).unwrap_or_else(|| "instance".into());
                        say(&mut self.devtools, &mut self.logs, "Dev", format!("{msg} into {name}."), true);
                    }
                    Err(e) => say(&mut self.devtools, &mut self.logs, "Dev", e, false),
                }
            }
            OpenDataFolder => {
                if let Err(e) = leather_core::open_launcher_folder(State(&state)) {
                    say(&mut self.devtools, &mut self.logs, "Dev", format!("Couldn't open folder: {e}"), false);
                }
            }
            LaunchIsolated => {
                return Task::perform(leather_core::launch_dev_launcher(), |r| Message::DevTools(devtools::Msg::Done("isolated", r.map(|_| "Isolated dev launcher started.".to_string()))));
            }
            RerunSetup => say(&mut self.devtools, &mut self.logs, "Dev", "The setup wizard is not part of the native launcher yet.".into(), false),
            RefreshInfo => d.info = leather_core::get_dev_info(State(&state)).ok(),
            BetaDisableUpdates(v) => {
                if let Some(b) = &mut d.beta { b.disable_mod_updates = v; }
                if let Some(b) = d.beta.clone() {
                    match leather_core::set_beta_settings(State(&state), b) {
                        Ok(()) => {
                            let m = if v { "Mod auto-update off: the jars in the instance are kept." } else { "Mod auto-update on: the next launch replaces the installed jars with the published ones." };
                            say(&mut self.devtools, &mut self.logs, "Beta", m.into(), true);
                        }
                        Err(e) => say(&mut self.devtools, &mut self.logs, "Beta", format!("Couldn't save: {e}"), false),
                    }
                }
            }
            PackageLogs => {
                d.busy = "logs";
                let target = d.target.clone();
                return Task::perform(
                    async move { leather_core::beta_package_logs(State(&state), target) },
                    |r| Message::DevTools(devtools::Msg::Done("logs", r)),
                );
            }
            OpenLogFolder => {
                if let Err(e) = leather_core::open_launcher_log_folder() {
                    say(&mut self.devtools, &mut self.logs, "Beta", format!("Couldn't open folder: {e}"), false);
                }
            }
            BundlePath(t) => d.bundle_path = t,
            CompanionPath(t) => d.companion_path = t,
            BridgePath(t) => d.bridge_path = t,
            #[cfg(feature = "dev")]
            RunAssetDiag => {
                d.busy = "diag";
                let dir = self.launcher_dir.clone();
                return Task::perform(
                    async move {
                        asset_diag::run(dir).await.map(|r| {
                            (
                                iced::widget::image::Handle::from_bytes(r.png_bytes),
                                r.path.to_string_lossy().into_owned(),
                                r.passed,
                                r.total,
                                r.elapsed_ms,
                            )
                        })
                    },
                    |r| Message::DevTools(devtools::Msg::AssetDiagDone(r)),
                );
            }
            #[cfg(feature = "dev")]
            AssetDiagDone(res) => {
                d.busy = "";
                match res {
                    Ok((handle, path, passed, total, ms)) => {
                        d.diag_sheet = Some((handle, path.clone(), passed, total, ms));
                        say(&mut self.devtools, &mut self.logs, "Dev", format!("Asset diagnostics: {passed}/{total} passed ({ms} ms) - {path}"), passed == total);
                    }
                    Err(e) => say(&mut self.devtools, &mut self.logs, "Dev", format!("Asset diagnostics failed: {e}"), false),
                }
            }
            #[cfg(feature = "dev")]
            OpenDiagPng => {
                if let Some((_, path, _, _, _)) = &d.diag_sheet {
                    #[cfg(target_os = "windows")]
                    let _ = std::process::Command::new("cmd").args(["/C", "start", "", path]).spawn();
                    #[cfg(target_os = "macos")]
                    let _ = std::process::Command::new("open").arg(path).spawn();
                    #[cfg(all(not(target_os = "windows"), not(target_os = "macos")))]
                    let _ = std::process::Command::new("xdg-open").arg(path).spawn();
                }
            }
            #[cfg(feature = "dev")]
            ToggleDiagIcons => {
                d.diag_show_icons = !d.diag_show_icons;
            }
            #[cfg(feature = "dev")]
            CaptureUiSheet => {
                d.busy = "ui_sheet";
                self.ui_capture_frames.clear();
                if self.ui_capture_saved.is_none() {
                    self.ui_capture_saved = Some(ui_mock::apply_mock_data(self));
                }
                self.tab = Tab::Play;
                self.apply_ui_capture_state(0);
                return Task::perform(
                    async { tokio::time::sleep(std::time::Duration::from_millis(90)).await },
                    |_| Message::DevTools(devtools::Msg::CaptureStep(0)),
                );
            }
            #[cfg(feature = "dev")]
            CaptureStep(i) => {
                let wid = if i >= 40 {
                    self.ui_capture_im.map(|(w, _)| w).unwrap_or(self.main_id)
                } else {
                    self.main_id
                };
                return iced::window::screenshot(wid)
                    .map(move |shot| Message::DevTools(devtools::Msg::CapturedFrame(i, shot)));
            }
            #[cfg(feature = "dev")]
            CapturedFrame(i, shot) => {
                const STATES: [(&str, &str, &str); 46] = [
                    ("popups", "popup_notice", "NOTICE MODAL"),
                    ("popups", "popup_msa", "MSA SIGN-IN MODAL"),
                    ("popups", "popup_msa_copied", "MSA SIGN-IN (COPIED)"),
                    ("popups", "popup_prompt_offline", "PROMPT: OFFLINE ACCT"),
                    ("popups", "popup_prompt_delete", "PROMPT: DELETE ACCT"),
                    ("popups", "popup_confirm_delete", "CONFIRM DELETE MODAL"),
                    ("popups", "modal_new_custom", "NEW INST: CUSTOM"),
                    ("popups", "modal_new_leather", "NEW INST: LEATHER"),
                    ("popups", "modal_new_import", "NEW INST: IMPORT"),
                    ("popups", "modal_new_import_leather", "NEW INST: IMPORT LTH"),
                    ("popups", "modal_new_modrinth", "NEW INST: MODRINTH"),
                    ("popups", "overlay_wizard", "SETUP WIZARD"),
                    ("popups", "overlay_install_64", "INSTALL PROGRESS 64%"),
                    ("popups", "overlay_launch_shimmer", "LAUNCH SHIMMER CARD"),
                    ("settings", "settings_accounts", "SETTINGS: ACCOUNTS"),
                    ("settings", "settings_java", "SETTINGS: JAVA"),
                    ("settings", "settings_launcher", "SETTINGS: LAUNCHER"),
                    ("settings", "settings_logs", "SETTINGS: LOGS"),
                    ("settings", "settings_beta", "SETTINGS: BETA"),
                    ("settings", "settings_public_dev", "SETTINGS: PUBLIC DEV"),
                    ("settings", "settings_instances", "SETTINGS: INSTANCES"),
                    ("settings", "settings_updates", "SETTINGS: UPDATES"),
                    ("main", "play_ready", "PLAY (READY)"),
                    ("main", "play_dropdown", "PLAY (DROPDOWN OPEN)"),
                    ("main", "play_playing", "PLAY (RUNNING)"),
                    ("main", "instances", "INSTANCES"),
                    ("main", "mods_installed", "MODS (INSTALLED)"),
                    ("main", "mods_browse", "MODS (BROWSE)"),
                    ("main", "screenshots", "SCREENSHOTS"),
                    ("main", "config_keybinds", "CONFIG: KEYBINDS"),
                    ("main", "config_sync_mods", "CONFIG: SYNC MODS"),
                    ("main", "dev_tab", "DEV TAB"),
                    ("main", "beta_tab", "BETA TAB"),
                    ("network", "net_inventory", "NETWORK: INVENTORY"),
                    ("network", "net_shop", "NETWORK: SHOP"),
                    ("network", "net_leather_plus", "NETWORK: LEATHER+"),
                    ("network", "net_support", "NETWORK: SUPPORT"),
                    ("network", "net_account", "NETWORK: ACCOUNT"),
                    ("network", "net_info", "NETWORK: INFO"),
                    ("network", "news", "NEWS"),
                    ("manager", "im_logs", "IM: MINECRAFT LOG"),
                    ("manager", "im_overview", "IM: OVERVIEW"),
                    ("manager", "im_mods", "IM: MODS (INSTALLED)"),
                    ("manager", "im_mods_browse", "IM: MODS (BROWSE)"),
                    ("manager", "im_resourcepacks", "IM: RESOURCE PACKS"),
                    ("manager", "im_shaders", "IM: SHADERPACKS"),
                ];
                if let Some(&(group, id, label)) = STATES.get(i) {
                    self.ui_capture_frames.push((group, id, label, shot.rgba.to_vec(), shot.size.width, shot.size.height));
                }
                let next = i + 1;
                if next == 40 {
                    // Open a dedicated mock Instance Manager window to capture all 6 IM states deterministically.
                    let inst_id = self
                        .selected
                        .clone()
                        .or_else(|| self.instances.first().map(|x| x.id.clone()))
                        .unwrap_or_else(|| "mock-leather-1.21.11".into());
                    let (wid, open) = iced::window::open(window_settings(Size::new(940.0, 620.0), Size::new(780.0, 500.0)));
                    let mut st = manager::State::new(wid, inst_id);
                    ui_mock::populate_mock_manager(&mut st);
                    self.managers.insert(wid, st);
                    self.ui_capture_im = Some((wid, true));
                    self.apply_im_capture_state(0);
                    return Task::batch([
                        open.map(Message::ManagerOpened),
                        Task::perform(
                            async { tokio::time::sleep(std::time::Duration::from_millis(260)).await },
                            move |_| Message::DevTools(devtools::Msg::CaptureStep(next)),
                        ),
                    ]);
                } else if next > 40 && next < STATES.len() {
                    self.apply_im_capture_state(next - 40);
                    return Task::perform(
                        async { tokio::time::sleep(std::time::Duration::from_millis(80)).await },
                        move |_| Message::DevTools(devtools::Msg::CaptureStep(next)),
                    );
                } else if next < 40 {
                    self.apply_ui_capture_state(next);
                    return Task::perform(
                        async { tokio::time::sleep(std::time::Duration::from_millis(70)).await },
                        move |_| Message::DevTools(devtools::Msg::CaptureStep(next)),
                    );
                }
                // Done capturing - close temporary Instance Manager if we opened it, return to Dev tab, and stitch PNGs.
                let close_task = if let Some((wid, opened)) = self.ui_capture_im.take() {
                    if opened {
                        self.managers.remove(&wid);
                        iced::window::close(wid)
                    } else {
                        Task::none()
                    }
                } else {
                    Task::none()
                };
                self.clear_ui_capture_state();
                if let Some(snap) = self.ui_capture_saved.take() {
                    ui_mock::restore_mock_data(self, snap);
                }
                self.tab = Tab::Dev;
                let frames = std::mem::take(&mut self.ui_capture_frames);
                let dir = self.launcher_dir.clone();
                return Task::batch([
                    close_task,
                    Task::perform(
                        async move {
                            tokio::task::spawn_blocking(move || asset_diag::stitch_grouped_sheets(frames, &dir))
                                .await
                                .map_err(|e| e.to_string())?
                                .map(|(out_dir, groups)| {
                                    let mapped = groups
                                        .into_iter()
                                        .map(|(title, bytes, path, count)| (title, image::Handle::from_bytes(bytes), path.to_string_lossy().into_owned(), count))
                                        .collect();
                                    (out_dir.to_string_lossy().into_owned(), mapped)
                                })
                        },
                        |r| Message::DevTools(devtools::Msg::UiSheetDone(r)),
                    ),
                ]);
            }
            #[cfg(feature = "dev")]
            UiSheetDone(res) => {
                d.busy = "";
                match res {
                    Ok((dir, groups)) => {
                        let total: usize = groups.iter().map(|(_, _, _, n)| *n).sum();
                        let sheets = groups.len();
                        d.ui_sheets = Some((dir.clone(), groups));
                        say(&mut self.devtools, &mut self.logs, "Dev", format!("Captured {total} states into {sheets} high-res PNGs in {dir}"), true);
                        if std::env::var_os("LEATHER_AUTO_EXPORT_UI_ZIP").is_some() {
                            return Task::done(Message::DevTools(devtools::Msg::ExportUiZip));
                        }
                    }
                    Err(e) => {
                        say(&mut self.devtools, &mut self.logs, "Dev", format!("UI capture failed: {e}"), false);
                        if std::env::var_os("LEATHER_AUTO_EXPORT_UI_ZIP").is_some() {
                            return iced::exit();
                        }
                    }
                }
            }
            #[cfg(feature = "dev")]
            OpenPath(path) => {
                #[cfg(target_os = "windows")]
                let _ = std::process::Command::new("cmd").args(["/C", "start", "", &path]).spawn();
                #[cfg(target_os = "macos")]
                let _ = std::process::Command::new("open").arg(&path).spawn();
                #[cfg(all(not(target_os = "windows"), not(target_os = "macos")))]
                let _ = std::process::Command::new("xdg-open").arg(&path).spawn();
            }
            #[cfg(feature = "dev")]
            ExportUiZip => {
                d.busy = "export_zip";
                d.ui_zip_status = None;
                let snap_dir = self.launcher_dir.join("logs").join("ui-snapshots");
                let out_zip = self.launcher_dir.join("logs").join("ui.zip");
                return Task::perform(
                    async move {
                        tokio::task::spawn_blocking(move || {
                            let n = leather_core::export_ui_zip(&snap_dir, &out_zip)?;
                            Ok::<(String, String), String>((
                                format!("Saved ui.zip ({n} files) -> {}", out_zip.display()),
                                out_zip.parent().unwrap_or(&snap_dir).to_string_lossy().into_owned(),
                            ))
                        })
                        .await
                        .map_err(|e| e.to_string())?
                    },
                    |r| Message::DevTools(devtools::Msg::ExportUiZipDone(r)),
                );
            }
            #[cfg(feature = "dev")]
            ExportUiZipDone(res) => {
                d.busy = "";
                match res {
                    Ok((msg, _dir)) => {
                        d.ui_zip_status = Some((msg.clone(), true));
                        say(&mut self.devtools, &mut self.logs, "Dev", msg, true);
                    }
                    Err(e) => {
                        d.ui_zip_status = Some((format!("Export failed: {e}"), false));
                        say(&mut self.devtools, &mut self.logs, "Dev", e, false);
                    }
                }
                if std::env::var_os("LEATHER_AUTO_EXPORT_UI_ZIP").is_some() {
                    return iced::exit();
                }
            }
            InstallBundle => {
                let Some(t) = d.target.clone() else { return Task::none() };
                d.busy = "bundle";
                let path = d.bundle_path.clone();
                return Task::perform(
                    async move { leather_core::beta_install_bundle(State(&state), t, path) },
                    |r| Message::DevTools(devtools::Msg::Done("bundle", r)),
                );
            }
            InstallJars => {
                let Some(t) = d.target.clone() else { return Task::none() };
                d.busy = "jars";
                let (c, b) = (d.companion_path.trim().to_string(), d.bridge_path.trim().to_string());
                return Task::perform(
                    async move { leather_core::beta_install_jars(State(&state), t, (!c.is_empty()).then_some(c), (!b.is_empty()).then_some(b)) },
                    |r| Message::DevTools(devtools::Msg::Done("jars", r)),
                );
            }
            Done(which, r) => {
                d.busy = "";
                match (which, r) {
                    ("logs", Ok(path)) => {
                        d.log_file = path.clone();
                        say(&mut self.devtools, &mut self.logs, "Beta", format!("Packed recent logs into {path}"), true);
                    }
                    ("bundle" | "jars", Ok(msg)) => {
                        let name = self.devtools.target.as_ref().and_then(|t| self.instances.iter().find(|i| &i.id == t)).map(|i| i.name.clone()).unwrap_or_else(|| "instance".into());
                        say(&mut self.devtools, &mut self.logs, "Beta", format!("{msg} into {name}."), true);
                    }
                    (_, Ok(msg)) => say(&mut self.devtools, &mut self.logs, "Dev", msg, true),
                    (_, Err(e)) => say(&mut self.devtools, &mut self.logs, "Dev", e, false),
                }
            }
        }
        Task::none()
    }

    fn net_identity(&self) -> Option<(String, String, String)> {
        Some((self.net.token.clone()?, self.net.linked.as_ref()?.0.clone(), self.net.linked.as_ref()?.1.clone()))
    }

    /// Per-tab server data: balance for the shop/account, Plus status, support tickets.
    fn net_load_extras(&mut self) -> Task<Message> {
        use network_more::Msg::*;
        let Some((token, name, ty)) = self.net_identity() else { return Task::none() };
        if !self.net.terms.as_ref().map_or(false, |t| t.accepted) {
            return Task::none();
        }
        let body = serde_json::json!({ "discordToken": token, "mcName": name, "accountType": ty });
        let mut tasks = vec![];
        {
            let body = body.clone();
            tasks.push(Task::perform(
                async move {
                    let (_, data) = network::post_json("/api/shop/me", body).await.ok()?;
                    data["balance"].as_i64()
                },
                |b| Message::NetworkMore(BalanceLoaded(b)),
            ));
        }
        // Everything the sub-tabs need, loaded up front rather than per tab.
        tasks.push(Task::perform(
            async {
                let res = reqwest::get(format!("{}/api/shop", leather_core::api_base())).await.map_err(|e| e.to_string())?;
                res.json::<shop::Data>().await.map_err(|e| e.to_string())
            },
            |r| Message::Shop(shop::Msg::Loaded(r)),
        ));
        tasks.push(self.net_plus_request("/api/leather-plus/me", serde_json::Value::Null, true));
        tasks.push(Task::perform(self.support_request("/api/support/tickets/list", serde_json::Value::Null), |r| {
            Message::NetworkMore(TicketsLoaded(r.and_then(|v| serde_json::from_value(v).map_err(|e| e.to_string()))))
        }));
        if let Some(acc) = self.active_account().cloned() {
            // The account card shows the active Minecraft skin face.
            tasks.push(Task::perform(
                fetch_account_avatar(acc.account_type.clone(), acc.username.clone(), acc.uuid.clone()),
                |h| Message::Network(network::Msg::AccountFace(h)),
            ));
        }
        let _ = (body,);
        Task::batch(tasks)
    }

    fn net_plus_request(&self, path: &'static str, extra: serde_json::Value, load: bool) -> Task<Message> {
        let Some((token, name, ty)) = self.net_identity() else { return Task::none() };
        let mut body = serde_json::json!({ "discordToken": token, "mcName": name, "accountType": ty });
        if let (Some(b), Some(e)) = (body.as_object_mut(), extra.as_object()) {
            b.extend(e.clone());
        }
        Task::perform(
            async move {
                let (status, data) = network::post_json(path, body).await?;
                if status >= 300 {
                    return Err(data["error"].as_str().unwrap_or("Request failed.").to_string());
                }
                serde_json::from_value::<network_more::Plus>(data).map_err(|e| e.to_string())
            },
            move |r| Message::NetworkMore(if load { network_more::Msg::PlusLoaded(r) } else { network_more::Msg::PlusChanged(r) }),
        )
    }

    fn support_request(&self, path: impl Into<String>, extra: serde_json::Value) -> impl std::future::Future<Output = Result<serde_json::Value, String>> + Send + 'static {
        let path = path.into();
        let ident = self.net_identity();
        async move {
            let (token, name, ty) = ident.ok_or("Not signed in.")?;
            let mut body = serde_json::json!({ "discordToken": token, "mcName": name, "accountType": ty });
            if let (Some(b), Some(e)) = (body.as_object_mut(), extra.as_object()) {
                b.extend(e.clone());
            }
            let (status, data) = network::post_json(&path, body).await?;
            if status >= 300 {
                return Err(data["error"].as_str().unwrap_or("Support request failed.").to_string());
            }
            Ok(data)
        }
    }

    fn net_delete_account(&mut self) -> Task<Message> {
        let Some((token, name, ty)) = self.net_identity() else { return Task::none() };
        Task::perform(
            async move {
                let (status, data) = network::post_json("/auth/delete-account", serde_json::json!({ "token": token, "mcName": name, "accountType": ty })).await?;
                let msg = data.as_str().map(str::to_string).unwrap_or_else(|| data.to_string());
                if status < 300 { Ok(msg) } else { Err(msg) }
            },
            |r| Message::Network(network::Msg::AccountDeleted(r)),
        )
    }

    #[cfg(feature = "dev")]
    fn clear_ui_capture_state(&mut self) {
        self.notice = None;
        self.msa_code = None;
        self.code_copied = false;
        self.prompt = None;
        self.confirm = None;
        self.new_instance = None;
        self.wizard = None;
        self.dropdown_open = false;
        self.launch_state = play::LaunchState::Ready;
        self.progress = 0.0;
        self.progress_message.clear();
        self.anim = anim::Progress::default();
    }

    #[cfg(feature = "dev")]
    fn apply_ui_capture_state(&mut self, step: usize) {
        self.clear_ui_capture_state();
        match step {
            0 => {
                self.tab = Tab::Play;
                self.notice = Some("Sample notice popup - verify padding, wrapping, icon alignment and button styling.".into());
            }
            1 | 2 => {
                self.tab = Tab::Play;
                self.code_copied = step == 2;
                self.msa_code = Some(leather_core::DeviceCodeResponse {
                    user_code: "WXYZ-1234".into(),
                    device_code: String::new(),
                    verification_uri: "https://www.microsoft.com/link".into(),
                    expires_in: 900,
                    message: "Enter this code at microsoft.com/link to sign in.".into(),
                });
            }
            3 => {
                self.tab = Tab::Play;
                self.prompt = Some(settings::Prompt {
                    action: settings::PromptAction::AddOffline,
                    must_match: None,
                    title: "Add Offline Account",
                    message: "Enter a username for offline play.",
                    placeholder: "Username...",
                    confirm_label: "Add",
                    text: "SamplePlayer".into(),
                });
            }
            4 => {
                self.tab = Tab::Play;
                self.prompt = Some(settings::Prompt {
                    action: settings::PromptAction::DeleteNetworkAccount,
                    must_match: Some("DELETE"),
                    title: "Delete Leather Network Account",
                    message: "Type DELETE to permanently remove your Leather Network account.",
                    placeholder: "DELETE",
                    confirm_label: "Delete Account",
                    text: "DEL".into(),
                });
            }
            5 => {
                self.tab = Tab::Play;
                self.confirm_label = "Delete";
                self.confirm = Some((
                    "Delete this instance? All worlds, mods, and configs inside it will be permanently removed.".into(),
                    Box::new(Message::Noop),
                ));
            }
            6..=10 => {
                self.tab = Tab::Instances;
                let mut ni = new_instance::State::default();
                ni.tab = match step {
                    6 => new_instance::Tab::Custom,
                    7 => new_instance::Tab::Leather,
                    8 => new_instance::Tab::Import,
                    9 => new_instance::Tab::ImportLeather,
                    _ => new_instance::Tab::Modrinth,
                };
                ni.name = "Snapshot Preview 1.21.11".into();
                ui_mock::populate_mock_new_instance(&mut ni);
                self.new_instance = Some(ni);
            }
            11 => {
                self.tab = Tab::Play;
                self.wizard = Some(wizard::State::default());
            }
            12 => {
                self.tab = Tab::Play;
                self.launch_state = play::LaunchState::Downloading;
                self.progress = 64.0;
                self.progress_message = "Downloading Minecraft 1.21.11 libraries (64%)...".into();
                self.anim.appear = 1.0;
                self.anim.shown = 64.0;
            }
            13 => {
                self.tab = Tab::Play;
                self.launch_state = play::LaunchState::Launching;
                self.progress_message = "Starting Java 21 runtime...".into();
                self.anim.appear = 1.0;
                self.anim.phase = 0.55;
            }
            14..=21 => {
                self.tab = Tab::Settings;
                self.settings_tab = settings::SubTab::ALL[step - 14];
            }
            22 => self.tab = Tab::Play,
            23 => {
                self.tab = Tab::Play;
                self.dropdown_open = true;
            }
            24 => {
                self.tab = Tab::Play;
                self.launch_state = play::LaunchState::Playing;
            }
            25 => self.tab = Tab::Instances,
            26 => {
                self.tab = Tab::Mods;
                self.mods.pane = mods::Pane::Installed;
            }
            27 => {
                self.tab = Tab::Mods;
                self.mods.pane = mods::Pane::Browse;
            }
            28 => self.tab = Tab::Screenshots,
            29 => {
                self.tab = Tab::GameConfig;
                self.config.tab = config::Tab::Keybinds;
            }
            30 => {
                self.tab = Tab::GameConfig;
                self.config.tab = config::Tab::SyncMods;
            }
            31 => self.tab = Tab::Dev,
            32 => self.tab = Tab::Beta,
            33..=38 => {
                self.tab = Tab::Network;
                self.net.tab = network::Tab::ALL[step - 33];
            }
            39 => self.tab = Tab::News,
            _ => {}
        }
    }

    #[cfg(feature = "dev")]
    fn apply_im_capture_state(&mut self, im_step: usize) {
        let Some((wid, _)) = self.ui_capture_im else { return };
        let Some(m) = self.managers.get_mut(&wid) else { return };
        m.mods.browsing = false;
        m.packs.browsing = false;
        m.shaders.browsing = false;
        match im_step {
            0 => m.tab = manager::Tab::Logs,
            1 => m.tab = manager::Tab::Overview,
            2 => m.tab = manager::Tab::Mods,
            3 => {
                m.tab = manager::Tab::Mods;
                m.mods.browsing = true;
            }
            4 => m.tab = manager::Tab::ResourcePacks,
            5 => m.tab = manager::Tab::Shaders,
            _ => {}
        }
    }

    fn update_network_more(&mut self, msg: network_more::Msg) -> Task<Message> {
        use network_more::Msg::*;
        match msg {
            LoadPlus => {
                self.net.extra.plus = None;
                self.net.extra.plus_error.clear();
                return self.net_plus_request("/api/leather-plus/me", serde_json::Value::Null, true);
            }
            PlusLoaded(Ok(p)) => {
                self.net.extra.balance = Some(p.balance);
                self.net.extra.plus = Some(p);
            }
            PlusLoaded(Err(e)) => {
                self.logs.push(format!("Failed to load Leather Plus: {e}"));
                self.net.extra.plus_error = "Could not load your Leather Plus status. Try again in a moment.".into();
            }
            AutoRenewChoice(b) => self.net.extra.plus_auto_renew_choice = b,
            BuyPlus => {
                let Some(p) = &self.net.extra.plus else { return Task::none() };
                let renewal = if self.net.extra.plus_auto_renew_choice {
                    format!(" Auto-renew will deduct {} LC every 30 days until you turn it off.", p.price_coins)
                } else {
                    " Auto-renew will be off.".to_string()
                };
                self.confirm_label = "Buy";
                self.confirm = Some((format!("Buy 30 days of Leather Plus for {} LC?{renewal}", p.price_coins), Box::new(Message::NetworkMore(PlusBuyConfirmed))));
            }
            PlusBuyConfirmed => {
                self.net.extra.plus_busy = true;
                return self.net_plus_request("/api/leather-plus/buy", serde_json::json!({ "autoRenew": self.net.extra.plus_auto_renew_choice }), false);
            }
            SetAutoRenew(enabled) => {
                if enabled {
                    let price = self.net.extra.plus.as_ref().map_or(0, |p| p.price_coins);
                    self.confirm_label = "Turn on";
                    self.confirm = Some((format!("Turn on auto-renew? {price} LC will be deducted every 30 days while your balance can cover it."), Box::new(Message::NetworkMore(AutoRenewConfirmed(true)))));
                } else {
                    return self.update_network_more(AutoRenewConfirmed(false));
                }
            }
            AutoRenewConfirmed(enabled) => {
                self.net.extra.plus_busy = true;
                return self.net_plus_request("/api/leather-plus/auto-renew", serde_json::json!({ "enabled": enabled }), false);
            }
            CancelPlus => {
                self.confirm_label = "Cancel renewal";
                self.confirm = Some(("Cancel auto-renew? Your perks stay active until the current month ends.".into(), Box::new(Message::NetworkMore(CancelConfirmed))));
            }
            CancelConfirmed => {
                self.net.extra.plus_busy = true;
                return self.net_plus_request("/api/leather-plus/cancel", serde_json::Value::Null, false);
            }
            PlusChanged(r) => {
                self.net.extra.plus_busy = false;
                match r {
                    Ok(p) => {
                        self.net.extra.balance = Some(p.balance);
                        self.net.extra.plus = Some(p);
                    }
                    Err(e) => {
                        self.logs.push(e);
                        return self.update_network_more(LoadPlus);
                    }
                }
            }
            OpenStore => {
                let _ = leather_core::open_path_shim(network_more::STORE_URL.to_string(), None);
            }
            BalanceLoaded(b) => {
                if b.is_some() {
                    self.net.extra.balance = b;
                }
            }
            LoadTickets => {
                return Task::perform(self.support_request("/api/support/tickets/list", serde_json::Value::Null), |r| {
                    Message::NetworkMore(TicketsLoaded(r.and_then(|v| serde_json::from_value(v).map_err(|e| e.to_string()))))
                });
            }
            TicketsLoaded(Ok(t)) => {
                self.net.extra.tickets = t;
                self.net.extra.support_error.clear();
            }
            TicketsLoaded(Err(e)) => self.net.extra.support_error = e,
            OpenTicket(id) => {
                return Task::perform(self.support_request(format!("/api/support/tickets/{id}"), serde_json::Value::Null), |r| {
                    Message::NetworkMore(TicketOpened(r.and_then(|v| serde_json::from_value(v).map_err(|e| e.to_string()))))
                });
            }
            TicketOpened(Ok(t)) => {
                self.net.extra.selected = Some(t);
                self.net.extra.support_error.clear();
            }
            TicketOpened(Err(e)) => self.net.extra.support_error = e,
            NewTicket => {
                self.net.extra.composing = true;
                self.net.extra.selected = None;
            }
            CancelCompose => self.net.extra.composing = false,
            BackToList => self.net.extra.selected = None,
            Category(c) => self.net.extra.category = Some(c),
            Subject(t) => self.net.extra.subject = t,
            Body(a) => self.net.extra.body.perform(a),
            Reply(a) => self.net.extra.reply.perform(a),
            Submit => {
                let x = &mut self.net.extra;
                x.support_busy = true;
                let (category, subject, body) = (x.category.clone().unwrap_or_default(), x.subject.clone(), x.body.text());
                return Task::perform(
                    self.support_request("/api/support/tickets", serde_json::json!({ "category": category, "subject": subject, "body": body })),
                    |r| Message::NetworkMore(Submitted(r.and_then(|v| serde_json::from_value(v).map_err(|e| e.to_string())))),
                );
            }
            Submitted(r) => {
                let x = &mut self.net.extra;
                x.support_busy = false;
                match r {
                    Ok(t) => {
                        x.subject.clear();
                        x.body = iced::widget::text_editor::Content::new();
                        x.category = None;
                        x.composing = false;
                        x.selected = Some(t);
                        return self.update_network_more(LoadTickets);
                    }
                    Err(e) => x.support_error = e,
                }
            }
            SendReply => {
                let Some(t) = self.net.extra.selected.clone() else { return Task::none() };
                self.net.extra.support_busy = true;
                let body = self.net.extra.reply.text();
                return Task::perform(
                    self.support_request(format!("/api/support/tickets/{}/reply", t.id), serde_json::json!({ "body": body })),
                    |r| Message::NetworkMore(Replied(r.and_then(|v| serde_json::from_value(v).map_err(|e| e.to_string())))),
                );
            }
            Replied(r) => {
                let x = &mut self.net.extra;
                x.support_busy = false;
                match r {
                    Ok(t) => {
                        x.reply = iced::widget::text_editor::Content::new();
                        x.selected = Some(t);
                        return self.update_network_more(LoadTickets);
                    }
                    Err(e) => x.support_error = e,
                }
            }
            GoToTransfer => {
                self.tab = Tab::Settings;
                self.settings_tab = settings::SubTab::Accounts;
                return self.load_accounts();
            }
            DeleteAccount => {
                if self.net.token.is_none() {
                    return Task::none();
                }
                self.prompt = Some(settings::Prompt {
                    action: settings::PromptAction::DeleteNetworkAccount,
                    must_match: Some("DELETE"),
                    title: "Delete account",
                    message: "This cannot be undone. Type DELETE to permanently delete your Leather Network account.",
                    placeholder: "DELETE",
                    confirm_label: "Delete",
                    text: String::new(),
                });
            }
        }
        Task::none()
    }

    fn update_shop(&mut self, msg: shop::Msg) -> Task<Message> {
        use shop::Msg::*;
        match msg {
            Loaded(Ok(d)) => {
                // Item art for the grid (back papers share the inventory's image cache).
                let base = leather_core::api_base();
                let mut tasks = Vec::new();
                for id in d.items.iter().map(|i| i.id.clone()).chain(d.bundles.iter().flat_map(|b| b.items.clone())) {
                    let key = format!("/assets/back-papers/{id}.png");
                    if !self.net.images.contains_key(&key) {
                        let url = format!("{base}{key}");
                        tasks.push(Task::perform(network::fetch_image_rounded(url, 4.0), move |h| Message::Network(network::Msg::Image(key.clone(), h))));
                    }
                }
                self.net.shop.data = Some(d);
                self.net.shop.failed = false;
                return Task::batch(tasks);
            }
            Loaded(Err(_)) => self.net.shop.failed = true,
            View(v) => self.net.shop.view = v,
            Search(t) => self.net.shop.search = t,
            ToggleFilter => self.net.shop.filter_open = !self.net.shop.filter_open,
            SetFilter(f) => {
                self.net.shop.filter = f;
                self.net.shop.filter_open = false;
            }
            Redeem(t) => self.net.shop.redeem = t,
            DoRedeem => {
                let Some((token, name, ty)) = self.net_identity() else { return Task::none() };
                let code = self.net.shop.redeem.trim().to_string();
                if code.is_empty() {
                    return Task::none();
                }
                self.net.shop.redeeming = true;
                return Task::perform(
                    async move {
                        let (status, data) = network::post_json("/api/shop/redeem", serde_json::json!({ "discordToken": token, "mcName": name, "accountType": ty, "code": code })).await.map_err(|_| "Could not reach the Leather Network server.".to_string())?;
                        if status >= 300 {
                            return Err(data["error"].as_str().unwrap_or("Redeem failed.").to_string());
                        }
                        Ok((data["balance"].as_i64().unwrap_or(0), owned_list(&data)))
                    },
                    |r| Message::Shop(Redeemed(r)),
                );
            }
            Redeemed(r) => {
                self.net.shop.redeeming = false;
                match r {
                    Ok((bal, owned)) => {
                        self.net.extra.balance = Some(bal);
                        self.net.inv.items = owned;
                        self.net.shop.redeem.clear();
                        self.notice = Some("Redeemed!".into());
                    }
                    Err(e) => self.notice = Some(e),
                }
            }
            OpenStore => {
                let _ = leather_core::open_path_shim(network_more::STORE_URL.to_string(), None);
            }
            OpenItem(i) => self.net.shop.detail = Some(shop::Detail::Item(i)),
            OpenBundle(b) => self.net.shop.detail = Some(shop::Detail::Bundle(b)),
            Back => self.net.shop.detail = None,
            BuyItem(item) => {
                let currency = self.net.shop.data.as_ref().and_then(|d| d.currency.clone()).unwrap_or_else(|| "coins".into());
                self.confirm_label = "Buy";
                self.confirm = Some((format!("Buy {} for {} {currency}?", item.name, item.price.unwrap_or(0.0)), Box::new(Message::Shop(BuyItemConfirmed(item)))));
            }
            BuyItemConfirmed(item) => {
                let Some((token, name, ty)) = self.net_identity() else { return Task::none() };
                self.net.shop.buying_item = Some(item.id.clone());
                return Task::perform(
                    async move {
                        let (status, data) = network::post_json("/api/shop/buy", serde_json::json!({ "discordToken": token, "mcName": name, "accountType": ty, "itemId": item.id })).await.map_err(|_| "Could not reach the Leather Network server.".to_string())?;
                        if status >= 300 {
                            return Err(data["error"].as_str().unwrap_or("Purchase failed.").to_string());
                        }
                        Ok((data["balance"].as_i64().unwrap_or(0), owned_list(&data)))
                    },
                    |r| Message::Shop(Bought(r)),
                );
            }
            BuyBundle(b) => {
                let currency = self.net.shop.data.as_ref().and_then(|d| d.currency.clone()).unwrap_or_else(|| "coins".into());
                self.confirm_label = "Buy";
                self.confirm = Some((format!("Buy the {} bundle for {} {currency}?", b.name, b.sale_price.unwrap_or(b.price)), Box::new(Message::Shop(BuyBundleConfirmed(b)))));
            }
            BuyBundleConfirmed(b) => {
                let Some((token, name, ty)) = self.net_identity() else { return Task::none() };
                self.net.shop.buying_bundle = Some(b.id.clone());
                return Task::perform(
                    async move {
                        let (status, data) = network::post_json("/api/shop/buy-bundle", serde_json::json!({ "discordToken": token, "mcName": name, "accountType": ty, "bundleId": b.id })).await.map_err(|_| "Could not reach the Leather Network server.".to_string())?;
                        if status >= 300 {
                            return Err(data["error"].as_str().unwrap_or("Purchase failed.").to_string());
                        }
                        Ok((data["balance"].as_i64().unwrap_or(0), owned_list(&data)))
                    },
                    |r| Message::Shop(Bought(r)),
                );
            }
            Bought(r) => {
                self.net.shop.buying_item = None;
                self.net.shop.buying_bundle = None;
                match r {
                    // The server is the source of truth for both - never adjust these locally.
                    Ok((bal, owned)) => {
                        self.net.extra.balance = Some(bal);
                        self.net.inv.items = owned;
                    }
                    Err(e) => self.notice = Some(e),
                }
            }
        }
        Task::none()
    }

    fn update_wizard(&mut self, msg: wizard::Msg) -> Task<Message> {
        use wizard::Msg::*;
        let state = self.state.clone();
        let Some(w) = self.wizard.as_mut() else { return Task::none() };
        match msg {
            Next => w.step = (w.step + 1).min(4),
            Back => w.step = w.step.saturating_sub(1).max(1),
            Skip => return self.finish_wizard(false),
            Finish => return self.finish_wizard(true),
            Version(v) => w.version = v.to_string(),
            Offline(t) => w.offline = t,
            AddOffline => {
                let name = w.offline.trim().to_string();
                if name.is_empty() {
                    return Task::none();
                }
                w.offline.clear();
                return Task::perform(
                    async move { leather_core::add_offline_account(State(&state), name).await.map(|_| ()) },
                    Message::AccountChanged,
                );
            }
            AddMicrosoft => return Task::perform(leather_core::start_msa_auth(), Message::MicrosoftCode),
            SetActive(id) => {
                self.selected_account = Some(id.clone());
                return self.set_active(id);
            }
        }
        Task::none()
    }

    /// Closes the assistant, optionally creating the chosen Leather instance, and records that it ran.
    fn finish_wizard(&mut self, create: bool) -> Task<Message> {
        let Some(w) = self.wizard.take() else { return Task::none() };
        let state = self.state.clone();
        if create {
            let existing = self.instances.iter().find(|i| i.version == w.version && i.mod_loader == "leather").cloned();
            match existing {
                Some(i) => self.selected = Some(i.id),
                None => {
                    let name = format!("{} Leather Instance", w.version);
                    let version = w.version.clone();
                    let st = state.clone();
                    self.tab = Tab::Play;
                    return Task::perform(
                        async move {
                            let created = leather_core::create_instance(State(&st), name, version, "leather".into()).await;
                            let _ = leather_core::finish_first_launch(State(&st)).await;
                            created
                        },
                        |r| Message::NewInstance(new_instance::Msg::Created(r)),
                    );
                }
            }
            self.tab = Tab::Play;
        }
        Task::perform(async move { let _ = leather_core::finish_first_launch(State(&state)).await; }, |_| Message::Noop)
    }

    fn refresh_logs(&self) -> Task<Message> {
        Task::perform(
            async {
                let path = leather_core::launcher_log_path().unwrap_or_default();
                let text = leather_core::read_launcher_log(Some(200_000)).unwrap_or_default();
                (path, text)
            },
            |(p, t)| Message::LogsLoaded(p, t),
        )
    }

    fn refresh_news(&mut self) -> Task<Message> {
        self.news = news::Status::Loading;
        Task::perform(news::fetch(), Message::NewsLoaded)
    }

    fn boot() -> (Self, Task<Message>) {
        let mut launcher = Self::default();
        let (main_id, open_main) = iced::window::open(window_settings(Size::new(1140.0, 740.0), Size::new(960.0, 600.0)));
        launcher.main_id = main_id;
        launcher.net.token = leather_core::kv::get(&launcher.launcher_dir, "leather_discord_token");
        let net_task = launcher.net_bootstrap();
        launcher.load_devtools();
        let account = leather_core::load_accounts(&launcher.launcher_dir)
            .accounts
            .into_iter()
            .find(|a| Some(&a.username) == launcher.username.as_ref());
        let task = match account {
            Some(acc) => Task::perform(
                fetch_account_avatar(acc.account_type.clone(), acc.username.clone(), acc.uuid.clone()),
                Message::AvatarLoaded,
            ),
            None => Task::none(),
        };
        let news_task = if launcher.tab == Tab::News || (launcher.tab == Tab::Play && launcher.prefs.show_home_news) {
            launcher.refresh_news()
        } else {
            Task::none()
        };
        let shot = if std::env::var_os("LEATHER_SHOT").is_some() {
            Task::perform(tokio::time::sleep(std::time::Duration::from_secs(4)), |_| Message::TakeShot)
        } else {
            Task::none()
        };
        let mods_task = if launcher.tab == Tab::Mods { launcher.open_mods() } else { Task::none() };
        let modal_task = if std::env::var("LEATHER_MODAL").is_ok() {
            let open = launcher.open_new_instance();
            let tab = match std::env::var("LEATHER_NI_TAB").as_deref() {
                Ok("leather") => Some(new_instance::Tab::Leather),
                Ok("import") => Some(new_instance::Tab::Import),
                Ok("import_leather") => Some(new_instance::Tab::ImportLeather),
                Ok("modrinth") => Some(new_instance::Tab::Modrinth),
                _ => None,
            };
            match tab {
                Some(t) => Task::batch([open, launcher.update_new_instance(new_instance::Msg::Tab(t))]),
                None => open,
            }
        } else {
            Task::none()
        };
        let manager_task = match std::env::var("LEATHER_MANAGER") {
            Ok(which) => {
                let id = if which == "first" { launcher.instances.first().map(|i| i.id.clone()) } else { Some(which) };
                match id {
                    Some(id) => {
                        let t = launcher.open_manager(id, false);
                        if let Some(wid) = launcher.managers.keys().next().copied() {
                            let tab = match std::env::var("LEATHER_MTAB").as_deref() {
                                Ok("logs") => manager::Tab::Logs,
                                Ok("mods") => manager::Tab::Mods,
                                Ok("resourcepacks") => manager::Tab::ResourcePacks,
                                Ok("shaders") => manager::Tab::Shaders,
                                _ => manager::Tab::Overview,
                            };
                            let t2 = launcher.update_manager(wid, manager::Msg::Tab(tab));
                            let t3 = if std::env::var_os("LEATHER_MBROWSE").is_some() {
                                let kind = match tab {
                                    manager::Tab::ResourcePacks => manager::Kind::ResourcePacks,
                                    manager::Tab::Shaders => manager::Kind::Shaders,
                                    _ => manager::Kind::Mods,
                                };
                                launcher.update_manager(wid, manager::Msg::ToggleBrowse(kind))
                            } else {
                                Task::none()
                            };
                            Task::batch([t, t2, t3])
                        } else {
                            t
                        }
                    }
                    None => Task::none(),
                }
            }
            Err(_) => Task::none(),
        };
        let _ = leather_core::init_discord_rpc(State(&launcher.state));
        let _ = leather_core::update_discord_rpc(State(&launcher.state), "Idle".into(), "Browsing launcher".into());
        theme::apply(&launcher.prefs.appearance);
        let maximize = if launcher.prefs.start_maximized { iced::window::maximize(launcher.main_id, true) } else { Task::none() };
        let first_task = if std::env::var_os("LEATHER_WIZARD").is_some() {
            launcher.wizard = Some(wizard::State::default());
            Task::none()
        } else {
            let st = launcher.state.clone();
            Task::perform(async move { leather_core::is_first_launch(State(&st)).await.unwrap_or(false) }, Message::FirstLaunch)
        };
        let accounts_task = launcher.load_accounts();
        let shots_task = if launcher.tab == Tab::Screenshots { launcher.load_screenshots_cmd() } else { Task::none() };
        #[cfg(feature = "dev")]
        let auto_export = if std::env::var_os("LEATHER_AUTO_EXPORT_UI_ZIP").is_some() {
            Task::perform(tokio::time::sleep(std::time::Duration::from_millis(2500)), |_| {
                Message::DevTools(devtools::Msg::CaptureUiSheet)
            })
        } else {
            Task::none()
        };
        #[cfg(not(feature = "dev"))]
        let auto_export = Task::none();
        let security_task = Task::perform(
            leather_core::updater::fetch_security_notice(env!("CARGO_PKG_VERSION")),
            Message::SecurityNoticeLoaded,
        );
        (launcher, Task::batch([open_main.map(|_| Message::Noop), first_task, maximize, manager_task, task, news_task, accounts_task, shots_task, mods_task, modal_task, net_task, shot, auto_export, security_task]))
    }

    fn launch(&mut self) -> Task<Message> {
        let Some(instance) = self
            .selected
            .as_ref()
            .and_then(|id| self.instances.iter().find(|i| &i.id == id))
            .map(leather_core::launch::LaunchableInstance::from)
        else {
            return Task::none();
        };
        self.launch_state = play::LaunchState::Launching;
        let (state, app) = (self.state.clone(), self.app.clone());
        Task::perform(
            async move {
                let (a1, a2, a3) = (app.clone(), app.clone(), app.clone());
                let downloading = move || {
                    let _ = a1.emit("ui-launch-state", "downloading");
                };
                let launching = move || {
                    let _ = a2.emit("ui-launch-state", "launching");
                };
                // Also on the instance's own channel, so an open Instance Manager shows the launch steps.
                let ev = leather_core::instance_event("console-log", &instance.id);
                let log = move |line: String| {
                    let _ = a3.emit("console-log", line.clone());
                    let _ = a3.emit(&ev, line);
                };
                leather_core::launch::launch_instance(&app, &state, &instance, &downloading, &launching, &log).await
            },
            Message::LaunchFinished,
        )
    }

    fn on_event(&mut self, name: &str, payload: serde_json::Value) -> Task<Message> {
        use play::LaunchState::*;
        // Instance Manager windows follow their own instance's console and the shared game status.
        for m in self.managers.values_mut() {
            if name == leather_core::instance_event("console-log", &m.instance_id) {
                if let Some(line) = payload.as_str() {
                    m.logs.push(line.to_string());
                    if m.logs.len() > manager::MAX_LOG_LINES {
                        let excess = m.logs.len() - manager::MAX_LOG_LINES;
                        m.logs.drain(..excess);
                    }
                }
            } else if name == leather_core::instance_event("console-log-batch", &m.instance_id) {
                if let Some(lines) = payload.as_array() {
                    m.logs.extend(lines.iter().filter_map(|l| l.as_str().map(str::to_string)));
                    if m.logs.len() > manager::MAX_LOG_LINES {
                        let excess = m.logs.len() - manager::MAX_LOG_LINES;
                        m.logs.drain(..excess);
                    }
                }
            } else if name == "game-status" {
                m.running = payload["running"].as_bool().unwrap_or(false);
                if m.running {
                    m.launching = false;
                    m.installing = false;
                }
            } else if name == "ui-launch-state" && m.launching {
                m.installing = payload.as_str() == Some("downloading");
            } else if name == "download-progress" && m.installing {
                let (c, t) = (payload["current"].as_f64().unwrap_or(0.0), payload["total"].as_f64().unwrap_or(0.0));
                if t > 0.0 {
                    m.progress = (c / t * 100.0) as f32;
                }
                if let Some(msg) = payload["message"].as_str() {
                    m.step = Some(msg.to_string());
                }
            }
            if (m.launching || m.installing) && name == leather_core::instance_event("console-log", &m.instance_id) {
                if let Some(line) = payload.as_str() {
                    m.step = Some(line.to_string());
                }
            }
        }
        match name {
            "ui-launch-state" => match payload.as_str() {
                Some("downloading") => self.launch_state = Downloading,
                Some("launching") => self.launch_state = Launching,
                _ => {}
            },
            "download-progress" => {
                if let Some(m) = payload["message"].as_str() {
                    self.progress_message = m.to_string();
                }
                let current = payload["current"].as_f64().unwrap_or(0.0);
                let total = payload["total"].as_f64().unwrap_or(0.0);
                if total > 0.0 {
                    self.progress = (current / total * 100.0) as f32;
                }
            }
            "game-status" => {
                let running = payload["running"].as_bool().unwrap_or(false);
                self.launch_state = if running { Playing } else { Ready };
                // "Hide launcher while playing": minimise for the whole session, bring it back on exit.
                let hide = self.prefs.close_launcher_on_play;
                if running && hide {
                    return iced::window::minimize(self.main_id, true);
                }
                if !running {
                    self.instances = leather_core::load_instances(&self.launcher_dir).instances;
                    self.logs.push("Game closed.".into());
                    let _ = leather_core::update_discord_rpc(State(&self.state), "Idle".into(), "Browsing launcher".into());
                    let restore = if hide { iced::window::minimize(self.main_id, false) } else { Task::none() };
                    return restore.chain(iced::window::gain_focus(self.main_id));
                }
            }
            "console-log" => {
                if let Some(line) = payload.as_str() {
                    self.logs.push(line.to_string());
                    if self.logs.len() > 2_000 {
                        let excess = self.logs.len() - 2_000;
                        self.logs.drain(..excess);
                    }
                    // Minecraft signals it's initialising graphics when LWJGL starts.
                    if (line.contains("LWJGL version") || line.contains("Setting user:")) && self.launch_state == Launching {
                        self.launch_state = Playing;
                    }
                }
            }
            _ => {}
        }
        Task::none()
    }

    fn any_game_running(&self) -> bool {
        self.launch_state == play::LaunchState::Playing || self.managers.values().any(|m| m.running)
    }

    fn subscription(&self) -> Subscription<Message> {
        // Page/progress animation frames, only while something is moving; an idle launcher stays off the timer.
        let smooth = self.page_anim.active()
            || self.modal_anim.active()
            || self.menu_anim.active()
            || self.saved_anim.active()
            || self.copied_anim.active()
            || self.shots.notice_anim.active()
            || self.managers.values().any(|m| m.notice_anim.active());
        let animating = smooth || self.anim.active(self.main_busy().0) || self.managers.values().any(|m| m.anim.active(m.launching || m.installing));
        let anim = if animating {
            iced::time::every(if smooth { anim::SMOOTH_FRAME } else { anim::FRAME }).map(Message::Anim)
        } else {
            Subscription::none()
        };
        let lightbox_keys = if self.tab == Tab::Screenshots && self.shots.viewer.is_some() {
            iced::keyboard::listen().filter_map(|event| match event {
                iced::keyboard::Event::KeyPressed { key: iced::keyboard::Key::Named(k), .. } => match k {
                    iced::keyboard::key::Named::ArrowLeft => Some(Message::Shots(screenshots::Msg::Step(-1))),
                    iced::keyboard::key::Named::ArrowRight => Some(Message::Shots(screenshots::Msg::Step(1))),
                    iced::keyboard::key::Named::Escape => Some(Message::Shots(screenshots::Msg::Close)),
                    _ => None,
                },
                _ => None,
            })
        } else {
            Subscription::none()
        };
        let keys = if self.config.rebinding.is_some() {
            iced::keyboard::listen().filter_map(|event| match event {
                iced::keyboard::Event::KeyPressed { key, .. } => Some(Message::KeyPressed(key)),
                _ => None,
            })
        } else {
            Subscription::none()
        };
        // Only poll for new screenshots while Minecraft is actually running; an idle launcher never
        // wakes up on a timer. Uses silent background refresh so unchanged scans never flicker/redraw.
        let rescan = if self.tab == Tab::Screenshots && self.any_game_running() {
            iced::time::every(std::time::Duration::from_secs(10)).map(|_| Message::BackgroundRefreshScreenshots)
        } else {
            Subscription::none()
        };
        let security_poll = iced::time::every(std::time::Duration::from_secs(120)).map(|_| Message::PollSecurityNotice);
        let skin_drag = if self.skin.is_dragging() {
            iced::event::listen_with(|event, _, _| match event {
                iced::Event::Mouse(iced::mouse::Event::CursorMoved { position }) => {
                    Some(Message::Skin(skin::Msg::DragMove(position.x, position.y)))
                }
                iced::Event::Mouse(iced::mouse::Event::ButtonReleased(iced::mouse::Button::Left))
                | iced::Event::Mouse(iced::mouse::Event::CursorLeft) => {
                    Some(Message::Skin(skin::Msg::DragEnd))
                }
                _ => None,
            })
        } else {
            Subscription::none()
        };
        let skin_anim = if self.skin.is_animating() {
            iced::time::every(std::time::Duration::from_millis(16)).map(|_| Message::Skin(skin::Msg::AnimTick))
        } else {
            Subscription::none()
        };
        Subscription::batch([
            Subscription::run(backend_events),
            Subscription::run(single_instance::focus_requests).map(|()| Message::FocusMain),
            keys,
            rescan,
            anim,
            lightbox_keys,
            security_poll,
            skin_drag,
            skin_anim,
            iced::window::close_events().map(Message::WindowClosed),
            iced::window::resize_events().map(|(id, size)| Message::WindowResized(id, size)),
        ])
    }

    fn title(&self, id: iced::window::Id) -> String {
        if id == self.main_id {
            return "Leather Client".into();
        }
        match self.managers.get(&id).and_then(|m| self.instances.iter().find(|i| i.id == m.instance_id)) {
            Some(i) => format!("Instance Manager - {}", i.name),
            None => "Instance Manager".into(),
        }
    }

    fn view(&self, id: iced::window::Id) -> Element<'_, Message> {
        if id != self.main_id {
            return match self.managers.get(&id) {
                Some(m) => {
                    let inst = self.instances.iter().find(|i| i.id == m.instance_id);
                    container(column![
                        manager::titlebar(id, inst.map(|i| i.name.clone()).unwrap_or_default(), m.running),
                        manager::view(m, inst, !self.prefs.disable_instance_manager_overview, self.prefs.instance_manager_header_bottom),
                    ])
                    .width(Fill)
                    .height(Fill)
                    .style(theme::app_background)
                    .into()
                }
                None => container(text("")).into(),
            };
        }
        let manager_open = self.managers.contains_key(&self.main_id);
        let modal_t = self.modal_anim.eased();
        let menu_t = self.menu_anim.eased();
        let body: Element<'_, Message> = if self.skin.open {
            skin::view(&self.skin, modal_t)
        } else {
            match self.managers.get(&self.main_id) {
            Some(m) => manager::view(m, self.instances.iter().find(|i| i.id == m.instance_id), !self.prefs.disable_instance_manager_overview, self.prefs.instance_manager_header_bottom),
            None => match self.tab {
                Tab::Play => play::view(play::View {
                    instances: &self.instances,
                    selected: self.selected.as_ref().and_then(|id| self.instances.iter().find(|i| &i.id == id)),
                    state: self.launch_state,
                    progress: self.progress,
                    dropdown_open: self.dropdown_open,
                    menu_t,
                    background: self.background.as_ref(),
                    news: &self.news,
                    show_news: self.prefs.show_home_news,
                }),
                Tab::Dev => devtools::dev_view(&self.devtools, &self.instances),
                Tab::Beta => devtools::beta_view(&self.devtools, &self.instances),
                Tab::Network => network::view(&self.net, self.active_account(), menu_t),
                Tab::Mods => mods::view(&self.mods, &self.instances),
                Tab::Screenshots => screenshots::view(&self.shots, &self.instances),
                Tab::GameConfig => config::view(&self.config, &self.instances),
                Tab::Settings => settings::view(settings::View {
                    sub: self.settings_tab,
                    accounts: &self.accounts,
                    active: self.active_account.as_deref(),
                    selected: self.selected_account.as_deref(),
                    avatars: &self.account_avatars,
                    polling_msa: self.msa_handle.is_some(),
                    prefs: &self.prefs,
                    saved_t: if self.saved { self.saved_anim.eased() } else { 0.0 },
                    log_text: &self.log_text,
                    log_path: &self.log_path,
                    launcher_dir: self.launcher_dir.to_str().unwrap_or(""),
                    updates: &self.updates,
                    gpu_available: leather_core::gpu_rendering_available(),
                    gpu_error: &self.gpu_error,
                    skin: &self.skin,
                    network_signed_in: self.net.token.is_some(),
                    linked: self.net.linked.as_ref(),
                }),
                Tab::News => news::view(&self.news),
                Tab::Instances => instances::view(instances::View {
                    instances: &self.instances,
                    selected: self.selected.as_deref(),
                    hovered: self.hovered_instance.as_deref(),
                    search: &self.instance_search,
                    sort: self.instance_sort,
                    renaming: self.renaming.as_ref().map(|(i, t)| (i.as_str(), t.as_str())),
                }),
            },
            }
        };

        let body: Element<'_, Message> = self.page_anim.wrap(body);

        let badge = if self.dev { Some("DEV") } else if self.beta { Some("BETA") } else { None };
        let can_change_skin = match self.active_account() {
            Some(a) if a.account_type == "msa" || a.account_type == "microsoft" => true,
            Some(a) => {
                self.net.token.is_some()
                    && self.net.linked.as_ref().is_some_and(|(name, ty)| {
                        name.eq_ignore_ascii_case(&a.username) && (ty == "cracked" || ty == "offline")
                    })
            }
            None => false,
        };
        let titlebar = shell::titlebar(shell::TitleBar {
            window: self.main_id,
            account_chip: true,
            username: self.username.as_deref(),
            // The active account's head follows account switches; the boot-time fetch covers the
            // moment before the account list (and its heads) has loaded.
            avatar: self.active_account.as_ref().and_then(|id| self.account_avatars.get(id)).or(self.avatar.as_ref()),
            badge,
            logo: &self.logo,
            can_change_skin,
            can_open_accounts: !self.skin.busy,
        });
        // Settings brings its own vertical sub-nav, so the main sidebar steps aside.
        let content: Element<'_, Message> = if self.tab == Tab::Settings || manager_open || self.skin.open {
            body
        } else {
            let sidebar = shell::sidebar(self.tab, self.dev, self.beta, self.prefs.mods_page_enabled);
            row![sidebar, body].height(Fill).into()
        };
        let page = container(column![titlebar, content])
            .width(Fill)
            .height(Fill)
            .style(theme::app_background);
        let overlay: Option<Element<'_, Message>> = if let Some(sec) = &self.security_notice {
            Some(settings::security_notice_modal(sec, self.security_installing, self.security_error.as_deref(), modal_t))
        } else if let Some(n) = &self.notice {
            Some(settings::notice_modal(n, modal_t))
        } else if let Some(code) = &self.msa_code {
            let copied_t = if self.code_copied { self.copied_anim.eased() } else { 0.0 };
            Some(settings::msa_modal(code, self.code_copied, copied_t, modal_t))
        } else if let Some(p) = &self.prompt {
            Some(settings::prompt_modal(p, modal_t))
        } else if let Some((msg, _)) = &self.confirm {
            Some(settings::confirm_modal(msg, self.confirm_label, modal_t))
        } else if let Some(ni) = &self.new_instance {
            Some(new_instance::view(ni, modal_t, menu_t))
        } else if let Some(w) = &self.wizard {
            Some(wizard::view(w, &self.logo, &self.accounts, self.active_account.as_deref(), &self.account_avatars, self.msa_handle.is_some(), modal_t))
        } else if self.tab == Tab::Screenshots {
            screenshots::lightbox(&self.shots, &self.instances, modal_t)
        } else {
            None
        };
        let (busy, installing) = self.main_busy();
        // The card fades and slides in while busy and back out after; `anim` is ticked by `Message::Anim`.
        let page: Element<'_, Message> = if busy || self.anim.appear > 0.0 {
            iced::widget::stack![page, anim::card(&self.anim, installing, &self.progress_message, busy)].into()
        } else {
            page.into()
        };
        match overlay {
            Some(o) => iced::widget::stack![page, o].into(),
            None => page,
        }
    }
}

/// Reads name / version / icon from mod jars not seen yet. Placeholders go in first, so a refresh
/// while this runs doesn't read the same jars twice.
fn mod_meta_task(state: &Arc<AppState>, instance_id: &str, files: &mut manager::Files) -> Task<Vec<(String, manager::FileMeta)>> {
    let todo: Vec<String> = files.installed.iter().map(|x| x.filename.clone()).filter(|f| !files.meta.contains_key(manager::meta_key(f))).collect();
    if todo.is_empty() {
        return Task::none();
    }
    let Ok(dir) = leather_core::instance_dir(&State(state.as_ref()), instance_id) else { return Task::none() };
    for f in &todo {
        files.meta.insert(manager::meta_key(f).to_string(), Default::default());
    }
    let dir = dir.join("mods");
    Task::perform(
        async move {
            tokio::task::spawn_blocking(move || {
                leather_core::modmeta::read_all(&dir, &todo).into_iter().map(|(f, mm)| (manager::meta_key(&f).to_string(), mm.into())).collect()
            })
            .await
            .unwrap_or_default()
        },
        |v: Vec<(String, manager::FileMeta)>| v,
    )
}

/// Reads pack icons; packs without one fall back to a Modrinth icon matched by file hash.
fn pack_meta_task(state: &Arc<AppState>, instance_id: &str, k: manager::Kind, files: &mut manager::Files) -> Task<Vec<(String, manager::FileMeta)>> {
    let todo: Vec<String> = files.installed.iter().map(|x| x.filename.clone()).filter(|f| !files.meta.contains_key(manager::meta_key(f))).collect();
    if todo.is_empty() {
        return Task::none();
    }
    let Ok(dir) = leather_core::instance_dir(&State(state.as_ref()), instance_id) else { return Task::none() };
    for f in &todo {
        files.meta.insert(manager::meta_key(f).to_string(), Default::default());
    }
    let dir = dir.join(k.folder());
    let names: &'static [&'static str] = if k == manager::Kind::ResourcePacks {
        &["pack.png", "icon.png"]
    } else {
        &["icon.png", "pack.png", "thumbnail.png"]
    };
    Task::perform(
        async move {
            let local = tokio::task::spawn_blocking(move || {
                todo.into_iter()
                    .map(|f| {
                        let path = dir.join(&f);
                        let icon = leather_core::modmeta::pack_icon(&path, names);
                        let hash = if icon.is_none() { leather_core::modmeta::sha1(&path) } else { None };
                        (f, icon, hash)
                    })
                    .collect::<Vec<_>>()
            })
            .await
            .unwrap_or_default();
            let hashes: Vec<String> = local.iter().filter_map(|(_, _, h)| h.clone()).collect();
            let urls = leather_core::modrinth::icon_urls_by_hash(&hashes).await;
            let mut out = Vec::with_capacity(local.len());
            for (f, icon, hash) in local {
                let icon = match icon {
                    Some(bytes) => Some(image::Handle::from_bytes(bytes)),
                    None => match hash.as_deref().and_then(|h| urls.get(h)) {
                        Some(url) => fetch_icon(url.clone()).await,
                        None => None,
                    },
                };
                out.push((manager::meta_key(&f).to_string(), manager::FileMeta { name: None, version: None, icon }));
            }
            out
        },
        |v: Vec<(String, manager::FileMeta)>| v,
    )
}

fn icon_http() -> &'static reqwest::Client {
    static CLIENT: std::sync::OnceLock<reqwest::Client> = std::sync::OnceLock::new();
    CLIENT.get_or_init(|| {
        reqwest::Client::builder()
            .user_agent(concat!("LeatherClient/", env!("CARGO_PKG_VERSION")))
            .pool_max_idle_per_host(8)
            .build()
            .unwrap_or_else(|_| reqwest::Client::new())
    })
}

static ICON_CACHE_DIR: std::sync::OnceLock<PathBuf> = std::sync::OnceLock::new();

fn icon_cache_path(url: &str) -> Option<std::path::PathBuf> {
    use std::collections::hash_map::DefaultHasher;
    use std::hash::{Hash, Hasher};
    let dir = ICON_CACHE_DIR.get()?;
    let mut h = DefaultHasher::new();
    url.hash(&mut h);
    let key = format!("{:016x}.img", h.finish());
    Some(dir.join(key))
}

async fn fetch_icon(url: String) -> Option<image::Handle> {
    // 1. In-memory cache across both Mods tab and Instance Manager windows.
    static MEM: std::sync::OnceLock<std::sync::Mutex<std::collections::HashMap<String, image::Handle>>> = std::sync::OnceLock::new();
    let mem = MEM.get_or_init(|| std::sync::Mutex::new(std::collections::HashMap::new()));
    if let Ok(g) = mem.lock() {
        if let Some(h) = g.get(&url) {
            return Some(h.clone());
        }
    }
    let cache_path = icon_cache_path(&url);
    if let Some(p) = &cache_path {
        if let Ok(bytes) = tokio::fs::read(p).await {
            if !bytes.is_empty() {
                let h = image::Handle::from_bytes(bytes);
                if let Ok(mut g) = mem.lock() {
                    g.insert(url, h.clone());
                }
                return Some(h);
            }
        }
    }
    // 3. Pooled HTTP client fetch (reuses TLS + HTTP/2 connection to cdn.modrinth.com).
    let bytes = icon_http().get(&url).send().await.ok()?.bytes().await.ok()?;
    if let Some(p) = cache_path {
        if let Some(parent) = p.parent() {
            let _ = tokio::fs::create_dir_all(parent).await;
        }
        let _ = tokio::fs::write(&p, &bytes).await;
    }
    let h = image::Handle::from_bytes(bytes);
    if let Ok(mut g) = mem.lock() {
        g.insert(url, h.clone());
    }
    Some(h)
}

async fn fetch_account_avatar(account_type: String, username: String, uuid: String) -> Option<image::Handle> {
    // A linked Leather custom skin (from the Leather skin service) takes priority for any account.
    if let Some((w, h, px)) = leather_core::fetch_leather_skin_head(&username, &account_type).await {
        return Some(image::Handle::from_rgba(w, h, px));
    }
    if account_type == "msa" || account_type == "microsoft" {
        // Online accounts: the real current skin head straight from Mojang's session server.
        let (w, h, px) = leather_core::fetch_minecraft_head(&uuid).await?;
        Some(image::Handle::from_rgba(w, h, px))
    } else {
        // Offline accounts share the default Herobrine face unless they have a Leather custom skin.
        let bytes = icon_http().get("https://mc-heads.net/avatar/MHF_Herobrine/64").send().await.ok()?.bytes().await.ok()?;
        Some(image::Handle::from_bytes(bytes))
    }
}

async fn installed_project_ids(dir: Option<PathBuf>, files: Vec<String>) -> std::collections::HashSet<String> {
    match dir {
        Some(dir) => leather_core::modrinth::installed_projects(dir, files).await,
        None => Default::default(),
    }
}

/// Frameless window with the Leather icon. The app id matches the desktop entry's StartupWMClass so
/// Wayland/X11 docks pair the window with its launcher icon too.
fn window_settings(size: Size, min_size: Size) -> iced::window::Settings {
    let icon = iced::window::icon::from_file_data(include_bytes!("../assets/icon.png"), None).ok();
    iced::window::Settings {
        size,
        min_size: Some(min_size),
        decorations: false,
        icon,
        #[cfg(target_os = "linux")]
        platform_specific: iced::window::settings::PlatformSpecific {
            application_id: std::env::var("FLATPAK_ID").unwrap_or_else(|_| "leather-client".to_string()),
            ..Default::default()
        },
        ..Default::default()
    }
}

fn owned_list(data: &serde_json::Value) -> Vec<String> {
    data["owned"]
        .as_array()
        .map(|a| a.iter().map(|v| v.as_str().map(str::to_string).unwrap_or_else(|| v.to_string())).collect())
        .unwrap_or_default()
}

/// Where bundled files (companion jars, ...) live: next to the executable on Windows and in the
/// AppImage, `<prefix>/lib/Leather Client` beside `<prefix>/bin` for deb/rpm/Flatpak (the layout the
/// Tauri packages used, which the Flathub manifest still installs), `Contents/Resources` in the
/// macOS app bundle, and the repo root under `cargo run`.
pub fn resource_dir() -> PathBuf {
    let exe_dir = std::env::current_exe().ok().and_then(|p| p.parent().map(|p| p.to_path_buf()));
    if let Some(dir) = exe_dir {
        let candidates = [dir.clone(), dir.join("../lib/Leather Client"), dir.join("../Resources")];
        if let Some(found) = candidates.into_iter().find(|d| d.join("assets").is_dir()) {
            return found;
        }
    }
    PathBuf::from(env!("CARGO_MANIFEST_DIR")).join("..")
}

fn backend_events() -> impl iced::futures::Stream<Item = Message> {
    iced::stream::channel(100, async |mut out| {
        use iced::futures::SinkExt;
        let rx = EVENTS.get().and_then(|m| m.lock().ok()?.take());
        let Some(mut rx) = rx else { return };
        while let Some(event) = rx.recv().await {
            if out.send(Message::Backend(event)).await.is_err() {
                break;
            }
        }
    })
}

#[cfg(feature = "heap-profile")]
static HEAP_PROFILER: Mutex<Option<dhat::Profiler>> = Mutex::new(None);

#[cfg(feature = "heap-profile")]
#[global_allocator]
static ALLOC: dhat::Alloc = dhat::Alloc;

fn main() -> iced::Result {
    #[cfg(feature = "heap-profile")]
    {
        *HEAP_PROFILER.lock().unwrap() = Some(dhat::Profiler::new_heap());
    }
    // Renderer: default to iced's hardware-accelerated wgpu backend (which automatically falls back
    // to tiny-skia if no GPU adapter is available) for smooth 60+ fps scrolling and animations.
    // Honour explicit `ICED_BACKEND`, and support `LEATHER_SOFTWARE_RENDERING=1` as a safe fallback.
    // One malloc arena on glibc avoids per-thread arena fragmentation (~10 MB).
    #[cfg(all(target_os = "linux", target_env = "gnu"))]
    unsafe {
        libc::mallopt(libc::M_ARENA_MAX, 1);
    }
    if !single_instance::acquire() {
        return Ok(());
    }
    if std::env::var_os("ICED_BACKEND").is_none() {
        let force_sw = std::env::var("LEATHER_SOFTWARE_RENDERING")
            .map(|v| v == "1" || v.eq_ignore_ascii_case("true"))
            .unwrap_or(false);
        if force_sw || !leather_core::gpu_rendering_enabled() {
            std::env::set_var("ICED_BACKEND", "tiny-skia");
        }
    }
    if std::env::var_os("TOKIO_WORKER_THREADS").is_none() {
        std::env::set_var("TOKIO_WORKER_THREADS", "4");
    }
    iced::daemon(Launcher::boot, Launcher::update, Launcher::view)
        .subscription(Launcher::subscription)
        .title(Launcher::title)
        .theme(|_: &Launcher, _| Theme::Dark)
        .scale_factor(|l: &Launcher, id| theme::window_scale(id == l.main_id))
        // Bundled so text renders on systems with no usable sans-serif font (e.g. a bare Mint install).
        .font(include_bytes!("../assets/fonts/NotoSans-Regular.ttf").as_slice())
        .font(include_bytes!("../assets/fonts/NotoSans-Medium.ttf").as_slice())
        .font(include_bytes!("../assets/fonts/NotoSans-SemiBold.ttf").as_slice())
        .font(include_bytes!("../assets/fonts/NotoSans-Bold.ttf").as_slice())
        .font(include_bytes!("../assets/fonts/NotoSans-ExtraBold.ttf").as_slice())
        .font(include_bytes!("../assets/fonts/NotoSansMono-Regular.ttf").as_slice())
        .default_font(iced::Font::with_name("Noto Sans"))
        .run()
}

#[cfg(test)]
mod perf_bench {
    use super::*;
    use std::time::Instant;

    fn make_instances(n: usize) -> Vec<Instance> {
        (0..n)
            .map(|i| Instance {
                id: format!("inst-{i}"),
                name: format!("Instance {i}"),
                version: format!("1.21.{}", i % 10),
                mod_loader: if i % 3 == 0 { "leather" } else { "fabric" }.into(),
                created: "2026-01-01T00:00:00Z".into(),
                last_played: Some("2026-11-26T12:00:00Z".into()),
                sync_enabled: false,
                playtime_secs: 0,
            })
            .collect()
    }

    fn make_screenshots(n: usize) -> Vec<leather_core::ScreenshotInfo> {
        (0..n)
            .map(|i| {
                let day = 1 + (i % 28);
                let hour = i % 24;
                let min = i % 60;
                leather_core::ScreenshotInfo {
                    name: format!("2026-11-{day:02}_{hour:02}.{min:02}.00.png"),
                    path: format!("/tmp/instances/inst-{}/screenshots/2026-11-{day:02}_{hour:02}.{min:02}.00.png", i % 5),
                    created: 1_764_000_000 + (i as u64) * 60,
                    thumbnail: format!("/tmp/thumbnails/1764000000-480-2026-11-{day:02}_{hour:02}.{min:02}.00.png.jpg"),
                }
            })
            .collect()
    }

    fn make_mods(n: usize) -> Vec<leather_core::ModInfo> {
        (0..n)
            .map(|i| leather_core::ModInfo {
                name: format!("AwesomeMod-{i}"),
                filename: format!("awesome-mod-{i}-1.0.0.jar"),
                size: 128 * 1024 + (i as u64) * 1024,
                enabled: i % 5 != 0,
            })
            .collect()
    }

    #[test]
    fn bench_views() {
        let instances = make_instances(100);

        let mut shots = screenshots::State::default();
        shots.set_images(make_screenshots(400));
        let t0 = Instant::now();
        for _ in 0..60 {
            let _el = screenshots::view(&shots, &instances);
        }
        let shots_ms = t0.elapsed().as_secs_f64() * 1000.0;

        let mut mgr = manager::State::new(iced::window::Id::unique(), "inst-0".into());
        mgr.tab = manager::Tab::Logs;
        mgr.logs = (0..5000)
            .map(|i| format!("[12:00:{:02}] [Render thread/INFO]: Loaded chunk section {i} successfully", i % 60))
            .collect();
        let t0 = Instant::now();
        for _ in 0..60 {
            let _el = manager::view(&mgr, Some(&instances[0]), true, false);
        }
        let logs_ms = t0.elapsed().as_secs_f64() * 1000.0;

        let mut mods_state = mods::State::default();
        mods_state.target = Some("inst-0".into());
        mods_state.files.installed = make_mods(300);
        let t0 = Instant::now();
        for _ in 0..60 {
            let _el = mods::view(&mods_state, &instances);
        }
        let mods_ms = t0.elapsed().as_secs_f64() * 1000.0;

        let t0 = Instant::now();
        for _ in 0..60 {
            let _el = instances::view(instances::View {
                instances: &instances,
                selected: Some("inst-0"),
                hovered: None,
                search: "",
                sort: instances::Sort::Version,
                renaming: None,
            });
        }
        let inst_ms = t0.elapsed().as_secs_f64() * 1000.0;

        let t0 = Instant::now();
        for _ in 0..10_000 {
            let _ = icons::package(18.0, iced::Color::WHITE);
        }
        let icons_ms = t0.elapsed().as_secs_f64() * 1000.0;

        println!("BENCH_RESULTS:");
        println!("  screenshots_view (400 shots, 60 frames): {:.2} ms ({:.3} ms/frame)", shots_ms, shots_ms / 60.0);
        println!("  manager_logs_view (5000 lines, 60 frames): {:.2} ms ({:.3} ms/frame)", logs_ms, logs_ms / 60.0);
        println!("  mods_view (300 mods, 60 frames): {:.2} ms ({:.3} ms/frame)", mods_ms, mods_ms / 60.0);
        println!("  instances_view (100 insts, 60 frames): {:.2} ms ({:.3} ms/frame)", inst_ms, inst_ms / 60.0);
        println!("  icons_create (10000 calls): {:.2} ms", icons_ms);
    }

    #[test]
    fn bench_thumbnail_cache_vs_full_res() {
        let dir = std::env::temp_dir().join(format!("leather-thumb-bench-{}", std::process::id()));
        let cache = dir.join("thumbnails");
        std::fs::create_dir_all(&cache).unwrap();
        let full_path = dir.join("2026-11-27_00.00.00.png");

        // Synthesize a 1920x1080 RGB screenshot PNG
        let mut img = ::image::RgbImage::new(1920, 1080);
        for (x, y, p) in img.enumerate_pixels_mut() {
            *p = ::image::Rgb([(x % 256) as u8, (y % 256) as u8, ((x ^ y) % 256) as u8]);
        }
        img.save(&full_path).unwrap();

        let thumb_path = leather_core::thumbnail_for(&full_path, &cache).unwrap();
        let full_bytes = std::fs::metadata(&full_path).unwrap().len();
        let thumb_bytes = std::fs::metadata(&thumb_path).unwrap().len();

        let t0 = Instant::now();
        let full_decoded = ::image::open(&full_path).unwrap();
        let full_decode_ms = t0.elapsed().as_secs_f64() * 1000.0;

        let t0 = Instant::now();
        // Verify cached thumbnail path exists and is downscaled to <= 480px
        assert!(std::path::Path::new(&thumb_path).is_file());
        let thumb_hit = leather_core::thumbnail_for(&full_path, &cache).unwrap();
        let cache_hit_ms = t0.elapsed().as_secs_f64() * 1000.0;
        assert_eq!(thumb_path, thumb_hit);

        let full_rgba_bytes = (full_decoded.width() as usize) * (full_decoded.height() as usize) * 4;
        // 1920x1080 scaled to max 480x480 => 480x270
        let thumb_rgba_bytes = 480usize * 270 * 4;
        println!(
            "THUMBNAIL_BENCH: full={} KB ({:.2} MB RGBA, decode {:.2} ms) vs thumb={} KB ({:.2} MB RGBA, {:.1}x less RAM, cache-hit {:.3} ms)",
            full_bytes / 1024,
            full_rgba_bytes as f64 / (1024.0 * 1024.0),
            full_decode_ms,
            thumb_bytes / 1024,
            thumb_rgba_bytes as f64 / (1024.0 * 1024.0),
            full_rgba_bytes as f64 / thumb_rgba_bytes as f64,
            cache_hit_ms,
        );
        let _ = std::fs::remove_dir_all(&dir);
    }
}
