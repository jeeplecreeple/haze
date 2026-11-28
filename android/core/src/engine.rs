//! The Spotify session and librespot player behind the JNI calls.

use std::collections::VecDeque;
use std::path::PathBuf;
use std::sync::{Arc, Condvar, Mutex, MutexGuard};
use std::time::Duration;

use anyhow::{Result, anyhow};
use librespot_core::authentication::Credentials;
use librespot_core::cache::Cache;
use librespot_core::config::SessionConfig;
use librespot_core::session::Session;
use librespot_core::{SpotifyId, SpotifyUri};
use librespot_playback::config::{Bitrate, PlayerConfig};
use librespot_playback::mixer::NoOpVolume;
use librespot_playback::player::{Player, PlayerEvent};
use serde_json::json;
use tokio::runtime::Runtime;

use crate::audio::{CAPACITY_SAMPLES, Pcm, PcmSink};

/// The client ID the app logs in with (Spotify's desktop app's, which librespot also uses): it
/// is the one Spotify streams audio to, and its redirect address is a local one an app can catch.
pub const CLIENT_ID: &str = "65b708073fc0480ea92a077233ca87bd";

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct Options {
    /// 96, 160 or 320 kbit/s.
    pub bitrate: u32,
    pub normalise: bool,
    pub gapless: bool,
}

impl Default for Options {
    fn default() -> Self {
        Self { bitrate: 320, normalise: false, gapless: true }
    }
}

struct Live {
    session: Session,
    player: Arc<Player>,
}

/// Player events as JSON, waiting for the app to pick them up.
pub struct Events {
    queue: Mutex<VecDeque<String>>,
    ready: Condvar,
}

impl Events {
    fn new() -> Self {
        Self { queue: Mutex::new(VecDeque::new()), ready: Condvar::new() }
    }

    pub fn push(&self, event: String) {
        let mut q = self.queue.lock().unwrap_or_else(|e| e.into_inner());
        // Nobody is listening if this many pile up; keep the newest.
        if q.len() >= 512 {
            q.pop_front();
        }
        q.push_back(event);
        self.ready.notify_all();
    }

    pub fn next(&self, timeout: Duration) -> Option<String> {
        let mut q = self.queue.lock().unwrap_or_else(|e| e.into_inner());
        if q.is_empty() {
            q = self.ready.wait_timeout(q, timeout).unwrap_or_else(|e| e.into_inner()).0;
        }
        q.pop_front()
    }
}

pub struct Engine {
    rt: Runtime,
    dir: PathBuf,
    pub pcm: Arc<Pcm>,
    pub events: Arc<Events>,
    live: Mutex<Option<Live>>,
    options: Mutex<Options>,
}

fn lock<T>(m: &Mutex<T>) -> MutexGuard<'_, T> {
    m.lock().unwrap_or_else(|e| e.into_inner())
}

impl Engine {
    pub fn new(dir: PathBuf) -> Result<Self> {
        let rt = tokio::runtime::Builder::new_multi_thread()
            .worker_threads(2)
            .thread_name("haze-core")
            .enable_all()
            .build()?;
        std::fs::create_dir_all(dir.join("tmp")).ok();
        Ok(Self {
            rt,
            dir,
            pcm: Arc::new(Pcm::new(CAPACITY_SAMPLES)),
            events: Arc::new(Events::new()),
            live: Mutex::new(None),
            options: Mutex::new(Options::default()),
        })
    }

    fn cache(&self) -> Result<Cache> {
        Cache::new(Some(self.dir.join("session")), None, None, None).map_err(|e| anyhow!("login cache: {e}"))
    }

    fn credentials_path(&self) -> PathBuf {
        self.dir.join("session").join("credentials.json")
    }

    pub fn has_saved_login(&self) -> bool {
        self.credentials_path().exists()
    }

