//! Application state and update loop.

mod custom;
mod desktop_icon;
mod icon;
mod keys;
mod shape;
mod style;
mod view;

pub use style::hsl;

use std::collections::HashMap;
use std::path::PathBuf;
use std::sync::{Arc, Mutex, OnceLock};
use std::time::{Duration, Instant};

use iced::widget::image;
use iced::{Color, Subscription, Task, Theme, keyboard, window};
use tokio::sync::mpsc::{UnboundedReceiver, UnboundedSender, unbounded_channel};

use crate::config::{Config, DjMode};
use crate::dj;
use crate::lyrics::{self, Lyrics};
use crate::player::{Audio, PlayerUpdate};
use crate::queue::{Entry, Origin, Queue};
use crate::spotify::api::{Api, Playlist, Track};
use crate::spotify::auth::Auth;
use crate::theme::{self, Colors};
use crate::update;

/// Player events flow from librespot's thread into the UI through this channel.
static PLAYER_TX: OnceLock<UnboundedSender<PlayerUpdate>> = OnceLock::new();
static PLAYER_RX: Mutex<Option<UnboundedReceiver<PlayerUpdate>>> = Mutex::new(None);

/// Brings the desktop shortcut (or Haze.app) in line with `icon`, off the UI thread.
fn sync_desktop_icon(icon: String, create: bool) -> Task<Message> {
    Task::perform(
        async move {
            tokio::task::spawn_blocking(move || desktop_icon::sync(&icon, create).map_err(|e| format!("{e:#}")))
                .await
                .unwrap_or_else(|e| Err(e.to_string()))
        },
        move |r| Message::DesktopIconSynced(create, r),
    )
}

/// Keep at most this many cover images decoded in memory.
const IMAGE_CACHE: usize = 32;

pub fn run(config: Config) -> iced::Result {
    let (tx, rx) = unbounded_channel();
    let _ = PLAYER_TX.set(tx);
    *PLAYER_RX.lock().expect("player channel") = Some(rx);

    custom::migrate_menu_entry();
    // Resizing the icon into the icon theme takes a moment, so it doesn't hold up the window.
    let app_icon = config.appearance.app_icon.clone();
    std::thread::spawn(move || {
        if let Err(e) = custom::sync_menu_entry(&app_icon) {
            log::warn!("app menu entry: {e:#}");
        }
    });
    let (fonts, families) = custom::load_fonts(&config.appearance.font_files);
    if !families.is_empty() {
        log::info!("loaded fonts: {}", families.join(", "));
    }
    let mut settings = iced::Settings::default();
    settings.default_text_size = config.appearance.font_size.into();
    settings.default_font = custom::font(&config.appearance.font_family);
    let window = window::Settings {
        size: iced::Size::new(config.appearance.window_width, config.appearance.window_height),
        icon: custom::window_icon(&config.appearance.app_icon),
        // Matches haze.desktop, which is where Wayland desktops find the icon.
        #[cfg(target_os = "linux")]
        platform_specific: window::settings::PlatformSpecific {
            application_id: "haze".into(),
            ..Default::default()
        },
        ..Default::default()
    };

    let mut app = iced::application(move || App::new(config.clone(), families.clone()), App::update, App::view)
        .title(App::title)
        .theme(App::theme)
        .subscription(App::subscription)
        .settings(settings)
        .window(window);
    for font in icon::BUNDLED_FONTS {
        app = app.font(font);
    }
    for font in fonts {
        app = app.font(font);
    }
    app.run()
}

/// The font pickers' labels for "no font set" (the bundled Inter) and the system's own font.
pub const DEFAULT_FONT: &str = "Inter (built-in)";
pub const SYSTEM_FONT: &str = "System font";

#[derive(Debug, Clone, PartialEq)]
pub enum Page {
    Dj,
    Search,
    Liked,
    Playlist(Playlist),
    Lyrics,
    /// The big Now Playing view.
    Player,
    Settings,
}

/// A newer release, and how far installing it has got.
#[derive(Debug, Clone)]
pub struct Update {
    pub release: update::Release,
    pub status: UpdateStatus,
}

#[derive(Debug, Clone)]
pub enum UpdateStatus {
    Available,
    Installing,
    /// Installed; restarting runs this program.
    Installed(PathBuf),
    Failed(String),
}

/// The groups on the Settings page.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum SettingsTab {
    Dj,
    Look,
    Themes,
    Player,
    Lyrics,
    Layout,
    Plugins,
    Keys,
    Updates,
}

impl SettingsTab {
    pub const ALL: [SettingsTab; 9] =
        [Self::Dj, Self::Look, Self::Themes, Self::Player, Self::Lyrics, Self::Layout, Self::Keys, Self::Plugins, Self::Updates];

    pub fn label(self) -> &'static str {
        match self {
            Self::Dj => "DJ",
            Self::Look => "Appearance",
            Self::Themes => "Theme maker",
            Self::Player => "Player",
            Self::Lyrics => "Lyrics",
            Self::Layout => "Layout",
            Self::Plugins => "Plugins",
            Self::Keys => "Shortcuts",
            Self::Updates => "Updates",
        }
    }

    pub fn icon(self) -> char {
        match self {
            Self::Dj => icon::SPARKLES,
            Self::Look => icon::PALETTE,
            Self::Themes => icon::PAINTBRUSH,
            Self::Player => icon::DISC_3,
            Self::Lyrics => icon::MIC_VOCAL,
            Self::Layout => icon::LAYOUT_TEMPLATE,
            Self::Plugins => icon::PUZZLE,
            Self::Keys => icon::KEYBOARD,
            Self::Updates => icon::ROTATE_CCW,
        }
    }
}

/// The steps of the first-run setup, in order.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum SetupStep {
    Hello,
    Look,
    Spotify,
    Dj,
    Login,
    Done,
}

impl SetupStep {
    pub const ALL: [SetupStep; 6] = [Self::Hello, Self::Look, Self::Spotify, Self::Dj, Self::Login, Self::Done];

    pub fn index(self) -> usize {
        Self::ALL.iter().position(|s| *s == self).unwrap_or(0)
    }
}

/// The animated first-run setup, shown until it's finished.
#[derive(Debug, Clone)]
pub struct Setup {
    pub step: SetupStep,
    /// When the step appeared, for its entrance animation.
    pub entered: Instant,
    /// The step was reached with Back, so it slides in from the other side.
    pub backwards: bool,
    /// When the Copy button last copied the redirect URI.
    pub copied: Option<Instant>,
}

impl Setup {
    fn new(step: SetupStep) -> Self {
        Self { step, entered: Instant::now(), backwards: false, copied: None }
    }

    fn go(&mut self, step: SetupStep) {
        self.backwards = step.index() < self.step.index();
        self.step = step;
        self.entered = Instant::now();
    }

    /// Whether anything on screen is still moving, so frames are only drawn while needed.
    fn animating(&self, login: &Login) -> bool {
        let age = self.entered.elapsed();
        self.step == SetupStep::Hello
            || age < Duration::from_millis(900)
            || (self.step == SetupStep::Login && *login == Login::InProgress)
            || (self.step == SetupStep::Done && age < Duration::from_millis(2500))
            || self.copied.is_some_and(|t| t.elapsed() < Duration::from_millis(2200))
    }
}

#[derive(Debug, Clone, PartialEq)]
pub enum Login {
    NeedsClientId,
    LoggedOut,
    InProgress,
    LoggedIn,
}

#[derive(Debug, Clone)]
pub enum Message {
    // Login and setup
    ClientIdChanged(String),
    SaveClientId,
    Login,
    LoggedIn(Result<Api, String>),
    AudioReady(Result<Arc<Audio>, String>),
    Profile(Result<String, String>),
    Playlists(Result<Vec<Playlist>, String>),
    Logout,
    /// Look for a new release; `true` when you asked, so "up to date" gets said.
    CheckForUpdates(bool),
    UpdateChecked(bool, Result<Option<update::Release>, String>),
    InstallUpdate,
    UpdateInstalled(Result<PathBuf, String>),
    RestartForUpdate,
    DismissUpdate,
    SettingsTab(SettingsTab),
    SettingsQuery(String),
    /// Open a tab with one row lit up; the number says roughly how far down the tab it is (0-1).
    SettingsJump(SettingsTab, String, f32),
    SetupNext,
    SetupBack,
    SetupFinish,
    RunSetup,
    OpenUrl(String),
    CopyRedirectUri,
    /// A redraw while something animates.
    Frame,
    /// HAZE_BENCH: one frame of the scrolling benchmark.
    BenchFrame(Instant),
    /// The song list scrolled: how far down it is and how tall it shows.
    TracksScrolled(f32, f32),

    // Browsing
    Open(Page),
    Tracks(Page, Result<Vec<Track>, String>),
    /// Part of a playlist arriving (the number says which load it belongs to).
    PlaylistPart(u64, Result<Vec<Track>, String>),
    PlaylistDone(u64),
    SearchChanged(String),
    SearchSubmit,
    PlayFrom(usize),
    QueueTrack(usize),
    PlayNextTrack(usize),

    // Playback
    Player(PlayerUpdate),
    PlayerResult(Result<(), String>),
    TogglePlay,
    Next,
    Previous,
    SeekPreview(f32),
    SeekStep(i64),
    VolumeStep(i32),
    SeekCommit,
    Volume(f32),
    VolumeCommit,
    ToggleShuffle,
    CycleRepeat,
    JumpTo(usize),
    RemoveFromQueue(usize),
    ClearQueue,
    Image(String, Result<Vec<u8>, String>),

    // Now Playing
    TogglePlayer,
    TogglePlayerLyrics,
    OpenSettingsTab(SettingsTab),

