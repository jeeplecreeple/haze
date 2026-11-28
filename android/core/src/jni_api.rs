//! The functions `haze.core.Native` declares. Each one catches panics, since unwinding into the
//! JVM is undefined behaviour, and reports errors as JSON (`{"error": "..."}`) rather than
//! throwing, which keeps the Kotlin side simple.

use std::panic::{AssertUnwindSafe, catch_unwind};
use std::time::Duration;

use jni::JNIEnv;
use jni::objects::{JByteBuffer, JClass, JFloatArray, JString};
use jni::sys::{JNI_FALSE, JNI_TRUE, jboolean, jint, jstring};
use serde_json::json;

use crate::engine::{Engine, Options};

fn guard<T>(fallback: T, f: impl FnOnce() -> T) -> T {
    catch_unwind(AssertUnwindSafe(f)).unwrap_or_else(|panic| {
        let what = panic
            .downcast_ref::<&str>()
            .map(|s| s.to_string())
            .or_else(|| panic.downcast_ref::<String>().cloned())
            .unwrap_or_default();
        log::error!("haze-core panicked: {what}");
        fallback
    })
}

fn string(env: &mut JNIEnv, s: &JString) -> Option<String> {
    if s.is_null() {
        return None;
    }
    env.get_string(s).ok().map(Into::into)
}

fn to_java(env: &mut JNIEnv, s: &str) -> jstring {
    env.new_string(s).map(|s| s.into_raw()).unwrap_or(std::ptr::null_mut())
}

fn error_json(e: impl std::fmt::Display) -> String {
    json!({ "error": e.to_string() }).to_string()
}

fn with_engine(f: impl FnOnce(&'static Engine) -> String) -> String {
    match crate::engine() {
        Some(engine) => f(engine),
        None => error_json("the playback engine isn't started"),
    }
}

fn flag(b: bool) -> jboolean {
    if b { JNI_TRUE } else { JNI_FALSE }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_haze_core_Native_version<'l>(mut env: JNIEnv<'l>, _: JClass<'l>) -> jstring {
    to_java(&mut env, env!("CARGO_PKG_VERSION"))
}

/// `init(cacheDir)`: returns "" on success, else the error.
#[unsafe(no_mangle)]
pub extern "system" fn Java_haze_core_Native_init<'l>(mut env: JNIEnv<'l>, _: JClass<'l>, dir: JString<'l>) -> jstring {
    let dir = string(&mut env, &dir).unwrap_or_default();
    let result = guard(String::from("panic"), || match crate::init(&dir) {
        Ok(_) => String::new(),
        Err(e) => e.to_string(),
    });
    to_java(&mut env, &result)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_haze_core_Native_hasSavedLogin<'l>(_: JNIEnv<'l>, _: JClass<'l>) -> jboolean {
    flag(guard(false, || crate::engine().is_some_and(|e| e.has_saved_login())))
}

