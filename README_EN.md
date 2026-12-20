# LiveTV-Legacy · Live TV & VOD for Legacy Android TV Boxes (Android 4.4+)

[中文说明](README.md)

A live TV and video-on-demand app for old Android TV boxes: **minimum Android 4.4 (API 19)**, pure native `android.widget` UI, no Jetpack Compose / Media3 / Google services, APK about 5 MB. Ships with built-in live sources and 27 VOD sources, accepts TVBox / 影视仓 JSON configs, and supports multi-line auto fallback, poster grid browsing, search, pagination, voice input, Bilibili / Youku web entries, and a **Chinese / English UI switch**.

> This repository includes the APK, full source code, screenshots and bilingual documentation.

- **Package**: `com.livetv.app`
- **Version**: `2.2.0` (versionCode 20)
- **Tested on**: Vodafone TV set-top box (Android 9 / API 28, 1920×1080, armeabi-v7a) via adb
- **Build**: JDK 17, Android SDK 35, Gradle 8.11.1, Kotlin 2.0.21

## Download & Install

- Get the latest APK from the Releases page, or `LiveTV-Legacy_v2.2.0.apk` in the repository root.
- Install: `adb install -r LiveTV-Legacy_v2.2.0.apk`, or copy it to a USB drive and install on the box (allow unknown sources in Settings first).

The APK is debug-signed.

## Screenshots (v2.0.0, real device)

| Live playback & control bar | Channel list |
|---|---|
| ![Live](docs/screenshots/01-live-player.png) | ![Channels](docs/screenshots/02-live-channels.png) |

| VOD poster grid | In-place source switch |
|---|---|
| ![Posters](docs/screenshots/03-vod-posters.png) | ![Switching](docs/screenshots/04-vod-source-switch.png) |

| Movie detail preview | Voice input (VOD / Live / Platforms) |
|---|---|
| ![Detail](docs/screenshots/05-vod-detail.png) | ![Voice](docs/screenshots/06-voice-input.png) |

## Features

**Bottom control bar & remote (new in v2.2.0)**
- All operation buttons moved into two bottom rows (playback controls + Source / Sources / Channels / VOD / Voice); the top now only shows channel name and line info.
- Sources now includes Remote keys: pick an action then press any key on the box remote to bind it (voice, channels, VOD, switch source, sources, play/pause, prev/next, aspect).
- Works with the box's bundled voice keyboard: Gboard and Google voice input are enabled; pressing the remote voice key or a bound key opens voice input and runs the committed speech text automatically.

**UI language (new in v2.1.0)**
- Built-in Chinese / English UI: English systems default to English, Chinese systems to Chinese; switch anytime with the “界面语言：English（点击切换中文）” button at the bottom of the Sources dialog.
- The switch applies immediately and is remembered; dialogs, buttons, labels and Toasts are translated together.

**Live TV**
- ExoPlayer 2.19.1 plays HLS (`.m3u8`) and common direct streams; falls back to the next line of the same channel on buffering timeout or error. The failure overlay offers Retry / Switch source / Next channel / Channel list / VOD / Voice.
- 6 built-in TVBox-compatible live sources (TVBox_live, zbds IPTV4 TXT & M3U, iyouhun, peterhchina M3U); channels with the same name are merged across sources and lines — 485 channels merged on the test device.
- Channel list grouped by category, showing available source count per channel.
- Aspect ratio cycles Fit / Fill / Zoom; resumes last channel and source, keeps screen on, forces direct connections (bypasses broken system HTTP proxy).
- Buffering and timeout tuning lives in `TuningConfig.kt`.

**VOD (Movies & Series)**
- Accepts TVBox / 影视仓 JSON configs (type 0 XML / type 1 JSON Apple CMS APIs) and direct Apple CMS endpoints.
- 27 built-in VOD sources; 5×2 poster grid with category tabs, search dialog, previous / next page (a single source can have 4000+ pages).
- Entering a movie detail page races sources and picks the fastest one; “Switch source” on the list page swaps in place without leaving the current list.
- In-player source switching, episode picker grouped by line, continuous playback.
- Built-in Bilibili and Youku official mobile web entries (log in with your own account for membership content).

**Voice input**
- Three modes: VOD / Live / Platforms. Uses the remote's voice key with system speech recognition, or type a command and execute.
- Example VOD commands: “搜索 庆余年”, “下一页”, “上一页”, “播放第一个”; general commands: pause, resume, fast-forward 30s, next episode, 中央一台, search title.

**Android 4.4 compatibility highlights**
1. `Tls12SocketFactory` forces TLS 1.2 for HTTPS sources.
2. Custom `OkHttpDataSource` because the official ExoPlayer OkHttp extension requires minSdk 21.
3. No GMS / androidx dependencies; PNG icons instead of VectorDrawable.
4. Pure Java/Kotlin bytecode, no native `.so` libraries — installs on ARMv7 and x86.

## What's new in v2.1.0

- Added Chinese / English UI with manual toggle (English systems default to English).
- Playback and source-management logic unchanged from v2.0.0.

## Tuning log for v2.0.0 (honest summary)

- Added `TuneLog`, an app-private event log (`files/tuning_events.log`) covering preview source selection, first frame, buffering, playback errors and source switches.
- `tools/tuner.py` ran an automated ~4.5-hour regression on the box: 5 parameter sets, 170 movie trials and 170 source switches.
  - Fastest-source preview selection succeeded **168/170**; in-place source switching succeeded **169/170**, taking 1.96–19.93 s (avg **6.66 s**).
  - Final parameter set **fast**: buffer 6s / 25s / 1s / 2s, watchdog 6 s, source-probe deadline 7 s, 3 candidates, up to 6 line retries.
  - Caveat: only 5 of 170 trials played the full 2 minutes; most timed out because streams did not arrive within 6–12 s on this box. Later diagnosis showed the box's Wi-Fi latency to the gateway fluctuates between 9 and 1007 ms (avg ~550 ms) — that, not the UI or source switching, is the main cause.
- Roadmap: rank VOD sources by measured stability (put the 6 APIs that passed 3/3 first), relax watchdog to 12–15 s, demote sources with repeated timeouts, preload posters.

## Remote keys

| Key | Action |
|---|---|
| `◀ ▶` (control bar hidden) | Previous / next channel |
| `OK` (control bar hidden) / `▲ ▼` | Show control bar, focus on Play/Pause |
| `Menu` | Toggle channel list |
| `Back` | Close in order: dialog → channel list → control bar → exit |
| `CH+ / CH-`, `Next / Prev`, `Play/Pause` media keys | Channel / playback control |
| Touch | Tap video to show / hide control bar |

The control bar auto-hides after 4.5 seconds of inactivity.

## Limitations & disclaimer

- Public live/VOD sources are maintained by third parties and change or expire over time; old boxes usually only decode H.264 — switch lines if a stream is H.265/AVS.
- This app does not host, produce or distribute any content. It only provides playback and source-management capabilities. All content rights belong to their respective owners; comply with local laws and do not redistribute content commercially.
- Wi-Fi latency spikes on the box heavily affect startup and switching speed; wired Ethernet or 5GHz Wi-Fi is recommended.
- No license file is included in this repository; contact the owner before redistribution or commercial use.