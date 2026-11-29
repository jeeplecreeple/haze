//! Haze for Android's playback engine: librespot (as in the desktop app) behind a small JNI
//! interface. The Kotlin side is `haze.core.Native`.

pub mod audio;
pub mod engine;
mod jni_api;
pub mod lists;
pub mod viz;

use std::sync::{Mutex, OnceLock};

use engine::Engine;

static ENGINE: OnceLock<Engine> = OnceLock::new();
static LAST_PROBLEM: Mutex<Option<String>> = Mutex::new(None);

/// Sets up logging and the engine. Safe to call more than once; later calls do nothing.
pub fn init(cache_dir: &str) -> anyhow::Result<&'static Engine> {
    if let Some(engine) = ENGINE.get() {
        return Ok(engine);
    }
    init_logging();
    let engine = Engine::new(std::path::PathBuf::from(cache_dir))?;
    Ok(ENGINE.get_or_init(|| engine))
}

pub fn engine() -> Option<&'static Engine> {
    ENGINE.get()
}

/// librespot's most recent warning, cleared by reading it: why a song wouldn't play.
pub fn take_last_problem() -> Option<String> {
    LAST_PROBLEM.lock().ok()?.take()
}

/// Passes log lines on (to logcat on Android) and remembers librespot's latest warning.
struct ProblemLogger {
    #[cfg(target_os = "android")]
    inner: android_logger::AndroidLogger,
}

impl log::Log for ProblemLogger {
    fn enabled(&self, metadata: &log::Metadata) -> bool {
        metadata.level() <= log::Level::Info
    }

    fn log(&self, record: &log::Record) {
        if record.level() <= log::Level::Warn
            && record.target().starts_with("librespot")
            && let Ok(mut last) = LAST_PROBLEM.lock()
        {
            *last = Some(short_problem(&record.args().to_string()));
        }
        #[cfg(target_os = "android")]
        log::Log::log(&self.inner, record);
    }

    fn flush(&self) {}
}

/// The useful end of a librespot warning: "Skipping to next track, unable to load track
/// <SpotifyUri(..)>: <reason>" becomes just the reason, so it fits on the phone's screen.
fn short_problem(message: &str) -> String {
    match message.split_once("unable to load track <") {
        Some((_, rest)) => rest.split_once(">: ").map_or(rest, |(_, why)| why).to_string(),
        None => message.to_string(),
    }
}

fn init_logging() {
    let logger = ProblemLogger {
        #[cfg(target_os = "android")]
        inner: android_logger::AndroidLogger::new(
            android_logger::Config::default().with_max_level(log::LevelFilter::Info).with_tag("haze-core"),
        ),
    };
    if log::set_boxed_logger(Box::new(logger)).is_ok() {
        log::set_max_level(log::LevelFilter::Info);
    }
}

#[cfg(test)]
mod tests {
    use super::short_problem;

    #[test]
    fn load_failures_keep_only_the_reason() {
        let message = r#"Skipping to next track, unable to load track <SpotifyUri("spotify:track:0hrBpAOgrt8RXigk83LLNE")>: Error { kind: Unavailable, error: "no audio" }"#;
        assert_eq!(short_problem(message), r#"Error { kind: Unavailable, error: "no audio" }"#);
        assert_eq!(short_problem("Something else"), "Something else");
    }
}
