# Super Mario 63 for Android

Unofficial Android client for **Super Mario 63**, Runouw's 2D Super Mario 64
fan game (2010 build), running the original Flash SWF through
[Ruffle](https://ruffle.rs) inside a WebView.

## What's in the box

- `game/` — the web bundle loaded by the WebView:
  - `Super_Mario_63_2010.swf` — the game, from the official
    [runouw/Super-Mario-63](https://github.com/runouw/Super-Mario-63) repo (`Publish/`).
  - `ruffle.js` + wasm — Ruffle 0.8.0 web player (npm `@ruffle-rs/ruffle`).
  - `index.html` — Ruffle config + `<object>` polyfill embed.
- `app/` — minimal Kotlin Android app:
  - `MainActivity` — WebView (WebViewAssetLoader, WebGL on, immersive
    landscape, keep-screen-on) + control overlay.
  - `TouchControlsView` — on-screen D-pad + Z/X/C/P and zoom buttons.
    Touches outside controls fall through to the game.
  - `GamepadBridge` — maps a connected controller onto the same key surface
    (stick/d-pad -> arrows, A->Z jump, B->X spin, X->C action, Y->Space,
    Start->P pause, L1/R1->Shift) and **hides the touch overlay whenever a
    gamepad is connected**, restoring it when one disconnects.
  - `KeyInjector` — deduped key down/up injection into the WebView.

## Game controls (from the 2010 source)

Verified against `DOMDocument.xml` in runouw/Super-Mario-63:

| Action        | Key            |
|---------------|----------------|
| Move          | Arrow keys     |
| Jump / pound  | Z              |
| Spin          | X              |
| Action/talk   | C or Space     |
| Pause / menu  | P              |
| Zoom          | - / +          |

## Build

```sh
./gradlew :app:assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

Requires JDK 17+ and an Android SDK with platform 35.

## Public beta (GitHub) and building from source

The public GitHub mirror carries the client source plus the redistributable
Ruffle player, but NOT the game file: Super Mario 63 is a non-commercial
fangame with Nintendo/HAL/Sora material, published by Runouw without an
explicit license, so each user fetches it themselves and builds. That is a
deliberate legal posture, not an oversight.

### Build

1. JDK 17 or newer, and an Android SDK with platform 35 (`export ANDROID_HOME=...`).
2. `sh tools/fetch-game.sh`  (pulls Super_Mario_63_2010.swf from Runouw's own repo into `game/`).
3. `./gradlew :app:assembleDebug`
4. APK lands in `app/build/outputs/apk/debug/`.

### Legal map

- Client code (Kotlin app, WebView host, overlay, JS shim): MIT, see `LICENSE`.
- Ruffle web player (`game/ruffle.js`, `game/*.wasm`): MIT/Apache-2.0,
  see `game/LICENSE_RUFFLE_MIT.txt` / `game/LICENSE_RUFFLE_APACHE.txt`.
- Super Mario 63 (the SWF): not distributed here. Non-commercial fangame;
  graphics, characters and audio (c) Nintendo Company Ltd, HAL Laboratory,
  Sora Ltd; not published nor endorsed by them; no license beyond the
  original's terms is granted by this repository.

## Legal

Super Mario 63 is a not-for-profit fangame using material (c) Nintendo /
HAL Laboratory / Sora Ltd. The SWF ships as published by Runouw in his
public source repo. Ruffle is MIT/Apache-2.0. No endorsement implied.
## Branding / launcher icon

`branding/SuperMario63Logo.webp` is the launcher icon source art (Super Mario 63
logo, awesome-games wiki). It is rendered into `app/src/main/res/mipmap-*`
(adaptive icon + legacy densities) and is NOT covered by the MIT code license
above: it is Super Mario 63 fan-game material, kept for identification only.
