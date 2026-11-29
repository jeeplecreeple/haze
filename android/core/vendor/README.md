# Vendored crates

`librespot-core/` is [librespot](https://github.com/librespot-org/librespot)'s core crate,
version 0.8.0 as published on crates.io (MIT licence, see its `LICENSE`), with one change in
`src/config.rs`: on Android, `OS` is `"linux"`.

Why: on Android, librespot asks Spotify for a client token as Spotify's own Android app would
(another client ID, made-up phone details and a puzzle to solve), while Haze signs in with the
desktop app's ID. That mix stopped the engine from reaching Spotify's playlist, song and audio
services on a real phone. With the change, the engine talks to Spotify exactly like the desktop
app, which works.

`Cargo.toml` points `librespot-core` here with `[patch.crates-io]`, so librespot's other crates
use it too. To move to a newer librespot, copy the new published crate here and make the same
one-line change.