    /// Connects with a fresh access token, or with the saved login when `token` is `None`.
    /// Returns the account's username.
    pub fn connect(&self, token: Option<&str>) -> Result<String> {
        let cache = self.cache()?;
        let credentials = match token {
            Some(token) => Credentials::with_access_token(token),
            None => cache.credentials().ok_or_else(|| anyhow!("not logged in"))?,
        };
        let config = SessionConfig {
            client_id: CLIENT_ID.to_string(),
            // The system's temp folder isn't writable by apps.
            tmp_dir: self.dir.join("tmp"),
            ..SessionConfig::default()
        };
        let _rt = self.rt.enter();
        let session = Session::new(config, Some(cache));
        self.rt.block_on(session.connect(credentials, true)).map_err(|e| {
            anyhow!("couldn't connect to Spotify for playback (Premium is needed): {e}")
        })?;
        let username = session.username();
        let mut live = lock(&self.live);
        match live.as_mut() {
            Some(current) => {
                current.player.set_session(session.clone());
                let old = std::mem::replace(&mut current.session, session);
                old.shutdown();
            }
            None => {
                let player = self.new_player(&session);
                *live = Some(Live { session, player });
            }
        }
        Ok(username)
    }

    /// Logs out: stops playback and forgets the saved login.
    pub fn forget_login(&self) {
        if let Some(live) = lock(&self.live).take() {
            live.player.stop();
            live.session.shutdown();
        }
        self.pcm.flush();
        let _ = std::fs::remove_file(self.credentials_path());
    }

    fn new_player(&self, session: &Session) -> Arc<Player> {
        let options = *lock(&self.options);
        let config = PlayerConfig {
            bitrate: match options.bitrate {
                0..=96 => Bitrate::Bitrate96,
                97..=160 => Bitrate::Bitrate160,
                _ => Bitrate::Bitrate320,
            },
            gapless: options.gapless,
            normalisation: options.normalise,
            position_update_interval: Some(Duration::from_millis(500)),
            ..PlayerConfig::default()
        };
        let _rt = self.rt.enter();
        let pcm = self.pcm.clone();
        let player = Player::new(config, session.clone(), Box::new(NoOpVolume), move || Box::new(PcmSink(pcm)));
        let mut channel = player.get_player_event_channel();
        let events = self.events.clone();
        let pcm = self.pcm.clone();
        self.rt.spawn(async move {
            while let Some(event) = channel.recv().await {
                if let Some(json) = event_json(event, pcm.buffered_ms()) {
                    events.push(json);
                }
            }
        });
        player
    }

    /// Changes sound quality settings; the player is rebuilt when they differ.
    pub fn configure(&self, options: Options) {
        let changed = {
            let mut current = lock(&self.options);
            let changed = *current != options;
            *current = options;
            changed
        };
        if !changed {
            return;
        }
        let mut live = lock(&self.live);
        if let Some(current) = live.as_mut() {
            current.player.stop();
            self.pcm.flush();
            current.player = self.new_player(&current.session);
        }
    }

    /// The session, reconnected first if Spotify dropped it (sleep, a network change...).
    fn session(&self) -> Result<Session> {
        let dropped = match lock(&self.live).as_ref() {
            None => return Err(anyhow!("not connected to Spotify")),
            Some(live) => live.session.is_invalid(),
        };
        if dropped {
            log::info!("Spotify session dropped; reconnecting");
            self.connect(None)?;
        }
        lock(&self.live).as_ref().map(|l| l.session.clone()).ok_or_else(|| anyhow!("not connected to Spotify"))
    }

    fn player(&self) -> Result<Arc<Player>> {
        self.session()?;
        lock(&self.live).as_ref().map(|l| l.player.clone()).ok_or_else(|| anyhow!("not connected to Spotify"))
    }

    pub fn load(&self, uri: &str, play: bool, position_ms: u32) -> Result<()> {
        let uri = SpotifyUri::from_uri(uri).map_err(|e| anyhow!("bad song link {uri}: {e}"))?;
        let player = self.player()?;
        player.load(uri, play, position_ms);
        // After the command, so a decoder waiting for room lets go of the old song's samples.
        self.pcm.flush();
        crate::viz::clear();
        Ok(())
    }

