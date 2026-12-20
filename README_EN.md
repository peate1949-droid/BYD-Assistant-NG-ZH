<p align="center">
  <b>BYD Assistant NG</b>
</p>

<h1 align="center">BYD Assistant NG</h1>
<p align="center"><b>Hands-free voice assistant for BYD DiLink head units</b></p>
<p align="center">
  <a href="README.md">简体中文</a> •
  <b><a href="README_EN.md">English</a></b> •
  <a href="README.ar.md">العربية</a> •
  <a href="README.ru.md">Русский</a> •
  <a href="README.pl.md">Polski</a>
</p>
<p align="center">
  <a href="#quick-start">Quick Start</a> •
  <a href="#features">Features</a> •
  <a href="#api-setup">API Setup</a> •
  <a href="#safety--limitations">Safety &amp; Limitations</a> •
  <a href="#privacy">Privacy</a> •
  <a href="#project-layout">Project Layout</a>
</p>

---

> 💡 **Free, open-source voice assistant for BYD DiLink head units.**
> Press the microphone button on the steering wheel and talk naturally. Supports three API formats: **Gemini-compatible**, **OpenAI-compatible**, and **Doubao realtime voice WebSocket**. The UI and replies support Simplified Chinese, alongside English, Arabic, Russian, Polish and Indonesian.
>
> **No API keys or proxy services are bundled**: configure your own API request address and matching API key in Settings. Voice and driving data stay on the device by default; there is no analytics or tracking code.