    // Theme maker
    ThemeSlot(usize),
    ThemeColor(usize, String),
    ThemeName(String),
    SaveTheme,
    CopyTheme,
    PasteTheme,
    ThemePasted(Option<String>),
    ImportTheme,
    ThemeFilePicked(Option<PathBuf>),
    DeleteTheme(String),
    ThemeSurprise,
    ThemeFromCover,
    ThemeReset,
    OpenDataFolder(&'static str),
    OpenPath(PathBuf),

    // Saved layouts
    ApplyLayout(String),
    LayoutName(String),
    LayoutWithPlayer(bool),
    SaveLayout,
    CopyLayout,
    PasteLayout,
    LayoutPasted(Option<String>),
    ImportLayout,
    LayoutFilePicked(Option<PathBuf>),
    DeleteLayout(String),

    // Shortcuts
    RecordKey(usize),
    StopRecordingKey,
    ClearKey(usize),
    ResetKeys,

    // Plugins
    PluginInput(String),
    InstallPlugin,
    PickPlugin,
    PluginFilePicked(Option<PathBuf>),
    PluginInstalled(Result<crate::plugins::Plugin, String>),
    TogglePlugin(String, bool),
    UninstallPlugin(String),
    ReloadPlugins,

    // Lyrics
    ToggleLyrics,
    ToggleFullscreen,
    LyricsFound(String, Result<Option<Lyrics>, String>),
    SeekTo(u32),
    Tick,

    // DJ
    DjRequestChanged(String),
    DjStart,
    DjStop,
    DjSet(Result<dj::Set, String>),
    SpeechDone(Result<(), String>),

    // Settings
    Edit(Edit),
    PickIcon,
    /// Put a Haze shortcut on the desktop, with the chosen icon.
    AddDesktopShortcut,
    DesktopIconSynced(bool, Result<desktop_icon::Outcome, String>),
    SyncDockIcon,
    IconPicked(Option<PathBuf>),
    /// No file picker could be opened.
    PickFailed(String),
    /// A file was dragged onto the window.
    FileDropped(PathBuf),
    /// A built-in icon by name.
    SetIcon(&'static str),
    PickCover(String),
    CoverPicked(String, Option<PathBuf>),
    ResetCover(String),
    PickFont,
    PickVoice,
    VoicePicked(Option<PathBuf>),
    /// The default Piper voice finished downloading (or failed to).
    PiperVoiceReady(Result<(), String>),
    FontPicked(Option<PathBuf>),
    FontLoaded(Result<(), iced::font::Error>),
    OpenConfigFolder,
    SaveSettings,
    ToggleSidePanel,
    DismissNotice,
    Key(keyboard::Event),
}

/// A change to one setting from the settings page; applied live, persisted on Save.
#[derive(Debug, Clone)]
pub enum Edit {
    Theme(String),
    Accent(String),
    FontSize(f32),
    Radius(f32),
    Compact(bool),
    AlbumArt(bool),
    AccentFromCover(bool),
    AmbientBackground(bool),
    PanelOpacity(f32),
    GlowStrength(f32),
    PanelEdges(bool),
    AppFont(String),
    LyricsFont(String),
    WordHighlight(bool),
    BlurredBackground(bool),
    LyricsAlign(crate::config::LyricsAlign),
    LyricsProvider(crate::config::LyricsProvider),
    LyricsSize(f32),
    LyricsOffset(f32),
    LinesBefore(f32),
    LyricsBackgroundStrength(f32),
    OtherLines(f32),
    Provider(crate::config::LlmProvider),
    Model(String),
    BaseUrl(String),
    ApiKey(String),
    ApiKeyEnv(String),
    Mode(DjMode),
    DjName(String),
    Persona(String),
    Language(String),
    BatchSize(f32),
    RefillAt(f32),
    TalkEvery(f32),
    MaxWords(f32),
    Discovery(f32),
    Explicit(bool),
    TtsEngine(crate::config::TtsEngine),
    Voice(String),
    PiperPath(String),
    TtsModel(String),
    DuckTo(f32),
    CheckUpdates(bool),
    PlayerStyle(Box<crate::config::PlayerStyle>),
    LayoutStyle(Box<crate::config::Layout>),
}

#[derive(Debug, Clone)]
pub struct Notice {
    pub text: String,
    pub error: bool,
}

pub struct App {
    pub config: Config,
    pub colors: Colors,
    theme: Theme,
    pub login: Login,
    pub setup: Option<Setup>,
    pub settings_tab: SettingsTab,
    /// What's typed in the search box at the top of Settings.
    pub settings_query: String,
    /// The row picked from the search, lit up on its tab.
    pub settings_highlight: Option<String>,
    /// While Settings builds a tab only to read its row names, they're gathered here.
    pub settings_labels: std::cell::RefCell<Option<Vec<String>>>,
    /// Songs Spotify refused one after another; playback stops after a few.
    unavailable_in_a_row: u8,
    pub update: Option<Update>,
    pub client_id_input: String,
    api: Option<Api>,
    audio: Option<Arc<Audio>>,
    pub user_name: String,
    pub playlists: Vec<Playlist>,
    pub page: Page,
    pub tracks: Vec<Track>,
    pub loading: bool,
    /// The first songs are showing and the rest of the playlist is still arriving.
    pub loading_more: bool,
    /// Counts page loads, so parts of a playlist you've since left are ignored.
    load_gen: u64,
    /// Stops the playlist still arriving when you open something else.
    playlist_load: Option<iced::task::Handle>,
    /// Playlists the Web API refused, read straight through the playback login next time.
    via_playback: Arc<Mutex<std::collections::HashSet<String>>>,
    pub search: String,
    pub queue: Queue,
    pub playing: bool,
    pub position_ms: u32,
    /// When `position_ms` was last updated, to move the lyrics along between player updates.
    position_at: Instant,
    pub seek_preview: Option<f32>,
    pub volume: u8,
    preloaded: Option<String>,
    images: HashMap<String, image::Handle>,
    image_order: Vec<String>,
    pub show_side_panel: bool,
    pub notice: Option<Notice>,
    previous_page: Page,
    pub theme_names: Vec<String>,
    /// Family names of the fonts in the fonts folder and `font_files`.
    pub font_families: Vec<String>,
    pub icon: image::Handle,
    /// The built-in icons, decoded once for the pickers.
    pub icon_choices: Vec<(&'static str, image::Handle)>,

    pub lyrics: Option<Lyrics>,
    lyrics_for: Option<String>,
    pub lyrics_loading: bool,
    pub fullscreen: bool,
    /// Cover-derived extras for the current song: the lyrics background and the accent colour.
    cover_fx_for: Option<String>,
    pub lyrics_background: Option<image::Handle>,
    /// The same, stronger, behind the whole window (`appearance.ambient_background`).
    pub ambient: Option<image::Handle>,
    cover_accent: Option<Color>,

    pub dj_on: bool,
    pub dj_busy: bool,
    pub dj_request: String,
    pub dj_log: Vec<String>,
    dj_opened: bool,
    pub speaking: bool,
    resume_after_speech: bool,
    /// The system voice or Piper is missing, so intros aren't spoken.
    no_system_voice: bool,
    /// The default Piper voice was downloaded this run.
    piper_voice_ready: bool,

    /// Visualizer levels, smoothed from frame to frame.
    pub viz: Vec<f32>,
    /// How far the cover and the play button have turned, in radians.
    pub spin: f32,
    pub play_turn: f32,
    last_tick: Instant,
    /// The cover cut to the player's shape, and what it was made from.
    pub player_cover: Option<(String, image::Handle)>,
    /// Lyrics beside the Now Playing player (the mic button there turns them off).
    pub player_lyrics: bool,

    /// The colour being tuned in the theme maker, and what's typed in its boxes.
    pub theme_slot: usize,
    pub theme_name_input: String,
    pub hex_drafts: HashMap<&'static str, String>,
    pub layout_names: Vec<String>,
    pub layout_name_input: String,
    pub layout_with_player: bool,
    pub plugins: Vec<crate::plugins::Plugin>,
    pub plugin_input: String,
    pub plugin_busy: bool,
    /// The song the plugins last heard about, so "track" fires once per song.
    hooked_track: Option<String>,
    /// Sample data instead of Spotify (`HAZE_DEMO`); the visualizer makes up its own music.
    demo: bool,
    /// HAZE_BENCH=settings|tracks scrolls that list for a few seconds and prints frame times.
    bench: Option<(&'static str, Vec<Instant>)>,
    /// The song list's scroll position and height, so only the rows on screen are built.
    track_scroll: (f32, f32),
    /// The shortcut waiting for you to press its new keys.
    pub recording_key: Option<usize>,
}

fn err(e: anyhow::Error) -> String {
    format!("{e:#}")
}

type Parts = iced::futures::channel::mpsc::Sender<Result<Vec<Track>, String>>;

/// Loads a playlist, handing its songs over a page at a time so the first ones show at once.
///
/// The Web API only shows developer apps playlists you own or help edit, so for anyone else's
/// (and Spotify's own) it says 403. Those are read through the playback login instead, the way
/// Spotify's apps do, and remembered so the next visit goes straight there.
async fn stream_playlist(
    api: Api,
    audio: Option<Arc<Audio>>,
    settings: crate::config::PlaybackConfig,
    id: String,
    known: Arc<Mutex<std::collections::HashSet<String>>>,
    tx: &mut Parts,
) -> anyhow::Result<()> {
    use crate::spotify::api::{MAX_LIST, status};
    use crate::spotify::lists::CHUNK;
    use iced::futures::{SinkExt, StreamExt};
    use reqwest::StatusCode;

    let refused = |e: &anyhow::Error| matches!(status(e), Some(StatusCode::FORBIDDEN | StatusCode::NOT_FOUND | StatusCode::TOO_MANY_REQUESTS));
    let web_error = if known.lock().expect("playlist set").contains(&id) {
        None
    } else {
        match api.playlist_first_page(&id, None).await {
            Ok((first, mut next)) => {
                let mut count = first.len();
                tx.send(Ok(first)).await?;
                while let Some(url) = next.take().filter(|_| count < MAX_LIST) {
                    let (more, after) = api.track_page(&url, None).await?;
                    count += more.len();
                    tx.send(Ok(more)).await?;
                    next = after;
                }
                return Ok(());
            }
            Err(e) if refused(&e) => Some(e),
            Err(e) => return Err(e),
        }
    };
    let Some(audio) = audio else {
        return Err(anyhow::anyhow!("Haze opens other people's playlists through the playback login, which hasn't connected yet. Try again in a moment."));
    };

    let mut sent = 0;
    let via_session = async {
        let uris = audio.playlist_uris(&settings, &id).await?;
        if uris.is_empty() {
            tx.send(Ok(Vec::new())).await?;
            return anyhow::Ok(());
        }
        // A few requests at once, still handed over in order.
        let mut parts = iced::futures::stream::iter(uris.chunks(CHUNK).map(<[String]>::to_vec))
            .map(|chunk| {
                let audio = audio.clone();
                async move { audio.tracks(&chunk).await }
            })
            .buffered(3);
        while let Some(part) = parts.next().await {
            tx.send(Ok(part?)).await?;
            sent += 1;
        }
        anyhow::Ok(())
    };
    match via_session.await {
        Ok(()) => {
            known.lock().expect("playlist set").insert(id);
            return Ok(());
        }
        Err(e) if sent > 0 => return Err(e),
        Err(e) => log::warn!("couldn't read playlist {id} through the playback login: {e:#}"),
    }

    // Last try: the Web API with the playback login's token.
    let blocked = || {
        anyhow::anyhow!("Spotify won't let Haze open this playlist. Try saving its songs to a playlist of your own.")
    };
    let token = audio.web_token(&settings).await.map_err(|e| {
        log::warn!("couldn't get a playback login token for playlist {id}: {e:#}");
        blocked()
    })?;
    match api.playlist_tracks(&id, Some(&token)).await {
        Ok(tracks) => {
            tx.send(Ok(tracks)).await?;
            Ok(())
        }
        Err(e) => {
            log::warn!("playlist {id} still refused with the playback login: {e:#}; first refusal: {web_error:?}");
            Err(blocked())
        }
    }
}

impl App {
    fn new(config: Config, font_families: Vec<String>) -> (Self, Task<Message>) {
        let colors = theme::resolve(&config.appearance);
        let has_client = crate::config::non_empty(&config.spotify.client_id).is_some();
        let app = Self {
            theme: theme::iced_theme(&colors),
            colors,
            login: if has_client { Login::LoggedOut } else { Login::NeedsClientId },
            setup: (!config.setup_done).then(|| Setup::new(SetupStep::Hello)),
            update: None,
            settings_tab: SettingsTab::Dj,
            settings_query: String::new(),
            settings_highlight: None,
            settings_labels: Default::default(),
            unavailable_in_a_row: 0,
            client_id_input: config.spotify.client_id.clone(),
            api: None,
            audio: None,
            user_name: String::new(),
            playlists: Vec::new(),
            page: Page::Dj,
            tracks: Vec::new(),
            loading: false,
            loading_more: false,
            load_gen: 0,
            playlist_load: None,
            via_playback: Arc::default(),
            search: String::new(),
            queue: Queue::default(),
            playing: false,
            position_ms: 0,
            position_at: Instant::now(),
            seek_preview: None,
            volume: config.playback.volume,
            preloaded: None,
            images: HashMap::new(),
            image_order: Vec::new(),
            show_side_panel: config.layout.show_side_panel,
            notice: None,
            previous_page: Page::Dj,
            theme_names: Vec::new(),
            font_families,
            icon: icon_handle(&config.appearance.app_icon),
            icon_choices: custom::BUILTIN_ICONS.iter().map(|(name, bytes)| (*name, image::Handle::from_bytes(*bytes))).collect(),
            lyrics: None,
            lyrics_for: None,
            lyrics_loading: false,
            fullscreen: false,
            cover_fx_for: None,
            lyrics_background: None,
            ambient: None,
            cover_accent: None,
            dj_on: false,
            dj_busy: false,
            dj_request: String::new(),
            dj_log: Vec::new(),
            dj_opened: false,
            speaking: false,
            resume_after_speech: false,
            no_system_voice: false,
            piper_voice_ready: false,
            viz: Vec::new(),
            spin: 0.0,
            play_turn: 0.0,
            last_tick: Instant::now(),
            player_cover: None,
            player_lyrics: true,
            theme_slot: 4,
            theme_name_input: String::new(),
            hex_drafts: HashMap::new(),
            layout_names: Vec::new(),
            layout_name_input: String::new(),
            layout_with_player: true,
            plugins: Vec::new(),
            plugin_input: String::new(),
            plugin_busy: false,
            hooked_track: None,
            demo: false,
            bench: None,
            track_scroll: (0.0, 2000.0),
            recording_key: None,
            config,
        };
        let mut app = app;
        app.reload_plugins();
        crate::plugins::run_hooks(&app.config.plugins.enabled, "start", &[]);
        app.refresh_theme_names();
        let demo = std::env::var("HAZE_DEMO").ok();
        // HAZE_DEMO=setup (or setup-look, setup-spotify, setup-dj, setup-login, setup-done) shows the setup.
        if let Some(step) = demo.as_deref().and_then(|d| d.strip_prefix("setup")) {
            let step = match step {
                "-look" => SetupStep::Look,
                "-spotify" => SetupStep::Spotify,
                "-dj" => SetupStep::Dj,
                "-login" => SetupStep::Login,
                "-done" => SetupStep::Done,
                _ => SetupStep::Hello,
            };
            app.user_name = "Haz".into();
            app.setup = Some(Setup::new(step));
            return (app, Task::none());
        }
        if demo.is_some() {
            app.load_demo();
            if demo.as_deref() == Some("update") {
                app.update = Some(Update { release: update::Release::demo(), status: UpdateStatus::Available });
            }
            return (app, Task::none());
        }
        // Log straight back in when a previous login is cached. During the setup this waits for
        // its login step, so the browser doesn't open over the welcome screen.
        let login = if has_client && app.setup.is_none() && Auth::has_cached_login() { Task::done(Message::Login) } else { Task::none() };
        let check = if app.config.updates.check { Task::done(Message::CheckForUpdates(false)) } else { Task::none() };
        let icon = app.config.appearance.app_icon.clone();
        // Keeps a desktop launcher in step with an icon chosen before Haze could do that. The
        // Windows shortcut and Haze.app are only changed when you pick an icon.
        let desktop = if cfg!(target_os = "linux") { sync_desktop_icon(icon, false) } else { Task::none() };
        (app, Task::batch([login, check, desktop, Task::done(Message::SyncDockIcon)]))
    }

    fn title(&self) -> String {
        match self.queue.current() {
            Some(e) => format!("{} · {} — Haze", e.track.name, e.track.artist_line()),
            None => "Haze".into(),
        }
    }

    fn theme(&self) -> Theme {
        self.theme.clone()
    }

    fn subscription(&self) -> Subscription<Message> {
        let mut subs = vec![
            Subscription::run(player_events),
            keyboard::listen().map(Message::Key),
            iced::event::listen_with(|event, _, _| match event {
                iced::Event::Window(window::Event::FileDropped(path)) => Some(Message::FileDropped(path)),
                _ => None,
            }),
        ];
        if let Some(setup) = self.setup.as_ref().filter(|s| s.animating(&self.login)) {
            // Slides get every frame; the slower loops (the hello, waiting dots) run at 30 fps,
            // which looks the same and costs half the CPU.
            if setup.entered.elapsed() < Duration::from_millis(900) {
                subs.push(window::frames().map(|_| Message::Frame));
            } else {
                subs.push(iced::time::every(Duration::from_millis(33)).map(|_| Message::Frame));
            }
        }
        // Redraw at 30 fps for the smooth scroll and word fill, only while synced lyrics are on screen.
        if self.page == Page::Lyrics && self.playing && self.lyrics.as_ref().is_some_and(|l| l.synced) {
            subs.push(iced::time::every(Duration::from_millis(33)).map(|_| Message::Tick));
        } else if self.page == Page::Player && (self.playing || self.viz.iter().any(|&l| l > 0.01)) {
            // The visualizer, the turning cover and the wave in the seek bar.
            let fps = self.config.player.fps.clamp(10, 120) as u64;
            subs.push(iced::time::every(Duration::from_millis(1000 / fps)).map(|_| Message::Tick));
        }
        if self.bench.is_some() {
            subs.push(window::frames().map(Message::BenchFrame));
        }
        Subscription::batch(subs)
    }

    fn set_position(&mut self, ms: u32) {
        self.position_ms = ms;
        self.position_at = Instant::now();
    }

    /// The playback position right now, estimated between the player's half-second updates.
    pub fn live_position(&self) -> u32 {
        if !self.playing {
            return self.position_ms;
        }
        let elapsed = self.position_at.elapsed().as_millis().min(2_000) as u32;
        self.position_ms + elapsed
    }

    fn refresh_theme_names(&mut self) {
        self.theme_names = theme::PRESETS.iter().map(|s| s.to_string()).chain(theme::custom_themes()).collect();
        self.layout_names = crate::layouts::saved();
    }

    /// Re-reads the plugins folder and points theme and layout lookups at the plugins that are on.
    fn reload_plugins(&mut self) {
        self.plugins = crate::plugins::list();
        let installed: Vec<&str> = self.plugins.iter().map(|p| p.id.as_str()).collect();
        self.config.plugins.enabled.retain(|id| installed.contains(&id.as_str()));
        let enabled = &self.config.plugins.enabled;
        theme::set_plugin_dirs(crate::plugins::content_dirs(enabled, "themes"));
        crate::layouts::set_plugin_dirs(crate::plugins::content_dirs(enabled, "layouts"));
        self.refresh_theme_names();
        self.refresh_theme();
    }

    /// Tells the plugins that are on about `event`, with the current song.
    fn hook(&self, event: &str, extra: &[(&str, String)]) {
        if self.config.plugins.enabled.is_empty() {
            return;
        }
        let mut vars: Vec<(&str, String)> = match self.queue.current() {
            Some(e) => vec![
                ("HAZE_TITLE", e.track.name.clone()),
                ("HAZE_ARTIST", e.track.artist_line()),
                ("HAZE_ALBUM", e.track.album.clone()),
                ("HAZE_TRACK_ID", e.track.id.clone()),
                ("HAZE_TRACK_URI", e.track.uri.clone()),
                ("HAZE_COVER", e.track.image_url.clone().unwrap_or_default()),
                ("HAZE_DURATION_MS", e.track.duration_ms.to_string()),
            ],
            None => Vec::new(),
        };
        vars.push(("HAZE_PLAYING", if self.playing { "1" } else { "0" }.to_string()));
        vars.extend(extra.iter().cloned());
        crate::plugins::run_hooks(&self.config.plugins.enabled, event, &vars);
    }

    fn import_theme_text(&mut self, text: &str, fallback: &str) {
        match theme::import_theme(text, fallback) {
            Ok(slug) => {
                self.config.appearance.theme = slug.clone();
                self.config.appearance.colors = Default::default();
                self.refresh_theme_names();
                self.refresh_theme();
                self.notify(format!("Added the theme \"{slug}\" and switched to it."), false);
            }
            Err(e) => self.notify(e.to_string(), true),
        }
    }

    fn import_layout_text(&mut self, text: &str, fallback: &str) {
        match crate::layouts::import(text, fallback) {
            Ok(name) => {
                self.refresh_theme_names();
                let _ = self.update(Message::ApplyLayout(name.clone()));
                self.notify(format!("Added the layout \"{name}\" and switched to it."), false);
            }
            Err(e) => self.notify(e.to_string(), true),
        }
    }

    fn install_plugin(&mut self, source: crate::plugins::Source) -> Task<Message> {
        self.plugin_busy = true;
        Task::perform(async move { crate::plugins::install(source).await.map_err(err) }, Message::PluginInstalled)
    }

    /// The theme maker's colours, written as overrides on the current theme.
    fn set_theme_color(&mut self, slot: usize, hex: String) {
        let o = &mut self.config.appearance.colors;
        let target = match slot {
            0 => &mut o.background,
            1 => &mut o.surface,
            2 => &mut o.text,
            3 => &mut o.muted_text,
            4 => &mut o.accent,
            _ => &mut o.danger,
        };
        *target = hex;
    }

    fn set_all_theme_colors(&mut self, colors: &Colors) {
        for i in 0..6 {
            self.set_theme_color(i, theme::to_hex(view::theme_slot_color(colors, i)));
        }
        self.hex_drafts.clear();
        self.refresh_theme();
    }

    /// Recomputes the blurred lyrics background and the cover accent when the song's cover changes.
    fn update_cover_fx(&mut self, force: bool) {
        let url = self.queue.current().and_then(|e| e.track.image_url.clone());
        if !force && url == self.cover_fx_for {
            return;
        }
        let bytes = url.as_ref().and_then(|u| match self.images.get(u) {
            Some(image::Handle::Bytes(_, bytes)) => Some(bytes.clone()),
            _ => None,
        });
        if url.is_some() && bytes.is_none() {
            return; // the cover is still downloading; Message::Image calls back
        }
        self.cover_fx_for = url;
        let base = theme::resolve(&self.config.appearance);
        let keep = |percent: f32| (percent / 100.0).clamp(0.05, 1.0);
        let (lyrics, glow) = (keep(self.config.lyrics.background_strength), keep(self.config.appearance.glow_strength));
        self.lyrics_background = bytes.as_ref().and_then(|b| custom::blurred_cover(b, base.background, lyrics));
        self.ambient = bytes.as_ref().and_then(|b| custom::blurred_cover(b, base.background, glow));
        self.cover_accent = bytes.as_ref().and_then(|b| theme::accent_from_image(b));
        self.update_player_cover();
        self.refresh_theme();
    }

    /// Cuts the current cover to the player's shape, unless it already is.
    fn update_player_cover(&mut self) {
        let Some(url) = self.queue.current().and_then(|e| e.track.image_url.clone()) else {
            self.player_cover = None;
            return;
        };
        let outline = self.cover_outline();
        let key = format!("{url}|{outline:?}");
        if self.player_cover.as_ref().is_some_and(|(k, _)| *k == key) {
            return;
        }
        let Some(image::Handle::Bytes(_, bytes)) = self.images.get(&url) else { return };
        self.player_cover = custom::shaped_cover(bytes, outline).map(|h| (key, h));
    }

    /// One frame of the Now Playing page: the visualizer levels and the turning cover.
    fn tick_player(&mut self) {
        let dt = self.last_tick.elapsed().as_secs_f32().min(0.2);
        self.last_tick = Instant::now();
        if self.page != Page::Player {
            return;
        }
        let p = &self.config.player;
        if self.playing {
            if p.spin {
                self.spin = (self.spin + dt * p.spin_speed / 60.0 * std::f32::consts::TAU) % std::f32::consts::TAU;
            }
            if p.play_spin {
                self.play_turn = (self.play_turn + dt * 0.35) % std::f32::consts::TAU;
            }
        }
        let bands = self.visualizer_bands();
        let target = if self.demo && self.playing {
            let t = self.position_at.elapsed().as_secs_f32();
            (0..bands)
                .map(|b| {
                    let x = b as f32 / bands as f32;
                    let beat = (t * 4.2).sin().max(0.0).powi(3) * (1.0 - x);
                    (0.25 + 0.35 * (t * 2.3 + x * 9.0).sin().abs() * (1.0 - 0.5 * x) + 0.4 * beat).min(1.0)
                })
                .collect()
        } else if self.playing && (p.visualizer != crate::config::Visualizer::Off || p.pulse > 0.0) {
            crate::visualizer::spectrum(bands, crate::player::OUTPUT_DELAY_MS)
        } else {
            vec![0.0; bands]
        };
        if self.viz.len() != bands {
            self.viz = vec![0.0; bands];
        }
        let gain = p.visualizer_sensitivity / 100.0;
        // Smoothing is per frame at 30 fps; scale it so the feel doesn't change with the frame rate.
        let keep = (p.visualizer_smoothing / 100.0).clamp(0.0, 0.95).powf(dt * 30.0);
        for (level, t) in self.viz.iter_mut().zip(target) {
            let t = (t * gain).min(1.0);
            // Rise quickly, fall slowly, like a VU meter.
            *level = if t > *level { t * 0.7 + *level * 0.3 } else { *level * keep + t * (1.0 - keep) };
        }
    }

    fn set_fullscreen(&mut self, on: bool) -> Task<Message> {
        if self.fullscreen == on {
            return Task::none();
        }
        self.fullscreen = on;
        let mode = if on { window::Mode::Fullscreen } else { window::Mode::Windowed };
        window::latest().and_then(move |id| window::set_mode(id, mode))
    }

    /// Looks up lyrics for the current song unless they're already loaded or loading.
    fn fetch_lyrics(&mut self) -> Task<Message> {
        let Some(track) = self.queue.current().map(|e| e.track.clone()) else {
            return Task::none();
        };
        if self.lyrics_for.as_deref() == Some(track.id.as_str()) {
            return Task::none();
        }
        self.lyrics_for = Some(track.id.clone());
        self.lyrics = None;
        self.lyrics_loading = true;
        let audio = self.audio.clone();
        let sources = self.config.lyrics.sources.clone();
        let settings = self.config.playback.clone();
        let id = track.id.clone();
        Task::perform(
            async move {
                for source in sources {
                    let found = match source.to_ascii_lowercase().as_str() {
                        "spotify" => {
                            let Some(audio) = &audio else { continue };
                            async {
                                audio.ensure_connected(&settings).await?;
                                let json = audio.spotify_lyrics(&track.id).await?;
                                lyrics::parse_spotify(&track, &json).map(Some)
                            }
                            .await
                        }
                        "lrclib" => lyrics::lrclib(&track).await,
                        other => {
                            log::warn!("unknown lyrics source {other:?}");
                            continue;
                        }
                    };
                    match found {
                        Ok(Some(found)) => return Ok(Some(found)),
                        Ok(None) => {}
                        Err(e) => log::debug!("lyrics from {source}: {e:#}"),
                    }
                }
                Ok(None)
            },
            move |r| Message::LyricsFound(id.clone(), r),
        )
    }

    /// A file dragged onto the window: a font is added, and an image becomes the cover of the
    /// playlist on screen, or the app icon from Settings or the setup.
    fn file_dropped(&mut self, path: PathBuf) -> Task<Message> {
        let ext = path.extension().and_then(|e| e.to_str()).unwrap_or_default().to_ascii_lowercase();
        if ["ttf", "otf", "ttc"].contains(&ext.as_str()) {
            return Task::done(Message::FontPicked(Some(path)));
        }
        if ext == "zip" || (path.is_dir() && path.join("plugin.toml").is_file()) {
            return self.install_plugin(crate::plugins::Source::Local(path));
        }
        if ext == "toml" {
            // A layout file has a [layout] table; anything else is taken as a theme.
            let text = std::fs::read_to_string(&path).unwrap_or_default();
            let is_layout = toml::from_str::<toml::Table>(&text).is_ok_and(|t| t.contains_key("layout"));
            return Task::done(if is_layout { Message::LayoutFilePicked(Some(path)) } else { Message::ThemeFilePicked(Some(path)) });
        }
        if !custom::IMAGE_TYPES.contains(&ext.as_str()) {
            self.notify(
                "Haze can use images, TTF or OTF fonts, theme and layout files (.toml) and plugins (.zip).",
                true,
            );
            return Task::none();
        }
        match &self.page {
            _ if self.setup.is_some() => Task::done(Message::IconPicked(Some(path))),
            Page::Settings => Task::done(Message::IconPicked(Some(path))),
            Page::Liked => Task::done(Message::CoverPicked("liked".into(), Some(path))),
            Page::Playlist(p) => Task::done(Message::CoverPicked(p.id.clone(), Some(path))),
            _ => {
                self.notify("Drop an image on a playlist to make it the cover, or on Settings to make it the app icon.", false);
                Task::none()
            }
        }
    }

    fn apply_icon(&mut self) -> Task<Message> {
        self.icon = icon_handle(&self.config.appearance.app_icon);
        let Some(icon) = custom::window_icon(&self.config.appearance.app_icon) else {
            return Task::none();
        };
        window::latest().and_then(move |id| window::set_icon(id, icon.clone()))
    }

    /// After the icon changes: the app menu entry, the Dock, and the desktop shortcut.
    fn sync_menu_entry(&mut self) -> Task<Message> {
        desktop_icon::set_dock_icon(&self.config.appearance.app_icon);
        let icon = self.config.appearance.app_icon.clone();
        Task::perform(
            async move {
                tokio::task::spawn_blocking(move || {
                    if let Err(e) = custom::sync_menu_entry(&icon) {
                        log::warn!("app menu entry: {e:#}");
                    }
                    desktop_icon::sync(&icon, false).map_err(|e| format!("{e:#}"))
                })
                .await
                .unwrap_or_else(|e| Err(e.to_string()))
            },
            |r| Message::DesktopIconSynced(false, r),
        )
    }

    fn save_quietly(&mut self) {
        if let Err(e) = self.config.save() {
            self.notify(format!("Couldn't save config: {e:#}"), true);
        }
    }

    /// Moves the setup on, saving what each step collected.
    fn setup_next(&mut self) -> Task<Message> {
        let Some(step) = self.setup.as_ref().map(|s| s.step) else { return Task::none() };
        let next = match step {
            SetupStep::Hello => SetupStep::Look,
            SetupStep::Look => SetupStep::Spotify,
            SetupStep::Spotify => {
                let id = self.client_id_input.trim().to_string();
                if id.is_empty() {
                    return Task::none();
                }
                if id != self.config.spotify.client_id && self.login == Login::LoggedIn {
                    // A different Spotify app means logging in again.
                    let _ = self.update(Message::Logout);
                }
                self.config.spotify.client_id = id;
                if self.login == Login::NeedsClientId {
                    self.login = Login::LoggedOut;
                }
                SetupStep::Dj
            }
            SetupStep::Dj if self.login == Login::LoggedIn => SetupStep::Done,
            SetupStep::Dj => SetupStep::Login,
            SetupStep::Login => return Task::done(Message::Login),
            SetupStep::Done => return Task::done(Message::SetupFinish),
        };
        if step != SetupStep::Hello
            && let Err(e) = self.config.save()
        {
            self.notify(format!("Couldn't save settings: {e:#}"), true);
        }
        if let Some(setup) = &mut self.setup {
            setup.go(next);
        }
        Task::none()
    }

    fn notify(&mut self, text: impl Into<String>, error: bool) {
        let text = text.into();
        if error {
            log::error!("{text}");
        }
        self.notice = Some(Notice { text, error });
    }

    fn refresh_theme(&mut self) {
        self.colors = theme::resolve(&self.config.appearance);
        if self.config.appearance.accent_from_cover
            && let Some(accent) = self.cover_accent
        {
            self.colors.accent = accent;
        }
        self.theme = theme::iced_theme(&self.colors);
    }

    pub fn image(&self, url: &str) -> Option<&image::Handle> {
        self.images.get(url)
    }

    fn fetch_image(&self, url: Option<&String>) -> Task<Message> {
        let (Some(api), Some(url)) = (self.api.clone(), url.cloned()) else {
            return Task::none();
        };
        if !self.config.appearance.show_album_art || self.images.contains_key(&url) {
            return Task::none();
        }
        Task::perform(
            async move {
                let bytes = api.fetch_image(&url).await.map_err(err);
                (url, bytes)
            },
            |(url, bytes)| Message::Image(url, bytes),
        )
    }

    fn load_page(&mut self, page: Page) -> Task<Message> {
        let big = matches!(page, Page::Lyrics | Page::Player);
        let leave_fullscreen = if big { Task::none() } else { self.set_fullscreen(false) };
        if big && !matches!(self.page, Page::Lyrics | Page::Player) {
            self.previous_page = self.page.clone();
        }
        let extra = match &page {
            Page::Lyrics => self.fetch_lyrics(),
            Page::Player => {
                self.last_tick = Instant::now();
                self.update_player_cover();
                self.fetch_lyrics()
            }
            Page::Playlist(p) => self.fetch_image(p.image_url.as_ref()),
            Page::Settings => {
                self.refresh_theme_names();
                Task::none()
            }
            _ => Task::none(),
        };
        Task::batch([leave_fullscreen, extra, self.open_page(page)])
    }

    fn open_page(&mut self, page: Page) -> Task<Message> {
        self.page = page.clone();
        self.load_gen += 1;
        self.loading_more = false;
        self.playlist_load = None;
        let Some(api) = self.api.clone() else {
            return Task::none();
        };
        let fetch = match &page {
            Page::Liked => {
                let api = api.clone();
                Some(Task::perform(async move { api.liked_tracks().await.map_err(err) }, {
                    let page = page.clone();
                    move |r| Message::Tracks(page.clone(), r)
                }))
            }
            Page::Playlist(p) => {
                let (load, id, audio, settings, known) =
                    (self.load_gen, p.id.clone(), self.audio.clone(), self.config.playback.clone(), self.via_playback.clone());
                let parts = iced::stream::channel(4, async move |mut tx| {
                    if let Err(e) = stream_playlist(api, audio, settings, id, known, &mut tx).await {
                        let _ = iced::futures::SinkExt::send(&mut tx, Err(err(e))).await;
                    }
                });
                let (task, handle) = Task::run(parts, move |r| Message::PlaylistPart(load, r))
                    .chain(Task::done(Message::PlaylistDone(load)))
                    .abortable();
                self.playlist_load = Some(handle.abort_on_drop());
                Some(task)
            }
            Page::Search => {
                self.tracks.clear();
                None
            }
            Page::Dj | Page::Settings | Page::Lyrics | Page::Player => None,
        };
        match fetch {
            Some(task) => {
                self.loading = true;
                self.tracks.clear();
                task
            }
            None => Task::none(),
        }
    }

    /// Starts playing the queue's current entry, saying the DJ intro first if there is one.
    fn play_current(&mut self) -> Task<Message> {
        let Some(entry) = self.queue.current().cloned() else {
            self.playing = false;
            return Task::none();
        };
        let Some(audio) = self.audio.clone() else {
            self.notify("Playback isn't connected yet", true);
            return Task::none();
        };
        self.set_position(0);
        self.preloaded = None;
        self.update_cover_fx(false);
        let lyrics = if self.page == Page::Lyrics { self.fetch_lyrics() } else { Task::none() };

        let intro = match &entry.origin {
            Origin::Dj { intro: Some(intro) } if self.dj_on && self.config.dj.mode != DjMode::Queue => {
                self.dj_log.push(format!("{}: {}", self.config.dj.name, intro));
                (self.config.dj.mode == DjMode::Voice).then(|| intro.clone())
            }
            _ => None,
        };

        let duck_to = self.config.dj.tts.duck_to;
        let start_playing = intro.is_none() || duck_to > 0;
        let settings = self.config.playback.clone();
        let uri = entry.track.uri.clone();
        let load_audio = audio.clone();
        let load = Task::perform(
            async move {
                load_audio.ensure_connected(&settings).await.map_err(err)?;
                load_audio.load(&uri, start_playing, 0).map_err(err)
            },
            Message::PlayerResult,
        );

        let mut tasks = vec![load, self.fetch_image(entry.track.image_url.as_ref()), lyrics, self.maybe_refill()];
        if let Some(text) = &intro {
            self.hook("dj", &[("HAZE_DJ_TEXT", text.clone())]);
        }
        if let Some(text) = intro {
            tasks.push(self.speak(text, start_playing));
        }
        Task::batch(tasks)
    }

    fn speak(&mut self, text: String, music_playing: bool) -> Task<Message> {
        let Some(audio) = self.audio.clone() else {
            return Task::none();
        };
        if self.no_system_voice && self.config.dj.tts.engine != crate::config::TtsEngine::OpenAI {
            return if music_playing { Task::none() } else { Task::done(Message::SpeechDone(Ok(()))) };
        }
        self.speaking = true;
        self.resume_after_speech = !music_playing;
        if music_playing {
            audio.set_volume((self.volume as u32 * self.config.dj.tts.duck_to as u32 / 100) as u8);
        }
        let config = self.config.dj.clone();
        Task::perform(async move { dj::tts::speak(&config, &text).await.map_err(err) }, Message::SpeechDone)
    }

    /// Asks the DJ for more songs when it is on and the queue is running low.
    fn maybe_refill(&mut self) -> Task<Message> {
        if !self.dj_on || self.dj_busy || self.queue.up_next().len() > self.config.dj.refill_at {
            return Task::none();
        }
        self.request_set()
    }

    fn request_set(&mut self) -> Task<Message> {
        let Some(api) = self.api.clone() else {
            return Task::none();
        };
        self.dj_busy = true;
        let config = self.config.dj.clone();
        let opening = !self.dj_opened;
        let base = dj::Context {
            now_playing: self.queue.current().map(|e| e.track.clone()),
            history: self.queue.history(10).iter().map(|e| e.track.clone()).collect(),
            up_next: self.queue.up_next().iter().take(10).map(|e| e.track.clone()).collect(),
            request: self.dj_request.clone(),
            opening,
            ..Default::default()
        };
        Task::perform(
            async move {
                let (top_tracks, top_artists, recent) = dj::taste(&api).await;
                let history = if base.history.is_empty() { recent } else { base.history.clone() };
                let ctx = dj::Context { top_tracks, top_artists, history, ..base };
                dj::plan_set(&api, &config, ctx).await.map_err(err)
            },
            Message::DjSet,
        )
    }

    fn update(&mut self, message: Message) -> Task<Message> {
        match message {
            Message::ClientIdChanged(s) => self.client_id_input = s,
            Message::SaveClientId => {
                let id = self.client_id_input.trim().to_string();
                if id.is_empty() {
                    return Task::none();
                }
                self.config.spotify.client_id = id;
                if let Err(e) = self.config.save() {
                    self.notify(format!("Couldn't save config: {e:#}"), true);
                }
                self.login = Login::LoggedOut;
                return Task::done(Message::Login);
            }
            Message::Login => {
                self.login = Login::InProgress;
                let settings = self.config.spotify.clone();
                return Task::perform(
                    async move { Auth::login(settings).await.map(Api::new).map_err(err) },
                    Message::LoggedIn,
                );
            }
            Message::LoggedIn(Ok(api)) => {
                self.login = Login::LoggedIn;
                if let Some(setup) = self.setup.as_mut().filter(|s| s.step == SetupStep::Login) {
                    setup.go(SetupStep::Done);
                }
                self.api = Some(api.clone());
                let tx = PLAYER_TX.get().expect("player channel").clone();
                let (a1, a2) = (api.clone(), api.clone());
                let playback = self.config.playback.clone();
                if !crate::player::has_playback_login() {
                    self.notify("Your browser opened Spotify once more so Haze can play music. Approve it there.", false);
                }
                return Task::batch([
                    Task::perform(
                        async move { Audio::connect(playback, tx).await.map(Arc::new).map_err(err) },
                        Message::AudioReady,
                    ),
                    Task::perform(async move { a1.display_name().await.map_err(err) }, Message::Profile),
                    Task::perform(async move { a2.playlists().await.map_err(err) }, Message::Playlists),
                ]);
            }
            Message::LoggedIn(Err(e)) => {
                self.login = Login::LoggedOut;
                self.notify(e, true);
            }
            Message::AudioReady(Ok(audio)) => {
                self.audio = Some(audio);
                if self.notice.as_ref().is_some_and(|n| n.text.starts_with("Your browser opened Spotify once more")) {
                    self.notice = None;
                }
            }
            Message::AudioReady(Err(e)) => self.notify(e, true),
            Message::Profile(Ok(name)) => self.user_name = name,
            Message::Playlists(Ok(list)) => {
                self.playlists = list;
                // Covers for the sidebar. They stay loaded (see Message::Image).
                let urls: Vec<String> = self.playlists.iter().filter_map(|p| p.image_url.clone()).collect();
                return Task::batch(urls.iter().map(|u| self.fetch_image(Some(u))));
            }
            Message::Profile(Err(e)) | Message::Playlists(Err(e)) => self.notify(e, true),
            Message::Logout => {
                if let Some(audio) = &self.audio {
                    audio.stop();
                }
                if let Err(e) = Auth::logout() {
                    self.notify(format!("{e:#}"), true);
                }
                self.api = None;
                self.audio = None;
                self.playlists.clear();
                self.tracks.clear();
                self.queue = Queue::default();
                self.login = Login::LoggedOut;
            }
            Message::SetupNext => return self.setup_next(),
            Message::SetupBack => {
                if let Some(setup) = &mut self.setup
                    && let Some(i) = setup.step.index().checked_sub(1)
                {
                    setup.go(SetupStep::ALL[i]);
                }
            }
            Message::SetupFinish => {
                self.setup = None;
                if !self.config.setup_done {
                    self.config.setup_done = true;
                    if let Err(e) = self.config.save() {
                        self.notify(format!("Couldn't save config: {e:#}"), true);
                    }
                }
                if self.login != Login::LoggedIn {
                    self.login = if self.config.spotify.client_id.trim().is_empty() {
                        Login::NeedsClientId
                    } else {
                        Login::LoggedOut
                    };
                }
            }
            Message::RunSetup => self.setup = Some(Setup::new(SetupStep::Hello)),
            Message::OpenUrl(url) => custom::open_url(&url),
            Message::CopyRedirectUri => {
                if let Some(setup) = &mut self.setup {
                    setup.copied = Some(Instant::now());
                }
                return iced::clipboard::write(self.config.spotify.redirect_uri.clone());
            }
            Message::Frame => {}
            Message::BenchFrame(at) => {
                let Some((target, frames)) = &mut self.bench else { return Task::none() };
                frames.push(at);
                let n = frames.len();
                if n < 250 {
                    let dy = if (n / 60) % 2 == 0 { 30.0 } else { -30.0 };
                    // Scrolling by itself doesn't ask for a redraw, so a message follows it.
                    return iced::widget::operation::scroll_by(*target, iced::widget::scrollable::AbsoluteOffset { x: 0.0, y: dy })
                        .chain(Task::done(Message::Frame));
                }
                let mut gaps: Vec<f64> = frames.windows(2).skip(20).map(|w| (w[1] - w[0]).as_secs_f64() * 1000.0).collect();
                gaps.sort_by(f64::total_cmp);
                let avg = gaps.iter().sum::<f64>() / gaps.len() as f64;
                eprintln!("bench {target}: {avg:.1} ms a frame on average, p95 {:.1} ms", gaps[gaps.len() * 95 / 100]);
                return iced::exit();
            }

            Message::Open(page) => return self.load_page(page),
            Message::TracksScrolled(offset, height) => self.track_scroll = (offset, height),
            Message::Tracks(page, result) => {
                if page == self.page {
                    self.loading = false;
                    match result {
                        Ok(tracks) => {
                            self.tracks = tracks;
                            self.track_scroll.0 = 0.0;
                            return iced::widget::operation::snap_to("tracks", iced::widget::scrollable::RelativeOffset::START);
                        }
                        Err(e) => self.notify(e, true),
                    }
                }
            }
            Message::PlaylistPart(load, result) if load == self.load_gen => match result {
                Ok(tracks) if self.loading => {
                    self.loading = false;
                    self.loading_more = true;
                    self.tracks = tracks;
                    self.track_scroll.0 = 0.0;
                    return iced::widget::operation::snap_to("tracks", iced::widget::scrollable::RelativeOffset::START);
                }
                Ok(tracks) => self.tracks.extend(tracks),
                Err(e) => {
                    let partial = !self.loading;
                    self.loading = false;
                    self.loading_more = false;
                    self.notify(if partial { format!("Couldn't load the rest of this playlist: {e}") } else { e }, true);
                }
            },
            Message::PlaylistPart(..) => {}
            Message::PlaylistDone(load) => {
                if load == self.load_gen {
                    self.loading = false;
                    self.loading_more = false;
                }
            }
            Message::SearchChanged(s) => self.search = s,
            Message::SearchSubmit => {
                let (Some(api), q) = (self.api.clone(), self.search.trim().to_string()) else {
                    return Task::none();
                };
                if q.is_empty() {
                    return Task::none();
                }
                self.loading = true;
                return Task::perform(async move { api.search_tracks(&q, 10).await.map_err(err) }, |r| {
                    Message::Tracks(Page::Search, r)
                });
            }
            Message::PlayFrom(i) => {
                let tracks = self.tracks.clone();
                self.queue.play_list(&tracks, i);
                return self.play_current();
            }
            Message::QueueTrack(i) => {
                if let Some(track) = self.tracks.get(i).cloned() {
                    self.queue.push(Entry { track, origin: Origin::User });
                    if self.queue.current().is_none() {
                        self.queue.advance(true);
                        return self.play_current();
                    }
                }
            }
            Message::PlayNextTrack(i) => {
                if let Some(track) = self.tracks.get(i).cloned() {
                    self.queue.play_next(Entry { track, origin: Origin::User });
                }
            }

            Message::Player(update) => return self.on_player(update),
            Message::PlayerResult(Err(e)) => self.notify(e, true),
            Message::PlayerResult(Ok(())) => {}
            Message::TogglePlay => {
                let Some(audio) = &self.audio else { return Task::none() };
                if self.queue.current().is_none() {
                    if self.tracks.is_empty() {
                        return Task::none();
                    }
                    return self.update(Message::PlayFrom(0));
                }
                if self.playing { audio.pause() } else { audio.play() }
            }
            Message::Next => {
                if self.queue.advance(true).is_some() {
                    return self.play_current();
                }
                return self.maybe_refill();
            }
            Message::Previous => {
                if self.position_ms > 3000 {
                    if let Some(audio) = &self.audio {
                        audio.seek(0);
                    }
                } else if self.queue.back().is_some() {
                    return self.play_current();
                }
            }
            Message::SeekPreview(v) => self.seek_preview = Some(v),
            Message::SeekCommit => {
                if let (Some(v), Some(audio)) = (self.seek_preview.take(), &self.audio) {
                    audio.seek(v as u32);
                    self.set_position(v as u32);
                }
            }
            Message::SeekStep(delta) => {
                let duration = self.queue.current().map(|e| e.track.duration_ms as i64).unwrap_or(0);
                if let Some(audio) = &self.audio {
                    let target = (self.position_ms as i64 + delta).clamp(0, (duration - 1000).max(0));
                    audio.seek(target as u32);
                    self.set_position(target as u32);
                }
            }
            Message::VolumeStep(delta) => {
                let v = (self.volume as i32 + delta).clamp(0, 100);
                let _ = self.update(Message::Volume(v as f32));
                return self.update(Message::VolumeCommit);
            }
            Message::Volume(v) => {
                self.volume = v as u8;
                if let Some(audio) = &self.audio
                    && !self.speaking {
                        audio.set_volume(self.volume);
                    }
            }
            Message::VolumeCommit => {
                self.config.playback.volume = self.volume;
                let _ = self.config.save();
            }
            Message::ToggleShuffle => self.queue.toggle_shuffle(),
            Message::CycleRepeat => self.queue.repeat = self.queue.repeat.cycle(),
            Message::JumpTo(offset) => {
                self.queue.jump(offset);
                return self.play_current();
            }
            Message::RemoveFromQueue(offset) => self.queue.remove_up_next(offset),
            Message::ClearQueue => self.queue.clear_up_next(),
            Message::Image(url, Ok(bytes)) => {
                self.images.insert(url.clone(), image::Handle::from_bytes(bytes));
                // Playlist covers are always on screen in the sidebar, so only song covers expire.
                if !self.playlists.iter().any(|p| p.image_url.as_ref() == Some(&url)) {
                    self.image_order.push(url);
                }
                while self.image_order.len() > IMAGE_CACHE {
                    let old = self.image_order.remove(0);
                    self.images.remove(&old);
                }
                self.update_cover_fx(false);
            }
            Message::Image(_, Err(e)) => log::debug!("cover art: {e}"),

            Message::ToggleLyrics => {
                if self.page == Page::Lyrics {
                    // Back to where you were, without reloading it.
                    self.page = self.previous_page.clone();
                    return self.set_fullscreen(false);
                }
                return self.load_page(Page::Lyrics);
            }
            Message::TogglePlayer => {
                if self.page == Page::Player {
                    self.page = self.previous_page.clone();
                    return self.set_fullscreen(false);
                }
                return self.load_page(Page::Player);
            }
            Message::TogglePlayerLyrics => self.player_lyrics = !self.player_lyrics,

            Message::ThemeSlot(i) => self.theme_slot = i.min(5),
            Message::ThemeColor(i, hex) => {
                let key = view::THEME_SLOTS[i.min(5)].0;
                if let Some(c) = theme::parse_hex(&hex) {
                    self.set_theme_color(i, theme::to_hex(c));
                    self.refresh_theme();
                }
                self.theme_slot = i.min(5);
                self.hex_drafts.insert(key, hex);
            }
            Message::ThemeName(s) => self.theme_name_input = s,
            Message::SaveTheme => {
                let name = if self.theme_name_input.trim().is_empty() { "My theme".to_string() } else { self.theme_name_input.trim().to_string() };
                let colors = theme::resolve(&self.config.appearance);
                match theme::save_theme(&name, &colors) {
                    Ok(slug) => {
                        self.config.appearance.theme = slug;
                        self.config.appearance.colors = Default::default();
                        self.hex_drafts.clear();
                        self.refresh_theme_names();
                        self.refresh_theme();
                        self.notify(format!("Saved the theme \"{name}\". Click Save settings to keep using it."), false);
                    }
                    Err(e) => self.notify(format!("Couldn't save the theme: {e}"), true),
                }
            }
            Message::CopyTheme => {
                let name = if self.theme_name_input.trim().is_empty() { self.config.appearance.theme.clone() } else { self.theme_name_input.trim().to_string() };
                self.notify("Copied the theme. Paste it to a friend; they click Paste a theme in Haze.", false);
                return iced::clipboard::write(theme::theme_toml(&name, &theme::resolve(&self.config.appearance)));
            }
            Message::PasteTheme => return iced::clipboard::read().map(Message::ThemePasted),
            Message::ThemePasted(None) => self.notify("There's nothing to paste.", true),
            Message::ThemePasted(Some(text)) => self.import_theme_text(&text, "Pasted theme"),
            Message::ImportTheme => {
                return Task::perform(custom::pick_toml("Import a theme"), |r| match r {
                    Ok(path) => Message::ThemeFilePicked(path),
                    Err(e) => Message::PickFailed(e),
                });
            }
            Message::ThemeFilePicked(None) | Message::LayoutFilePicked(None) | Message::PluginFilePicked(None) => {}
            Message::ThemeFilePicked(Some(path)) => match std::fs::read_to_string(&path) {
                Ok(text) => {
                    let stem = path.file_stem().and_then(|s| s.to_str()).unwrap_or("Imported theme").to_string();
                    self.import_theme_text(&text, &stem);
                }
                Err(e) => self.notify(format!("Couldn't read that file: {e}"), true),
            },
            Message::DeleteTheme(name) => match theme::delete_theme(&name) {
                Ok(()) => {
                    if self.config.appearance.theme == name {
                        self.config.appearance.theme = "haze".into();
                    }
                    self.refresh_theme_names();
                    self.refresh_theme();
                }
                Err(e) => self.notify(e.to_string(), true),
            },
            Message::ThemeSurprise => {
                let hue = rand::random::<f32>() * 360.0;
                let (r, g, b) = style::hsl(hue, 0.65 + rand::random::<f32>() * 0.3, 0.6 + rand::random::<f32>() * 0.1);
                let dark = theme::rgb_to_hsl(self.colors.background).2 < 0.5;
                let colors = theme::palette_from(Color::from_rgb(r, g, b), dark);
                self.set_all_theme_colors(&colors);
            }
            Message::ThemeFromCover => match self.cover_accent {
                Some(accent) => {
                    let dark = theme::rgb_to_hsl(self.colors.background).2 < 0.5;
                    self.set_all_theme_colors(&theme::palette_from(accent, dark));
                }
                None => self.notify("Play a song with a colourful cover first.", false),
            },
            Message::ThemeReset => {
                self.config.appearance.colors = Default::default();
                self.hex_drafts.clear();
                self.refresh_theme();
            }
            Message::OpenDataFolder(name) => {
                if let Ok(dir) = crate::config::data_dir(name) {
                    custom::open_folder(&dir);
                }
            }
            Message::OpenPath(path) => custom::open_folder(&path),

            Message::ApplyLayout(name) => {
                if let Some(layout) = crate::layouts::built_in(&name) {
                    self.config.layout = layout;
                } else {
                    match crate::layouts::load(&name) {
                        Ok(file) => {
                            self.config.layout = file.layout;
                            if let Some(player) = file.player {
                                self.config.player = player;
                                self.update_player_cover();
                            }
                        }
                        Err(e) => self.notify(format!("Couldn't open that layout: {e}"), true),
                    }
                }
                self.show_side_panel = self.config.layout.show_side_panel;
            }
            Message::LayoutName(s) => self.layout_name_input = s,
            Message::LayoutWithPlayer(v) => self.layout_with_player = v,
            Message::SaveLayout => {
                let name = if self.layout_name_input.trim().is_empty() { "My layout".to_string() } else { self.layout_name_input.trim().to_string() };
                let mut layout = self.config.layout.clone();
                layout.show_side_panel = self.show_side_panel;
                let player = self.layout_with_player.then_some(&self.config.player);
                match crate::layouts::save(&name, &layout, player) {
                    Ok(_) => {
                        self.refresh_theme_names();
                        self.notify(format!("Saved the layout \"{name}\"."), false);
                    }
                    Err(e) => self.notify(format!("Couldn't save the layout: {e}"), true),
                }
            }
            Message::CopyLayout => {
                let file = crate::layouts::LayoutFile {
                    name: if self.layout_name_input.trim().is_empty() { "Shared layout".into() } else { self.layout_name_input.trim().into() },
                    layout: self.config.layout.clone(),
                    player: self.layout_with_player.then(|| self.config.player.clone()),
                };
                self.notify("Copied the layout. Whoever gets it clicks Paste a layout in Haze.", false);
                return iced::clipboard::write(toml::to_string_pretty(&file).unwrap_or_default());
            }
            Message::PasteLayout => return iced::clipboard::read().map(Message::LayoutPasted),
            Message::LayoutPasted(None) => self.notify("There's nothing to paste.", true),
            Message::LayoutPasted(Some(text)) => self.import_layout_text(&text, "Pasted layout"),
            Message::ImportLayout => {
                return Task::perform(custom::pick_toml("Import a layout"), |r| match r {
                    Ok(path) => Message::LayoutFilePicked(path),
                    Err(e) => Message::PickFailed(e),
                });
            }
            Message::LayoutFilePicked(Some(path)) => match std::fs::read_to_string(&path) {
                Ok(text) => {
                    let stem = path.file_stem().and_then(|s| s.to_str()).unwrap_or("Imported layout").to_string();
                    self.import_layout_text(&text, &stem);
                }
                Err(e) => self.notify(format!("Couldn't read that file: {e}"), true),
            },
            Message::DeleteLayout(name) => match crate::layouts::delete(&name) {
                Ok(()) => self.refresh_theme_names(),
                Err(e) => self.notify(e.to_string(), true),
            },

            Message::RecordKey(i) => self.recording_key = Some(i),
            Message::StopRecordingKey => self.recording_key = None,
            Message::ClearKey(i) => self.config.keys.set(i, String::new()),
            Message::ResetKeys => {
                self.config.keys = Default::default();
                self.recording_key = None;
            }
            Message::PluginInput(s) => self.plugin_input = s,
            Message::InstallPlugin => match crate::plugins::Source::parse(&self.plugin_input) {
                Ok(source) => return self.install_plugin(source),
                Err(e) => self.notify(e.to_string(), true),
            },
            Message::PickPlugin => {
                return Task::perform(custom::pick_zip(), |r| match r {
                    Ok(path) => Message::PluginFilePicked(path),
                    Err(e) => Message::PickFailed(e),
                });
            }
            Message::PluginFilePicked(Some(path)) => return self.install_plugin(crate::plugins::Source::Local(path)),
            Message::PluginInstalled(result) => {
                self.plugin_busy = false;
                match result {
                    Ok(plugin) => {
                        // Plugins that run commands wait for you to switch them on.
                        let on = !plugin.runs_commands();
                        if on && !self.config.plugins.enabled.contains(&plugin.id) {
                            self.config.plugins.enabled.push(plugin.id.clone());
                        }
                        self.plugin_input.clear();
                        self.reload_plugins();
                        let _ = self.config.save();
                        let what = if on { "It's on." } else { "It runs programs, so it's off until you switch it on." };
                        self.notify(format!("Installed {}. {what}", plugin.name()), false);
                    }
                    Err(e) => self.notify(format!("Couldn't install the plugin: {e}"), true),
                }
            }
            Message::TogglePlugin(id, on) => {
                self.config.plugins.enabled.retain(|p| *p != id);
                if on {
                    self.config.plugins.enabled.push(id);
                }
                self.reload_plugins();
                let _ = self.config.save();
            }
            Message::UninstallPlugin(id) => {
                match crate::plugins::uninstall(&id) {
                    Ok(()) => self.notify("Plugin removed.", false),
                    Err(e) => self.notify(format!("Couldn't remove it: {e}"), true),
                }
                self.reload_plugins();
                let _ = self.config.save();
            }
            Message::ReloadPlugins => self.reload_plugins(),
            Message::OpenSettingsTab(tab) => {
                self.settings_tab = tab;
                return self.load_page(Page::Settings);
            }
            Message::ToggleFullscreen => {
                let on = !self.fullscreen;
                return self.set_fullscreen(on);
            }
            Message::LyricsFound(id, result) => {
                if self.lyrics_for.as_deref() == Some(id.as_str()) {
                    self.lyrics_loading = false;
                    match result {
                        Ok(found) => self.lyrics = found,
                        Err(e) => log::warn!("lyrics: {e}"),
                    }
                }
            }
            Message::SeekTo(ms) => {
                if let Some(audio) = &self.audio {
                    audio.seek(ms);
                }
                self.set_position(ms);
            }
            Message::Tick => self.tick_player(),

            Message::DjRequestChanged(s) => self.dj_request = s,
            Message::DjStart => {
                if self.audio.is_none() {
                    self.notify("Log in to Spotify first", true);
                    return Task::none();
                }
                self.dj_on = true;
                if self.dj_busy {
                    return Task::none();
                }
                // A fresh request replaces whatever was queued, so the new vibe starts next.
                self.queue.clear_up_next();
                return self.request_set();
            }
            Message::DjStop => {
                self.dj_on = false;
                self.dj_opened = false;
            }
            Message::DjSet(result) => {
                self.dj_busy = false;
                match result {
                    Ok(set) => {
                        if !set.missed.is_empty() {
                            log::info!("DJ picks not found on Spotify: {:?}", set.missed);
                        }
                        let was_idle = self.queue.current().is_none() || !self.playing;
                        let first = !self.dj_opened;
                        self.dj_opened = true;
                        for (track, intro) in set.tracks {
                            self.queue.push(Entry { track, origin: Origin::Dj { intro } });
                        }
                        if !self.dj_on {
                            return Task::none();
                        }
                        let mut tasks = Vec::new();
                        if let Some(opener) = set.opener.filter(|_| first) {
                            self.dj_log.push(format!("{}: {}", self.config.dj.name, opener));
                            if self.config.dj.mode == DjMode::Voice {
                                tasks.push(self.speak(opener, self.playing));
                            }
                        }
                        if was_idle {
                            // Jump to the first DJ pick.
                            let current = self.queue.current_index();
                            let first_dj = self.queue.entries().iter().enumerate().position(|(i, e)| {
                                matches!(e.origin, Origin::Dj { .. }) && current.is_none_or(|c| i > c)
                            });
                            if let Some(index) = first_dj {
                                let offset = index - current.map(|c| c + 1).unwrap_or(0);
                                self.queue.jump(offset);
                                tasks.push(self.play_current());
                            }
                        }
                        return Task::batch(tasks);
                    }
                    Err(e) => {
                        self.dj_log.push(format!("⚠ {e}"));
                        self.notify(e, true);
                    }
                }
            }
            Message::SpeechDone(result) => {
                self.speaking = false;
                if let Some(audio) = &self.audio {
                    audio.set_volume(self.volume);
                    if std::mem::take(&mut self.resume_after_speech) {
                        audio.play();
                    }
                }
                match result {
                    // Said once; after that the DJ just talks on screen.
                    Err(e) if e == dj::tts::NO_SYSTEM_VOICE || e == dj::tts::NO_PIPER => {
                        self.no_system_voice = true;
                        self.notify(e, false);
                    }
                    Err(e) => self.notify(format!("DJ voice: {e}"), true),
                    Ok(()) => {}
                }
            }

            Message::Edit(edit) => {
                let picked_piper = matches!(edit, Edit::TtsEngine(crate::config::TtsEngine::Piper));
                self.apply_edit(edit);
                // Fetch the default voice now, so the first intro isn't held up by the download.
                if picked_piper && self.config.dj.tts.voice.trim().is_empty() && !self.piper_voice_ready {
                    self.notify("Downloading a Piper voice (about 60 MB)…", false);
                    return Task::perform(
                        async { dj::tts::download_piper_voice().await.map(|_| ()).map_err(err) },
                        Message::PiperVoiceReady,
                    );
                }
                // Picks up a change of lyrics provider (a no-op when the lyrics are current).
                if self.page == Page::Lyrics {
                    return self.fetch_lyrics();
                }
            }
            Message::PickIcon => {
                return Task::perform(custom::pick_image("Choose an app icon"), |r| match r {
                    Ok(path) => Message::IconPicked(path),
                    Err(e) => Message::PickFailed(e),
                });
            }
            Message::IconPicked(None) | Message::CoverPicked(_, None) | Message::FontPicked(None) => {}
            Message::IconPicked(Some(path)) => match custom::import_image(&path, "icons", "icon", 512) {
                Ok(saved) => {
                    custom::remove_imported(&self.config.appearance.app_icon, "icons");
                    self.config.appearance.app_icon = saved.display().to_string();
                    self.save_quietly();
                    let synced = self.sync_menu_entry();
                    self.notify("App icon updated", false);
                    return Task::batch([self.apply_icon(), synced]);
                }
                Err(e) => self.notify(format!("Couldn't use that image: {e:#}"), true),
            },
            Message::SetIcon(name) => {
                custom::remove_imported(&self.config.appearance.app_icon, "icons");
                self.config.appearance.app_icon = if name == "haze" { String::new() } else { name.to_string() };
                self.save_quietly();
                let synced = self.sync_menu_entry();
                return Task::batch([self.apply_icon(), synced]);
            }
            Message::AddDesktopShortcut => return sync_desktop_icon(self.config.appearance.app_icon.clone(), true),
            Message::SyncDockIcon => desktop_icon::set_dock_icon(&self.config.appearance.app_icon),
            Message::DesktopIconSynced(asked, result) => match result {
                Ok(desktop_icon::Outcome::Created) => self.notify("Haze is on your desktop now", false),
                Ok(_) if asked => self.notify("The Haze shortcut on your desktop has your icon", false),
                Ok(_) => {}
                Err(e) if asked => self.notify(format!("Couldn't make the desktop shortcut: {e}"), true),
                Err(e) => log::warn!("desktop icon: {e}"),
            },
            Message::PickCover(key) => {
                return Task::perform(
                    async move { (key, custom::pick_image("Choose a cover").await) },
                    |(key, r)| match r {
                        Ok(path) => Message::CoverPicked(key, path),
                        Err(e) => Message::PickFailed(e),
                    },
                );
            }
            Message::CoverPicked(key, Some(path)) => match custom::import_image(&path, "covers", &key, 640) {
                Ok(saved) => {
                    if let Some(old) = self.config.covers.insert(key, saved.display().to_string()) {
                        custom::remove_imported(&old, "covers");
                    }
                    self.save_quietly();
                }
                Err(e) => self.notify(format!("Couldn't use that image: {e:#}"), true),
            },
            Message::ResetCover(key) => {
                if let Some(old) = self.config.covers.remove(&key) {
                    custom::remove_imported(&old, "covers");
                    self.save_quietly();
                }
            }
            Message::PickFont => {
                return Task::perform(custom::pick_font(), |r| match r {
                    Ok(path) => Message::FontPicked(path),
                    Err(e) => Message::PickFailed(e),
                });
            }
            Message::PickFailed(e) => self.notify(e, true),
            Message::PickVoice => {
                return Task::perform(custom::pick_voice(), |r| match r {
                    Ok(path) => Message::VoicePicked(path),
                    Err(e) => Message::PickFailed(e),
                });
            }
            Message::VoicePicked(None) => {}
            Message::VoicePicked(Some(path)) => {
                self.config.dj.tts.voice = path.display().to_string();
                if !path.with_extension("onnx.json").is_file() {
                    self.notify("Piper also needs the matching .onnx.json file next to that voice.", true);
                }
            }
            Message::PiperVoiceReady(Ok(())) => {
                self.piper_voice_ready = true;
                self.notify("Piper voice ready. Click Save settings to keep it.", false);
            }
            Message::PiperVoiceReady(Err(e)) => self.notify(format!("Couldn't download the Piper voice: {e}"), true),
            Message::FileDropped(path) => return self.file_dropped(path),
            Message::FontPicked(Some(path)) => {
                let added = std::fs::read(&path).map_err(anyhow::Error::from).and_then(|bytes| {
                    let family = custom::font_family(&bytes).ok_or_else(|| anyhow::anyhow!("not a font file"))?;
                    let dir = crate::config::data_dir("fonts")?;
                    let name = path.file_name().ok_or_else(|| anyhow::anyhow!("no file name"))?;
                    if path.parent() != Some(dir.as_path()) {
                        std::fs::copy(&path, dir.join(name))?;
                    }
                    Ok((family, bytes))
                });
                match added {
                    Ok((family, bytes)) => {
                        if !self.font_families.contains(&family) {
                            self.font_families.push(family.clone());
                        }
                        self.notify(format!("Added {family}. Pick it as the app or lyrics font below."), false);
                        return iced::font::load(bytes).map(Message::FontLoaded);
                    }
                    Err(e) => self.notify(format!("Couldn't add that font: {e:#}"), true),
                }
            }
            Message::FontLoaded(result) => {
                if let Err(e) = result {
                    log::warn!("font: {e:?}");
                }
            }
            Message::OpenConfigFolder => {
                if let Some(dir) = crate::config::config_path().ok().and_then(|p| p.parent().map(PathBuf::from)) {
                    for folder in ["themes", "fonts"] {
                        let _ = crate::config::data_dir(folder);
                    }
                    custom::open_folder(&dir);
                }
            }
            Message::SaveSettings => match self.config.save() {
                Ok(()) => self.notify("Settings saved", false),
                Err(e) => self.notify(format!("Couldn't save settings: {e:#}"), true),
            },
            Message::ToggleSidePanel => self.show_side_panel = !self.show_side_panel,
            Message::DismissNotice => self.notice = None,
            Message::CheckForUpdates(asked) => {
                return Task::perform(async { update::check().await.map_err(err) }, move |r| Message::UpdateChecked(asked, r));
            }
            Message::UpdateChecked(asked, result) => match result {
                Ok(Some(release)) => self.update = Some(Update { release, status: UpdateStatus::Available }),
                Ok(None) if asked => self.notify(format!("Haze {} is up to date", env!("CARGO_PKG_VERSION")), false),
                Ok(None) => {}
                Err(e) if asked => self.notify(format!("Couldn't check for updates: {e}"), true),
                Err(e) => log::info!("update check: {e}"),
            },
            Message::InstallUpdate => {
                if let Some(u) = &mut self.update {
                    u.status = UpdateStatus::Installing;
                    let release = u.release.clone();
                    return Task::perform(async move { update::install(release).await.map_err(err) }, Message::UpdateInstalled);
                }
            }
            Message::UpdateInstalled(result) => {
                if let Some(u) = &mut self.update {
                    u.status = match result {
                        Ok(program) => UpdateStatus::Installed(program),
                        Err(e) => UpdateStatus::Failed(e),
                    };
                }
            }
            Message::RestartForUpdate => {
                if let Some(Update { status: UpdateStatus::Installed(program), .. }) = &self.update {
                    let _ = self.config.save();
                    update::restart(program);
                }
            }
            Message::DismissUpdate => self.update = None,
            Message::SettingsTab(tab) => {
                self.settings_tab = tab;
                self.settings_highlight = None;
                self.settings_query.clear();
            }
            Message::SettingsQuery(q) => self.settings_query = q,
            Message::SettingsJump(tab, label, place) => {
                self.settings_tab = tab;
                self.settings_query.clear();
                self.settings_highlight = Some(label);
                // Roughly where the row sits on its tab; close enough to land it on screen.
                return iced::widget::operation::snap_to(
                    "settings",
                    iced::widget::scrollable::RelativeOffset { x: 0.0, y: (place - 0.05).clamp(0.0, 1.0) },
                );
            }
            Message::Key(event) => {
                if let Some(i) = self.recording_key {
                    if let keyboard::Event::KeyPressed { key: keyboard::Key::Named(keyboard::key::Named::Escape), .. } = &event {
                        self.recording_key = None;
                    } else if let Some(chord) = keys::chord(&event) {
                        self.recording_key = None;
                        // One action per shortcut: take it off whatever had it before.
                        for j in 0..crate::config::Keybindings::ACTIONS.len() {
                            if j != i && self.config.keys.get(j) == chord {
                                self.config.keys.set(j, String::new());
                                self.notify(
                                    format!("{} was taken from \"{}\".", keys::pretty(&chord), crate::config::Keybindings::ACTIONS[j]),
                                    false,
                                );
                            }
                        }
                        self.config.keys.set(i, chord);
                    }
                    return Task::none();
                }
                if self.page == Page::Player
                    && !self.fullscreen
                    && let keyboard::Event::KeyPressed { key: keyboard::Key::Named(keyboard::key::Named::Escape), .. } = &event
                {
                    return self.update(Message::TogglePlayer);
                }
                if self.fullscreen
                    && let keyboard::Event::KeyPressed { key: keyboard::Key::Named(keyboard::key::Named::Escape), .. } =
                        &event
                {
                    return self.set_fullscreen(false);
                }
                if let Some(msg) = keys::action(&self.config.keys, &event) {
                    return self.update(msg);
                }
            }
        }
        Task::none()
    }

    fn on_player(&mut self, update: PlayerUpdate) -> Task<Message> {
        let current_uri = self.queue.current().map(|e| e.track.uri.clone());
        let is_current = |uri: &str| current_uri.as_deref() == Some(uri);
        match update {
            PlayerUpdate::Playing { uri, position_ms } if is_current(&uri) => {
                self.unavailable_in_a_row = 0;
                let was_playing = self.playing;
                self.playing = true;
                self.set_position(position_ms);
                if self.hooked_track.as_deref() != Some(uri.as_str()) {
                    self.hooked_track = Some(uri);
                    self.hook("track", &[]);
                } else if !was_playing {
                    self.hook("play", &[]);
                }
            }
            PlayerUpdate::Paused { uri, position_ms } if is_current(&uri) => {
                let was_playing = self.playing;
                self.playing = false;
                self.set_position(position_ms);
                if was_playing {
                    self.hook("pause", &[]);
                }
            }
            PlayerUpdate::Position { uri, position_ms } if is_current(&uri) => {
                self.set_position(position_ms);
                // Preload the next track near the end for gapless playback.
                let duration = self.queue.current().map(|e| e.track.duration_ms).unwrap_or(0);
                if duration > 0 && duration.saturating_sub(position_ms) < 20_000
                    && let (Some(next), Some(audio)) = (self.queue.up_next().first(), &self.audio)
                        && self.preloaded.as_deref() != Some(&next.track.uri) {
                            audio.preload(&next.track.uri);
                            self.preloaded = Some(next.track.uri.clone());
                        }
            }
            PlayerUpdate::EndOfTrack { uri } if is_current(&uri) => {
                if self.queue.advance(false).is_some() {
                    return self.play_current();
                }
                self.playing = false;
                return self.maybe_refill();
            }
            PlayerUpdate::Unavailable { uri } if is_current(&uri) => {
                self.unavailable_in_a_row += 1;
                let why = crate::player::take_last_problem().map(|p| format!(" Spotify said: {p}")).unwrap_or_default();
                if self.unavailable_in_a_row >= 3 {
                    // Something is wrong with playback as a whole; don't run through the whole queue.
                    self.unavailable_in_a_row = 0;
                    self.playing = false;
                    self.notify(format!("Spotify wouldn't play the last few songs, so playback stopped.{why}"), true);
                    return Task::none();
                }
                self.notify(format!("That song isn't available, so it was skipped.{why}"), true);
                if self.queue.advance(true).is_some() {
                    return self.play_current();
                }
            }
            PlayerUpdate::Stopped => self.playing = false,
            _ => {}
        }
        Task::none()
    }

    fn apply_edit(&mut self, edit: Edit) {
        use Edit::*;
        let recolour_cover = matches!(edit, Theme(_) | AccentFromCover(_) | GlowStrength(_) | LyricsBackgroundStrength(_));
        let a = &mut self.config.appearance;
        let dj = &mut self.config.dj;
        let ly = &mut self.config.lyrics;
        let font_name = |s: String| match s.as_str() {
            DEFAULT_FONT => String::new(),
            SYSTEM_FONT => "system".to_string(),
            _ => s,
        };
        match edit {
            Theme(t) => a.theme = t,
            Accent(c) => a.colors.accent = c,
            FontSize(v) => a.font_size = v,
            Radius(v) => a.corner_radius = v,
            Compact(v) => a.compact = v,
            AlbumArt(v) => a.show_album_art = v,
            AccentFromCover(v) => a.accent_from_cover = v,
            AmbientBackground(v) => a.ambient_background = v,
            PanelOpacity(v) => a.panel_opacity = v,
            GlowStrength(v) => a.glow_strength = v,
            PanelEdges(v) => a.panel_edges = v,
            AppFont(s) => a.font_family = font_name(s),
            LyricsFont(s) => ly.font_family = font_name(s),
            WordHighlight(v) => ly.word_highlight = v,
            BlurredBackground(v) => ly.blurred_background = v,
            LyricsAlign(v) => ly.align = v,
            LyricsProvider(p) => {
                ly.sources = p.sources();
                // Look the song up again with the new provider.
                self.lyrics_for = None;
            }
            LyricsSize(v) => ly.font_size = v,
            LyricsOffset(v) => ly.offset_ms = v as i32,
            LinesBefore(v) => ly.lines_before = v as usize,
            LyricsBackgroundStrength(v) => ly.background_strength = v,
            OtherLines(v) => ly.other_lines = v,
            Provider(p) if p != dj.provider => {
                // A model or URL typed for the old provider would only make the new one fail.
                dj.provider = p;
                dj.model.clear();
                dj.base_url.clear();
                dj.api_key_env.clear();
            }
            Provider(_) => {}
            Model(s) => dj.model = s,
            BaseUrl(s) => dj.base_url = s,
            ApiKey(s) => dj.api_key = s,
            ApiKeyEnv(s) => dj.api_key_env = s,
            Mode(m) => dj.mode = m,
            DjName(s) => dj.name = s,
            Persona(s) => dj.persona = s,
            Language(s) => dj.language = s,
            BatchSize(v) => dj.batch_size = v as usize,
            RefillAt(v) => dj.refill_at = v as usize,
            TalkEvery(v) => dj.talk_every = v as usize,
            MaxWords(v) => dj.max_words = v as usize,
            Discovery(v) => dj.discovery = v as u8,
            Explicit(v) => dj.allow_explicit = v,
            // Try the system voice again, in case a speech program was installed since.
            TtsEngine(e) => {
                dj.tts.engine = e;
                self.no_system_voice = false;
            }
            Voice(s) => dj.tts.voice = s,
            PiperPath(s) => dj.tts.piper_path = s,
            TtsModel(s) => dj.tts.model = s,
            DuckTo(v) => dj.tts.duck_to = v as u8,
            CheckUpdates(v) => self.config.updates.check = v,
            PlayerStyle(p) => {
                self.config.player = *p;
                self.update_player_cover();
            }
            LayoutStyle(l) => {
                self.show_side_panel = l.show_side_panel;
                self.config.layout = *l;
            }
        }
        if recolour_cover {
            self.update_cover_fx(true);
        }
        self.refresh_theme();
    }

    /// `HAZE_DEMO=1` fills the UI with sample data (no Spotify login) for previewing themes and layouts.
    fn load_demo(&mut self) {
        let t = |name: &str, artist: &str, album: &str, ms: u32| Track {
            id: name.into(),
            uri: format!("spotify:track:{name}"),
            name: name.into(),
            artists: vec![artist.into()],
            album: album.into(),
            duration_ms: ms,
            explicit: false,
            image_url: None,
        };
        self.login = Login::LoggedIn;
        self.setup = None;
        self.user_name = "Haz".into();
        self.playlists = ["Late Night Drive", "Gym", "Focus", "Indie Finds"]
            .iter()
            .map(|n| Playlist {
                id: n.to_string(),
                name: n.to_string(),
                owner: "Haz".into(),
                track_count: 42,
                image_url: None,
            })
            .collect();
        self.tracks = vec![
            t("Midnight City", "M83", "Hurry Up, We're Dreaming", 243_000),
            t("Electric Feel", "MGMT", "Oracular Spectacular", 229_000),
            t("Breezeblocks", "alt-J", "An Awesome Wave", 227_000),
            t("Redbone", "Childish Gambino", "Awaken, My Love!", 327_000),
            t("Do I Wanna Know?", "Arctic Monkeys", "AM", 272_000),
        ];
        // The built-in icon stands in for cover art, so the lyrics background and cover accent show.
        // HAZE_DEMO_COVER=some.jpg tries the player with real cover art.
        let cover = std::env::var("HAZE_DEMO_COVER").ok().and_then(|p| std::fs::read(p).ok()).unwrap_or_else(|| custom::BUILTIN_ICON.to_vec());
        self.images.insert("demo:cover".into(), image::Handle::from_bytes(cover));
        self.demo = true;
        self.tracks[0].image_url = Some("demo:cover".into());
        let tracks = self.tracks.clone();
        self.queue.play_list(&tracks, 0);
        for (i, e) in tracks.iter().enumerate().skip(1).take(2) {
            self.queue.push(Entry { track: e.clone(), origin: Origin::Dj { intro: Some(format!("intro {i}")) } });
        }
        if let Ok(target) = std::env::var("HAZE_BENCH") {
            if target == "tracks" {
                // A long playlist with covers, like a big Liked Songs.
                let base = self.tracks.clone();
                self.tracks = (0..800).map(|i| Track { image_url: Some("demo:cover".into()), ..base[i % base.len()].clone() }).collect();
            }
            self.bench = Some((if target == "tracks" { "tracks" } else { "settings" }, Vec::new()));
        }
        self.page = match std::env::var("HAZE_DEMO").as_deref() {
            Ok("settings") => Page::Settings,
            Ok("settings-look") => {
                self.settings_tab = SettingsTab::Look;
                Page::Settings
            }
            Ok("tracks") => Page::Liked,
            Ok("lyrics") => Page::Lyrics,
            Ok("player") => Page::Player,
            Ok(tab) if tab.starts_with("settings-") => {
                self.settings_tab = match tab {
                    "settings-player" => SettingsTab::Player,
                    "settings-themes" => SettingsTab::Themes,
                    "settings-layout" => SettingsTab::Layout,
                    "settings-plugins" => SettingsTab::Plugins,
                    "settings-keys" => SettingsTab::Keys,
                    _ => SettingsTab::Dj,
                };
                if let Ok(q) = std::env::var("HAZE_DEMO_SEARCH") {
                    self.settings_query = q;
                }
                Page::Settings
            }
            _ => Page::Dj,
        };
        let lines = [
            "City lights are humming low",
            "Every window holds a glow",
            "We keep driving, we don't know",
            "Where the night is gonna go",
            "Turn it up and let it ride",
            "Static singing on the side",
            "Hold the moment, hold it tight",
            "We were made for one more night",
        ];
        let lrc: String = lines
            .iter()
            .enumerate()
            .map(|(i, l)| {
                let ms = 70_000 + i as u32 * 4_200;
                format!("[{:02}:{:05.2}]{l}\n", ms / 60_000, (ms % 60_000) as f32 / 1000.0)
            })
            .collect();
        self.lyrics = lyrics::parse_lrc(&tracks[0], &lrc, "the demo");
        self.lyrics_for = Some(tracks[0].id.clone());
        self.set_position(81_000);
        self.update_cover_fx(true);
        self.playing = true;
        self.dj_on = true;
        self.dj_log = vec![
            format!("{}: Evening, Haz. Let's ease into the night with some synth-soaked classics.", self.config.dj.name),
            format!("{}: That was M83, recorded in LA but dreaming of Paris. Up next, MGMT.", self.config.dj.name),
        ];
    }

    pub fn has_audio(&self) -> bool {
        self.audio.is_some()
    }
}

fn icon_handle(app_icon: &str) -> image::Handle {
    match custom::builtin_icon(app_icon) {
        Some(bytes) => image::Handle::from_bytes(bytes),
        None if std::path::Path::new(app_icon.trim()).exists() => image::Handle::from_path(app_icon.trim()),
        None => image::Handle::from_bytes(custom::BUILTIN_ICON),
    }
}

fn player_events() -> impl iced::futures::Stream<Item = Message> {
    iced::stream::channel(64, async |mut out: iced::futures::channel::mpsc::Sender<Message>| {
        use iced::futures::SinkExt;
        let Some(mut rx) = PLAYER_RX.lock().expect("player channel").take() else {
            return;
        };
        while let Some(update) = rx.recv().await {
            if out.send(Message::Player(update)).await.is_err() {
                break;
            }
        }
        // Keep the subscription alive without busy-looping if the channel ever closes.
        loop {
            tokio::time::sleep(Duration::from_secs(3600)).await;
        }
    })
}
