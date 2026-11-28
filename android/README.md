# Haze for Android

The Android app: native Kotlin and Jetpack Compose, playing through the same librespot engine as
the desktop app, so it needs Spotify Premium but not the Spotify app. To install it, see
[Android in the guide](../GUIDE.md#android). This page is about building it.

## What's where

| Folder | What it is |
| --- | --- |
| `core/` | The playback engine in Rust: librespot, the audio output, the visualizer's spectrum and the calls Kotlin makes (`jni_api.rs`). Built into `libhaze_core.so` with cargo-ndk. |
| `shared/` | Every screen, the player, lyrics, the DJ, settings and the Spotify Web API code. Plain Compose with no Android-only calls, so the previews can draw it too. |
| `app/` | The Android app around `shared/`: the activity, the playback service (lock screen and notification controls), the engine's Kotlin side, the system voice for the DJ, and the launcher icon. |
| `preview/` | Draws any screen to a PNG on a desktop computer (Compose for desktop), with the made-up demo library. No phone or emulator needed. |
| `tools/` | The CI screenshot script, the icon generators and the signing-key script. |

The version comes from the desktop app's `Cargo.toml`, so every release has the same number on
every system.

## Building the APK

You need JDK 17 or newer, the Android SDK (platform 37.1) and NDK, Rust with the Android targets,
and cargo-ndk:

```sh
rustup target add aarch64-linux-android x86_64-linux-android
cargo install cargo-ndk

cd android/core
cargo ndk -t arm64-v8a -t x86_64 --platform 26 -o ../app/build/rustJniLibs build --release --locked
cd ..
./gradlew :app:assembleRelease
```

The APK lands in `app/build/outputs/apk/release/`. Without the signing key (below) it is signed
with your debug key, which is fine for trying it, but it can't update a Haze installed from a
release (Android only updates an app with one signed by the same key).

## Screen previews

```sh
cd android
./gradlew -p preview render -Pscreens=home,player,dj
```

draws those screens to `preview/build/screens/*.png` (`-Pscreens=all` draws every one; the list is
in `preview/src/main/kotlin/haze/preview/Render.kt`). The previews need a few AndroidX files from
Google's Maven repository; on a machine that can't reach it, CI keeps a copy on the
`android-preview-deps` branch, which `-Phaze.deps=<folder>` points the build at.

Demo mode works on a phone too:
`adb shell am start -n io.github.jeeplecreeple.haze/haze.android.MainActivity --es demo 1 --es screen player`
opens the app with the demo library at that screen.

## CI

- `.github/workflows/android.yml` builds and tests the engine and builds the APK. On pushes to the
  `android` branch it also installs the APK on three emulators (CI's emulator tends to quit after
  about eight app starts), takes a picture of each screen in `tools/ci_screens.txt`, and keeps the
  pictures, the APK and the logs on the `android-ci` branch.
- `.github/workflows/build.yml` calls it for every release, and the APK is attached to the release
  as `haze-android.apk`.

## Signing

Release APKs are signed with a key that `tools/signing_key.py` rebuilds in CI from the repository
secret `HAZE_ANDROID_SIGNING_SEED`, so there's no key file to keep or lose. The same secret always
gives the same key. Changing or losing the secret means a new key, and everyone would have to
uninstall Haze before installing the next version, so it should never change.