> [!IMPORTANT]
> **Unofficial project notice**
> This is an independent community project, not affiliated with, endorsed by or supported by BYD, Google, OpenAI or Volcano Engine. Names and trademarks such as “BYD”, “DiLink”, “Gemini”, “OpenAI” and “Doubao” belong to their respective owners.
> Use it at your own risk, and read [Safety & Limitations](#safety--limitations) before enabling vehicle control.

> 🙏 Originally forked from [Assistant](https://github.com/kangrio/Assistant) by [@kangrio](https://github.com/kangrio), and based on upstream [BYD Assistant NG](https://github.com/3freet/BYD-Assistant-NG) by [jkabuaufa-tech](https://github.com/jkabuaufa-tech) and [3freet](https://github.com/3freet); the original licence notice is kept in [NOTICE.md](NOTICE.md). This version has since been heavily rewritten and localized.

---

<a id="screenshots"></a>
## 📸 Screenshots

| Light theme | Night mode |
| --- | --- |
| ![First-run setup in Simplified Chinese, light theme](docs/images/zh-CN/light/01-onboarding.png) | ![First-run setup in Simplified Chinese, night mode](docs/images/zh-CN/dark/01-onboarding.png) |
| ![Home in Simplified Chinese, light theme](docs/images/zh-CN/light/02-home.png) | ![Home in Simplified Chinese, night mode](docs/images/zh-CN/dark/02-home.png) |
| ![Assistant settings in Simplified Chinese, light theme](docs/images/zh-CN/light/03-assistant-settings.png) | ![Assistant settings in Simplified Chinese, night mode](docs/images/zh-CN/dark/03-assistant-settings.png) |
| ![API format selection in Simplified Chinese, light theme](docs/images/zh-CN/light/04-api-formats.png) | ![API format selection in Simplified Chinese, night mode](docs/images/zh-CN/dark/04-api-formats.png) |
| ![API configuration in Simplified Chinese, light theme](docs/images/zh-CN/light/05-api-settings.png) | ![API configuration in Simplified Chinese, night mode](docs/images/zh-CN/dark/05-api-settings.png) |

> These are real screenshots of the Simplified Chinese UI in a landscape 12.8-inch-equivalent tablet viewport (2560 × 1800). Night mode follows the system dark theme; the UI language can be changed in *Settings → Assistant → App language*.

---

<a id="whats-new-in-this-edition"></a>
## 🇨🇳 Highlights of this edition

- **Full Simplified Chinese localization**: screens, status banner, errors, onboarding, About page and banner labels for all 54 vehicle commands.
- **Six UI languages**: Simplified Chinese, English, العربية, Русский, Polski and Bahasa Indonesia; Arabic has a complete right-to-left layout.
- **Configurable API providers** instead of a single fixed endpoint, selectable in onboarding or Settings:
  - Gemini-compatible API (default)
  - OpenAI-compatible API (Chat Completions + audio transcription + speech)
  - Doubao realtime voice WebSocket (Seeduplex full-duplex protocol)
- **Chinese replies**: reply language now includes Chinese, with fixed Chinese instructions, automatic script detection for Han characters, Chinese TTS locale (`zh-CN`) and Chinese app-name matching.
- **Baidu web search**: web lookup is implemented as a `web_search` tool querying **Baidu Search** and parsing its results, replacing Google Search grounding. It requires a model/protocol with tool calling.
- **Safety hardening**:
  - Drive mode requests are hard-disabled by default, with the same restriction as engine commands: never declared to the model, hidden from Settings, refused by the vehicle helper;
  - Opening the trunk requires **P (Park)** gear; if the gear cannot be read, the command is refused;
  - Engine, gearbox, motor, brakes, ADAS, radar, security and power domains remain hard-blocked.
- **Unified tool dispatch**: Gemini Live, Gemini classic REST, OpenAI-compatible and Doubao realtime all use the same vehicle function dispatcher for car controls, navigation, apps, media and Baidu search.
- **Upstream 1.4.0 updates**: optional “Start without BYD's switch” and “Run setup again”; the app version is now 1.4.0.

---

<a id="features"></a>
## ✨ Features

### Voice conversation

- Gemini Live realtime conversation: speak naturally and talk over the assistant to interrupt.
- Classic single-turn pipeline: record → transcribe → model reply → spoken response.
- **Doubao Seeduplex full-duplex realtime voice**: 16 kHz PCM input, 24 kHz PCM output, mute keep-alive and tool-result round trips.
- Status banner shows Listening / Thinking / Speaking / Searching Baidu and other live states.
- **Greeting when you get in**: after the car wakes, you sit in the driver's seat and the door shuts, the assistant greets you and reports the time and outside temperature. (Not used by the OpenAI-compatible format, which runs the classic pipeline.)
- Voice channel: replies and tones play on the car's own voice stream, with music ducking, cabin-noise-adaptive volume and driver headrest output where supported.
- Memory: short-term memory keeps the last few exchanges for ten minutes; long-term memory stores facts you ask it to remember (addresses, preferred names, preferences). Both stay on the device.

### Start-up and reconfiguration

- **Start without BYD's switch** (off by default; enable it in *Settings → Car* or the auto-start step of setup): the assistant starts after a head-unit restart, after an app update and whenever the car is switched on. The app adds an accessibility service that handles no events, a lightweight helper that runs over ADB waiting for the car to power on, and adds itself to Android's battery-saving allowlist. See [background-start.md](docs/byd-internals/background-start.md).
- **Run setup again**: open *Settings → App → Run setup again* to revisit the setup steps with current choices shown. Leave the API key field empty to keep the saved key; anything left unchanged stays as it is.

### Vehicle controls and head-unit features

- **Climate**: power, temperature, fan speed, air direction, air source, ventilation, compressor cooling, automatic mode, front windshield defrost and rear window defrost.
- **Windows and sunshade**: driver/passenger/rear-left/rear-right window open/close and position, plus sunshade control.
- **Seats and steering wheel**: driver/passenger seat heating, ventilation and massage; rear seat heating/ventilation; steering-wheel heating.
- **Comfort and lighting**: trunk, ambient light colour/brightness/dynamic colours, mirror auto-fold and reverse tilt, cabin ceiling light, fridge mode/temperature, volume and media mute.
- **Dashcam**: start/stop recording, take a photo, save a locked clip, audio on/off, collision sensitivity.
- **Navigation and media**: voice navigation, favorite places, open/close installed apps by name, play/pause/next/previous, play media by search phrase, Spotify/YouTube favorites and playlists.
- **Read-only queries**: tyre pressure, inside/outside temperature, air quality.
- **Passenger screen and instrument cluster**: open/close apps on the passenger screen, home/back, backlight and brightness; experimental instrument-cluster display.
- **Exterior speaker** (experimental, off by default): speak or play sounds outside the car; live microphone broadcast.

> Not available: **sunroof** controls are deliberately unsupported for safety; **drive mode switching** is hard-disabled by default in this edition.

### Web search

- Enable *Settings → Assistant → Web search* and the assistant can call the `web_search` tool for current information (news, weather, scores, prices, opening hours).
- Queries are sent to **Baidu Search (baidu.com)**, not Google Search grounding.
- Results are parsed by the app and passed to the model to summarize. Off by default.

### Languages

- **App language** and **assistant reply language** are separate settings.
- App language: System default, 简体中文, English, العربية, Русский, Polski, Bahasa Indonesia.
- Reply language: Auto, English, العربية, Русский, Polski, Bahasa Indonesia, Chinese.
- Chinese reply support includes fixed Chinese prompt rules, automatic script detection, `zh-CN` TTS locale and Chinese app-name matching (for example “打开微信”).

---

<a id="api-setup"></a>
## 🔌 API Setup

Configure the API in onboarding or *Settings → Assistant*. API keys are encrypted with Android Keystore and stored on the device.

| API format | Default request address | Authentication / key | Default model | Notes |
| --- | --- | --- | --- | --- |
| **Gemini compatible** | `https://generativelanguage.googleapis.com/v1beta` | Gemini API key (`x-goog-api-key`) | Live: `gemini-3.8-live`; classic: `gemini-3.6-flash` | Gemini Live WebSocket and classic REST; default option |
| **OpenAI compatible** | `https://api.openai.com/v1` | API key (`Authorization: Bearer`) | `gpt-4o-mini`, editable | Uses `/audio/transcriptions`, `/chat/completions`, `/audio/speech` |
| **Doubao realtime WS** | `wss://openspeech.bytedance.com/api/v3/duplex/realtime/dialogue` | New console: `X-Api-Key`; old console: App ID + Access Token | `1.2.6.1`, editable | Seeduplex full-duplex WebSocket, 16 kHz PCM input / 24 kHz PCM output |

### Configuration notes

- **API request address**: accepts addresses with or without `https://`, handles trailing slashes and pasted full endpoint paths; each format has its own normalization rules shown by the hint in the dialog.
- **API key**: works with any compatible service key. For the old Doubao console, put the Access Token in the API key field and the App ID in the optional App ID field.
- **Model name**: shown for OpenAI and Doubao formats; Gemini uses its built-in fixed models.
- **Voice ID** (Doubao): defaults to `zh_female_vv_jupiter_bigtts`; change it to any voice ID available in your console.
- **OpenAI format limitation**: runs the classic single-turn pipeline (record → transcribe → chat → speech), not Gemini Live, so Live-only features such as the entry greeting are not enabled. The provider must support `/audio/transcriptions` and `/audio/speech` (and return `pcm` audio for speech), otherwise voice input or playback will fail.
- **Doubao format**: implemented from the Volcano Engine Seeduplex full-duplex protocol documentation. Function Calling is supported: tools are declared in `session.create`, calls arrive in `response.function_call_arguments.done`, results are returned with `conversation.item.create` (`role: tool`, matching `call_id`), and are dispatched through the shared vehicle/tool dispatcher (car controls, navigation, media, Baidu search, etc.). Actual availability depends on your Doubao console permissions, model and API version.
- **Gemini format**: web search is now the app-side Baidu search tool; Gemini's Google Search grounding is not used.

---

<a id="quick-start"></a>
## 🚀 Quick Start

### Requirements

- BYD DiLink head unit (`arm64-v8a`, Android 10 or newer).
- **ADB debugging** enabled on the head unit; allow the debugging prompt on the car screen when connecting.
- A working network connection and the request address + API key for your chosen API service.
- For vehicle control, the app starts a local vehicle helper over loopback ADB when needed.

### Install and first-time setup

1. Download the APK from the Releases page and install it via USB drive or `adb install -r --user 0`.
2. Open the app and complete onboarding:
   - Grant microphone permission (choose “While using the app”);
   - Choose **App language** (Simplified Chinese is available);
   - Choose **API format**, enter the **API request address** and **API key** (Doubao also needs model/voice/App ID as applicable);
   - Configure the steering-wheel button and enable the accessibility service.
   You can revisit these steps later in *Settings → App → Run setup again*; unchanged choices are kept.
3. On BYD firmware, open the head unit's **auto-start settings** and switch this app's toggle **OFF** so the head unit can start the app itself (see *Open auto-start settings* in the app). To leave that switch alone, enable **Start without BYD's switch** in the auto-start setup step or under *Settings → Car* (off by default; requires ADB debugging).
4. Vehicle control is on by default; disable it in *Settings → Car → Vehicle control* if you only want conversation. Experimental features are off by default and each requires reading a confirmation before enabling.

### Build

Requires JDK 21 and the Android SDK:

```bash
./gradlew assembleDebug          # debug build (installs next to release as .dev)
./gradlew testDebugUnitTest      # unit tests
./gradlew lintRelease            # lint
```

Optional build settings:

- `-Passistant.updateRepo=owner/repo` or `ASSISTANT_UPDATE_REPO`: GitHub repository whose releases are checked for in-app updates; without it the app never checks for updates.
- Put release signing keys in `app/signing.properties` (do not commit it).

---

<a id="safety--limitations"></a>
## 🛡️ Safety & Limitations

Vehicle control operates real car functions. Use it only when safe and verify that the car actually did what you asked.

- **Hard-blocked domains**: engine, gearbox, motor, brakes, ADAS, radar, security and power systems are excluded from the command list, never declared to the model, and refused again at dispatch time.
- **Drive mode requests**: hard-disabled by default in this edition, with the same restriction as engine commands (`DriveModeControl.REQUESTS_ENABLED = false`). `set_drive_mode` is not declared, its setting is hidden, and the vehicle helper directly refuses `drivemode` commands.
- **Trunk**: only **opening** the trunk requires the car to be in **P (Park)**. The gear is read with `BYDAutoGearboxDevice.getGearboxAutoModeType()` (1=P, 2=R, 3=N, 4=D), with a native-service fallback. If the gear is R/N/D or cannot be read, nothing is sent. Closing/stopping the trunk is not restricted to P.
- **Sunroof**: deliberately unsupported for safety.
- **Experimental features** (off by default, require confirmation): exterior speaker, live microphone broadcast and instrument cluster. Anything shown on the cluster is in the driver's view, so use it only while parked; these features were tested on one car model and may stop working after a car software update.
- **Protocol differences**: Gemini Live uses `BidiGenerateContent`; Doubao uses the Seeduplex JSON WebSocket protocol; OpenAI-compatible uses the classic single-turn + non-realtime audio pipeline. Capabilities vary by provider and model; verify against your actual service.
- **Gear and vehicle state**: actual readings depend on the car model and firmware. If the gear state cannot be read or permissions are unavailable, trunk opening is refused by the safety policy.
- **Start without BYD's switch** (off by default, requires confirmation): adds an accessibility service that handles no events and reads nothing from the screen, an exported ContentProvider that serves no data and accepts only the shell UID (2000), and a `PowerWatch` helper over ADB that only reads the car's power state. The app is added to Android's battery-saving allowlist, and all of this is removed when the option is turned off. See [background-start.md](docs/byd-internals/background-start.md).

---

<a id="privacy"></a>
## 🔒 Privacy

- What you say is sent to your configured API service (Gemini, OpenAI-compatible service or Doubao/Volcano Engine) to generate replies.
- With **Web search** enabled, your search queries are sent to Baidu Search (baidu.com).
- Update checks access the GitHub Releases API; automatic checks can be turned off in *Settings → App*.
- The voice channel's cabin-noise adaptation reads microphone loudness levels during a conversation, but does not record, store or upload that audio.
- API keys are encrypted with Android Keystore and stored locally.
- App logs stay on-device; when shared or saved, your speech/requests, places, song names, keys, email addresses, phone numbers and network addresses are hidden by default (a switch shows the full log).
- Memory is stored locally and sent to the selected API service as part of the instructions for the next conversation so the assistant can use it.

---

<a id="project-layout"></a>
## 🗂️ Project Layout

| Path | Contents |
| --- | --- |
| `app/src/main/java/.../gemini/` | API endpoint/format selection, Gemini Live + classic REST, OpenAI-compatible client, Doubao realtime WebSocket + protocol codec, Baidu search tool, conversation and prompts |
| `audio/` | Mic/speaker I/O, end-of-speech detection, barge-in detection, exterior speaker, voice channel, OpenAI TTS playback |
| `vehicle/` | Vehicle command registry (`resources/vehicle_commands.json`), safety gates, vehicle helper process, gear/P-gear condition, drive-mode safety control |
| `memory/` | Short-term and long-term memory and tools |
| `service/` | Steering-wheel accessibility service and status banner |
| `apps/`, `media/`, `navigation/` | Open/close app, media playback and navigation tools |
| `passenger/`, `cluster/` | Passenger screen and experimental instrument cluster |
| `data/` | Preferences, encrypted credentials and language helpers |
| `ui/` | Compose UI: home, settings, onboarding, logs and updates |
| `res/values*/strings.xml` | Six languages: English, Simplified Chinese, Arabic, Russian, Polish and Indonesian |
| `docs/` | Architecture notes, internal research and development docs (mostly English) |

---

## 🧪 Tests & Development

```bash
./gradlew testDebugUnitTest
```

Unit tests cover translation resource keys/placeholders, API endpoint normalization and protocol codecs, OpenAI/Doubao tool calling, vehicle command registration and safety restrictions, and trunk P-gear checks.

Before contributing, read [CONTRIBUTING.md](CONTRIBUTING.md); for vehicle internals read [docs/byd-internals/README.md](docs/byd-internals/README.md) and test only while parked.

---

<a id="acknowledgements--licence"></a>
## 🙏 Acknowledgements & Licence

- Originally forked from [Assistant](https://github.com/kangrio/Assistant) by [@kangrio](https://github.com/kangrio); the original copyright and licence notice is in [NOTICE.md](NOTICE.md).
- Upstream [BYD Assistant NG](https://github.com/3freet/BYD-Assistant-NG) by [jkabuaufa-tech](https://github.com/jkabuaufa-tech) and [3freet](https://github.com/3freet) — thank you for your open-source work.
- This project is licensed under the **GNU General Public License v3** — see [LICENSE](LICENSE).
- This project is not affiliated with BYD, Google, OpenAI or Volcano Engine; all related names and trademarks belong to their owners.

By using this project you understand and accept that **vehicle control is at your own risk**; follow local laws and use it only when safe.