/// `connect(token?)`: `{"user": ...}` or `{"error": ...}`. Blocks; call it off the main thread.
#[unsafe(no_mangle)]
pub extern "system" fn Java_haze_core_Native_connect<'l>(mut env: JNIEnv<'l>, _: JClass<'l>, token: JString<'l>) -> jstring {
    let token = string(&mut env, &token);
    let result = guard(error_json("panic"), || {
        with_engine(|engine| match engine.connect(token.as_deref()) {
            Ok(user) => json!({ "user": user }).to_string(),
            Err(e) => error_json(e),
        })
    });
    to_java(&mut env, &result)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_haze_core_Native_forgetLogin<'l>(_: JNIEnv<'l>, _: JClass<'l>) {
    guard((), || {
        if let Some(engine) = crate::engine() {
            engine.forget_login();
        }
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_haze_core_Native_configure<'l>(
    _: JNIEnv<'l>,
    _: JClass<'l>,
    bitrate: jint,
    normalise: jboolean,
    gapless: jboolean,
) {
    guard((), || {
        if let Some(engine) = crate::engine() {
            engine.configure(Options {
                bitrate: bitrate.max(0) as u32,
                normalise: normalise != JNI_FALSE,
                gapless: gapless != JNI_FALSE,
            });
        }
    })
}

/// `load(uri, play, positionMs)`: "" or the error.
#[unsafe(no_mangle)]
pub extern "system" fn Java_haze_core_Native_load<'l>(
    mut env: JNIEnv<'l>,
    _: JClass<'l>,
    uri: JString<'l>,
    play: jboolean,
    position_ms: jint,
) -> jstring {
    let uri = string(&mut env, &uri).unwrap_or_default();
    let result = guard(String::from("panic"), || match crate::engine() {
        None => "the playback engine isn't started".to_string(),
        Some(engine) => match engine.load(&uri, play != JNI_FALSE, position_ms.max(0) as u32) {
            Ok(()) => String::new(),
            Err(e) => e.to_string(),
        },
    });
    to_java(&mut env, &result)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_haze_core_Native_preload<'l>(mut env: JNIEnv<'l>, _: JClass<'l>, uri: JString<'l>) {
    let uri = string(&mut env, &uri).unwrap_or_default();
    guard((), || {
        if let Some(engine) = crate::engine() {
            engine.preload(&uri);
        }
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_haze_core_Native_play<'l>(_: JNIEnv<'l>, _: JClass<'l>) -> jboolean {
    flag(guard(false, || crate::engine().is_some_and(|e| e.play().is_ok())))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_haze_core_Native_pause<'l>(_: JNIEnv<'l>, _: JClass<'l>) {
    guard((), || {
        if let Some(engine) = crate::engine() {
            engine.pause();
        }
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_haze_core_Native_seek<'l>(_: JNIEnv<'l>, _: JClass<'l>, position_ms: jint) {
    guard((), || {
        if let Some(engine) = crate::engine() {
            engine.seek(position_ms.max(0) as u32);
        }
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_haze_core_Native_stop<'l>(_: JNIEnv<'l>, _: JClass<'l>) {
    guard((), || {
        if let Some(engine) = crate::engine() {
            engine.stop();
        }
    })
}

/// `read(buffer, timeoutMs)`: fills a direct ByteBuffer with 16-bit stereo samples (native byte
/// order) and returns how many bytes it wrote. Waits up to `timeoutMs` when nothing is queued.
#[unsafe(no_mangle)]
pub extern "system" fn Java_haze_core_Native_read<'l>(
    env: JNIEnv<'l>,
    _: JClass<'l>,
    buffer: JByteBuffer<'l>,
    timeout_ms: jint,
) -> jint {
    guard(0, || {
        let Some(engine) = crate::engine() else { return 0 };
        let (Ok(address), Ok(capacity)) = (env.get_direct_buffer_address(&buffer), env.get_direct_buffer_capacity(&buffer))
        else {
            return 0;
        };
        if address.is_null() || (address as usize) % 2 != 0 {
            return 0;
        }
        // SAFETY: a direct buffer's memory stays put and is `capacity` bytes long; the Kotlin
        // side doesn't touch it while this call runs.
        let samples = unsafe { std::slice::from_raw_parts_mut(address.cast::<i16>(), capacity / 2) };
        let n = engine.pcm.read(samples, Duration::from_millis(timeout_ms.max(0) as u64));
        crate::viz::feed(&samples[..n]);
        (n * 2) as jint
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_haze_core_Native_bufferedMs<'l>(_: JNIEnv<'l>, _: JClass<'l>) -> jint {
    guard(0, || crate::engine().map_or(0, |e| e.pcm.buffered_ms() as jint))
}

/// `nextEvent(timeoutMs)`: the next player event as JSON, or null after waiting `timeoutMs`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_haze_core_Native_nextEvent<'l>(mut env: JNIEnv<'l>, _: JClass<'l>, timeout_ms: jint) -> jstring {
    let event = guard(None, || {
        crate::engine().and_then(|e| e.events.next(Duration::from_millis(timeout_ms.max(0) as u64)))
    });
    match event {
        Some(event) => to_java(&mut env, &event),
        None => std::ptr::null_mut(),
    }
}

/// `spectrum(out, delayMs)`: fills `out` with one level (0 to 1) per band.
#[unsafe(no_mangle)]
pub extern "system" fn Java_haze_core_Native_spectrum<'l>(
    env: JNIEnv<'l>,
    _: JClass<'l>,
    out: JFloatArray<'l>,
    delay_ms: jint,
) {
    guard((), || {
        let Ok(len) = env.get_array_length(&out) else { return };
        let levels = crate::viz::spectrum(len.max(0) as usize, delay_ms.max(0) as u32);
        let _ = env.set_float_array_region(&out, 0, &levels);
    })
}

/// `webToken()`: `{"token": ..., "expires_in": seconds}` or `{"error": ...}`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_haze_core_Native_webToken<'l>(mut env: JNIEnv<'l>, _: JClass<'l>) -> jstring {
    let result = guard(error_json("panic"), || {
        with_engine(|engine| match engine.web_token() {
            Ok((token, expires_in)) => json!({ "token": token, "expires_in": expires_in }).to_string(),
            Err(e) => error_json(e),
        })
    });
    to_java(&mut env, &result)
}

/// `playlistUris(id)`: a JSON array of song links, or `{"error": ...}`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_haze_core_Native_playlistUris<'l>(mut env: JNIEnv<'l>, _: JClass<'l>, id: JString<'l>) -> jstring {
    let id = string(&mut env, &id).unwrap_or_default();
    let result = guard(error_json("panic"), || {
        with_engine(|engine| match engine.playlist_uris(&id) {
            Ok(uris) => json!(uris).to_string(),
            Err(e) => error_json(e),
        })
    });
    to_java(&mut env, &result)
}

/// `tracks(urisJson)`: a JSON array of songs, or `{"error": ...}`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_haze_core_Native_tracks<'l>(mut env: JNIEnv<'l>, _: JClass<'l>, uris: JString<'l>) -> jstring {
    let uris = string(&mut env, &uris).unwrap_or_default();
    let result = guard(error_json("panic"), || {
        let uris: Vec<String> = match serde_json::from_str(&uris) {
            Ok(uris) => uris,
            Err(e) => return error_json(e),
        };
        with_engine(|engine| match engine.tracks(&uris) {
            Ok(tracks) => serde_json::to_string(&tracks).unwrap_or_else(error_json),
            Err(e) => error_json(e),
        })
    });
    to_java(&mut env, &result)
}

/// `lyrics(trackId)`: Spotify's lyrics JSON for a song, or `{"error": ...}`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_haze_core_Native_lyrics<'l>(mut env: JNIEnv<'l>, _: JClass<'l>, id: JString<'l>) -> jstring {
    let id = string(&mut env, &id).unwrap_or_default();
    let result = guard(error_json("panic"), || {
        with_engine(|engine| engine.lyrics(&id).unwrap_or_else(error_json))
    });
    to_java(&mut env, &result)
}