    pub fn preload(&self, uri: &str) {
        if let (Ok(uri), Ok(player)) = (SpotifyUri::from_uri(uri), self.player()) {
            player.preload(uri);
        }
    }

    pub fn play(&self) -> Result<()> {
        self.player()?.play();
        Ok(())
    }

    pub fn pause(&self) {
        if let Some(live) = lock(&self.live).as_ref() {
            live.player.pause();
        }
    }

    pub fn seek(&self, position_ms: u32) {
        if let Some(live) = lock(&self.live).as_ref() {
            live.player.seek(position_ms);
        }
        self.pcm.flush();
    }

    pub fn stop(&self) {
        if let Some(live) = lock(&self.live).as_ref() {
            live.player.stop();
        }
        self.pcm.flush();
        crate::viz::clear();
    }

    /// A Web API access token from the playback login (login5, what Spotify's own apps use).
    pub fn web_token(&self) -> Result<(String, u64)> {
        let session = self.session()?;
        let _rt = self.rt.enter();
        let token = self
            .rt
            .block_on(session.login5().auth_token())
            .map_err(|e| anyhow!("Spotify token: {e}"))?;
        Ok((token.access_token, token.expires_in.as_secs()))
    }

    pub fn playlist_uris(&self, playlist_id: &str) -> Result<Vec<String>> {
        let session = self.session()?;
        self.rt.block_on(crate::lists::playlist_uris(&session, playlist_id))
    }

    pub fn tracks(&self, uris: &[String]) -> Result<Vec<crate::lists::Track>> {
        let session = self.session()?;
        let mut all = Vec::with_capacity(uris.len());
        for chunk in uris.chunks(crate::lists::CHUNK) {
            all.extend(self.rt.block_on(crate::lists::tracks(&session, chunk))?);
        }
        Ok(all)
    }

    /// Spotify's own (time-synced) lyrics for a song, as its raw JSON.
    pub fn lyrics(&self, track_id: &str) -> Result<String> {
        let id = SpotifyId::from_base62(track_id).map_err(|e| anyhow!("bad song id: {e}"))?;
        let session = self.session()?;
        let bytes = self
            .rt
            .block_on(session.spclient().get_lyrics(&id))
            .map_err(|e| anyhow!("Spotify lyrics: {e}"))?;
        Ok(String::from_utf8_lossy(&bytes).into_owned())
    }
}

fn event_json(event: PlayerEvent, buffered_ms: u32) -> Option<String> {
    let (kind, uri, position) = match event {
        PlayerEvent::Loading { track_id, position_ms, .. } => ("loading", track_id, Some(position_ms)),
        PlayerEvent::Playing { track_id, position_ms, .. } => ("playing", track_id, Some(position_ms)),
        PlayerEvent::Paused { track_id, position_ms, .. } => ("paused", track_id, Some(position_ms)),
        PlayerEvent::PositionChanged { track_id, position_ms, .. }
        | PlayerEvent::PositionCorrection { track_id, position_ms, .. }
        | PlayerEvent::Seeked { track_id, position_ms, .. } => ("position", track_id, Some(position_ms)),
        PlayerEvent::TimeToPreloadNextTrack { track_id, .. } => ("preload", track_id, None),
        PlayerEvent::EndOfTrack { track_id, .. } => ("end", track_id, None),
        PlayerEvent::Unavailable { track_id, .. } => ("unavailable", track_id, None),
        PlayerEvent::Stopped { track_id, .. } => ("stopped", track_id, None),
        _ => return None,
    };
    let uri = uri.to_uri().ok()?;
    let mut value = json!({ "type": kind, "uri": uri, "buf": buffered_ms });
    if let Some(position) = position {
        value["pos"] = json!(position);
    }
    if kind == "unavailable"
        && let Some(problem) = crate::take_last_problem()
    {
        value["why"] = json!(problem);
    }
    Some(value.to_string())
}
