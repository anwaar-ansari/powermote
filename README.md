# PowerMote

[![CI](https://github.com/anwaar-ansari/powermote/actions/workflows/ci.yml/badge.svg)](https://github.com/anwaar-ansari/powermote/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/license-MIT-5b8cff.svg)](LICENSE)
[![Latest release](https://img.shields.io/github/v/release/anwaar-ansari/powermote?color=5b8cff)](https://github.com/anwaar-ansari/powermote/releases)

> **Status: beta.** Source is tested with JVM/Robolectric tests and against
> the Python server in dry-run mode; it has not yet been run on physical
> phones or watches in CI. See [Tested / status](#tested--status).

Control your Windows PC from an Android phone on the same Wi-Fi — or from anywhere over **Tailscale**. Put it to sleep, hibernate, shut down, restart, sign out, lock, turn the monitor off, wake it with Wake-on-LAN, run scenes, control media and volume, send links/text to the PC, drop files into `Downloads\PowerMote` in the background, read PC stats, and trigger actions from webhooks / voice assistants.

**Download:** [Releases](https://github.com/anwaar-ansari/powermote/releases) — `PowerMote-android-1.4-debug.apk` and `PowerMote-windows-server-1.4.exe` (SHA-256 checksums in the release notes).

| Part | Where it runs | What it does |
| --- | --- | --- |
| `pc\PowerMote.exe` | Your PC | Standalone tray server (no Python needed) built with PyInstaller |
| `pc\pc_server.py` | Your PC | The same server as a Python 3.9+ script (standard library only) |
| PowerMote app | Your phone (Android 8.0+) | Remote app: buttons, pairing, scenes, timers, widget, tiles, share target |

```
powermote/
├─ dist\PowerMote-android-1.4-debug.apk  locally built APK (published copies live under Releases)
├─ PRIVACY.md  SECURITY.md  CONTRIBUTING.md  LICENSE
├─ pc\
│  ├─ PowerMote.exe              standalone server + tray icon (no Python needed)
│  ├─ setup_pc.bat               one-time setup: autostart at login, firewall, start hidden
│  ├─ start_server.bat           manual start in a console window (shows address + pair code)
│  ├─ pc_server.py               server source (Python 3.9+)
│  ├─ powertray.py               Windows tray icon (ctypes only)
│  ├─ build_exe.bat              rebuild PowerMote.exe with PyInstaller
│  ├─ setup_lock_screen.bat      keep the server reachable at the lock / sign-in screen (boot task)
│  ├─ setup_lock_screen.ps1      installer used by setup_lock_screen.bat
│  ├─ install_linux.sh           systemd user service (untested in CI)
│  ├─ install_macos.sh           LaunchAgent (untested in CI)
│  └─ test_pc_server.py          93 tests, all dry-run
└─ android\                      Android app source (Kotlin + Jetpack Compose)
   ├─ DESIGN.md                  design tokens, type scale and component rules
   ├─ licenses\                  SIL OFL texts for Space Grotesk and Inter
   └─ app\src\main\res\font\     bundled Space Grotesk + Inter variable fonts
```

## Design

The UI follows **`android/DESIGN.md`**: dark tokens (`#0A0C10` background, `#161920` surface, `#5B8CFF` primary, `#FF9763` warm accent, semantic Sleep/Shut down/Restart/Lock gradients), plus **Light** and **Pure black** palettes, **Space Grotesk** headings with **Inter** body text (SIL OFL, bundled), a minor-third type scale, a PC hero deck with a live stat band, a numbered command bento led by Sleep, a blueprint-grid backdrop and a ghost-numeral onboarding stage. Widgets, tiles, the launcher icon and the web status page use the same tokens.

The base design system was assembled with [Made Good Designs](https://madegooddesigns.com)' free tools (Color Palette Generator, Color Scale Generator, Space Grotesk font pairing, Type Scale Generator, Contrast Checker, DESIGN.md Generator). The 2026 redesign took composition references from [Inspo](https://inspomcp.dev) and [Frontpages](https://frontpages.dev) (see `android/DESIGN.md`); palette and typefaces are unchanged. All text/icon pairs pass WCAG AA; ratios are in `android/DESIGN.md`.

## 1. Set up the PC (one time)

1. Double-click **`pc\setup_pc.bat`** and allow the administrator prompt (only for firewall rules).
   - With `PowerMote.exe` next to it (it is), that gets registered: `HKCU\…\Run\PowerMote` → `"…\PowerMote.exe" --quiet --tray`. No Python needed on the PC. Otherwise it falls back to `pythonw.exe pc_server.py --quiet`.
   - Adds firewall rules **TCP 8765** and **UDP 8766** on private networks; starts the server hidden now and at every login; logs to `pc\pc_server.log`.
2. A **PowerMote tray icon** appears while running: right-click for **Open status page**, **Open log file**, **Exit PowerMote**; double-click opens the status page.

```bat
pc\setup_pc.bat status       :: what is installed
pc\setup_pc.bat uninstall    :: remove autostart + firewall rules
pc\setup_pc.bat tailscale    :: allow TCP 8765 on all profiles for Tailscale + print the 100.x IP
```

- **Address, token, pairing code:** open **http://127.0.0.1:8765/** on the PC (localhost only), read the console from `start_server.bat`, or `pc\pc_server.log`. The status page also lists pending timers, schedules, scenes, custom buttons, upload folder, version and MAC.

### Keep it reachable at the lock / sign-in screen

`setup_pc.bat` starts the server when **you sign in**. To keep it reachable **before anyone signs in** too (after a reboot, at the lock / sign-in screen):

1. Double-click **`pc\setup_lock_screen.bat`** once and approve the administrator prompt. It registers the Scheduled Task **PowerMote** → `PowerMote.exe --supervisor` (as SYSTEM, at startup, no time limit, restarts on failure).
2. While nobody is signed in, the boot server answers for Sleep, Hibernate, Shut down, Restart, timers, schedules, file drop, webhooks, stats, pairing and Wake-on-LAN (it runs as SYSTEM, so no tray icon yet).
3. As soon as you sign in, the tray app takes the port over automatically (`Handing the port over to the user-session app` in `pc_server.log`), so Lock, Send to PC, custom buttons and the tray icon work in your desktop session. If you sign out again, the boot server comes back.
4. Remove the boot task any time with `pc\setup_lock_screen.bat remove`.

While nobody is signed in there is no desktop session, so desktop-only actions (Lock, Send to PC clipboard/open link, custom GUI buttons) wait until you sign in; everything else works. The token, pairing code and app settings stay the same. A pending timer and **Skip next** carry over when the tray app takes the port over, and a schedule that already fired does not run twice.

## 2. Install the app

Download the latest `PowerMote-android-1.4-debug.apk` from [Releases](https://github.com/anwaar-ansari/powermote/releases), copy it to the phone and open it (allow installing unknown apps), or `adb install PowerMote-android-1.4-debug.apk`. Debug-signed (fine for sideloading).

On first launch a **3-step onboarding** explains the setup; then you land on **Connect your PC**.

## 3. Connect to the PC

Phone and PC on the same Wi-Fi/LAN (PC on Ethernet to the same router is fine).

**Fast:** *Find my PC on Wi-Fi* → pick the PC → type the **6-digit pairing code** from `http://127.0.0.1:8765/` → **Pair**.
**Manual:** enter address, port, token → **Test connection** → **Save & connect**.

Settings also has a **Connection doctor**: one tap checks the address, ping latency, token, server version, quick PC status (battery/uptime), LAN discovery and Tailscale hints; **Copy report** copies a text summary for sharing.

## 4. What's in the app

- **PC hero deck:** PC name in display type, address (plus a live Battery / Uptime / Schedules band while online), Online/Offline pill, signal arcs and refresh.
- **Main buttons (bento):** featured **Sleep** tile beside **Lock**, with **Shut down** and **Restart** below — each confirms first.
- **Tools row (scrolls sideways):**
  - **Timer** — Sleep, Hibernate, Shut down or Restart after 15 / 30 / 60 / 120 min. The pending banner counts down live, and a notification counts down with a **Cancel** button (Android 13+ asks for notification permission once).
  - **Wake PC** — Wake-on-LAN (shown once the MAC is known).
  - **Send to PC** — open a link in the PC browser or copy text to the PC clipboard; sharing text/links from any app's share sheet opens this screen pre-filled.
  - **Drop file** — pick **one or more files**; they upload in the background via WorkManager (progress + result notifications, automatic retry on network errors) to `Downloads\PowerMote` on the PC (200 MB per file, duplicates get ` (1)`, ` (2)`…). Safe to leave the app.
  - **PC stats** — battery, uptime, CPU, RAM, disk, user, last action.
  - **Hibernate**, **Sign out**, **Monitor off**.
- **Media bar:** play/pause, next, previous, volume up/down, mute (global media keys).
- **Scenes** — one-tap routines from the PC config. Each card shows its steps (e.g. *Lock → Monitor off*) and asks once before running all steps in order.
- **Schedules** — recurring actions from the config, with **Skip next**.
- **On your PC** — custom buttons from the config, each confirmed.
- **Appearance** (settings): System / Light / Dark / Pure black.
- **Ask before Sleep** (settings): off = Sleep sends immediately, other actions still confirm.
- **Quick Settings tiles:** **Sleep PC**, **Lock PC**, and a **smart PowerMote tile** that pings the PC and becomes **Sleep PC** when online or **Wake PC** when offline.
- **Widgets:** 2×1 (Sleep, Shut down) and 2×2 (Sleep, Shut down, Restart, Lock), both with a live status line (`Online · 87% charging · up 2d 4h`) refreshed when the app pings and every 30 minutes. Taps send that action right away (from the unlocked home screen).
- **Deep links / automation:** `powermote://sleep`, `…/shutdown`, `…/restart`, `…/hibernate`, `…/lock`, `…/signout`, `…/monitoroff`, `…/timer`, `…/wake` — each opens the matching confirmation/timer dialog (never silent). Works from Tasker/MacroDroid, QR codes or an NFC sticker (`powermote://sleep` programmed with any NFC writer app).

## 5. Remote access: Tailscale, HTTPS, tunnels

Install [Tailscale](https://tailscale.com/download) on PC and phone and sign in to the same tailnet.

**A. Plain Tailscale IP (HTTP 8765):** run `pc\setup_pc.bat tailscale` once, then enter the PC's `100.x.y.z` address, port `8765`, token; leave **Use HTTPS** off. Discovery & Wake-on-LAN are LAN-only.

**B. Tailscale Serve (HTTPS, recommended):** `tailscale serve --bg 8765` on the PC; in settings use host `<pc>.<tailnet>.ts.net`, port `443`, **Use HTTPS** on, token. Traffic stays in your tailnet with a real certificate.

**Other tunnels / reverse proxies:** enable **Use HTTPS**, set port (443), optional **URL path** if served under a sub-path, and point the tunnel at `http://127.0.0.1:8765`. Use a real certificate (the app trusts the phone's certificate store; Cloudflare Access service tokens are not supported). Direct HTTPS: `pc_server.py --tls-cert cert.pem --tls-key key.pem`.

## 6. Voice assistants, IFTTT & Home Assistant (webhooks)

Add `"webhookKey": "a-long-random-secret"` to `pc_server_config.json` (e.g. generate one with `python -c "import secrets;print(secrets.token_urlsafe(24))"`). Then call, through your HTTPS tunnel:

```
GET https://<your-tunnel>/webhook?key=<webhookKey>&action=sleep
GET https://<your-tunnel>/webhook?key=<webhookKey>&action=shutdown
GET https://<your-tunnel>/webhook?key=<webhookKey>&action=sleep&delaySeconds=1800
GET https://<your-tunnel>/webhook?key=<webhookKey>&action=cancel
```

- **actions:** any normal action (`sleep`, `hibernate`, `shutdown`, `restart`, `signout`, `lock`, `monitoroff`, `media_*`, `volume_*`) plus `cancel`; `delaySeconds` works for sleep/hibernate/shutdown/restart.
- **IFTTT:** Webhooks → Make a web request (GET) to the URL. **Google Home:** add an IFTTT "Say a phrase with a Ingredient → Webhooks" applet (e.g. "Hey Google, turn off my PC"). **Home Assistant:**
  ```yaml
  rest_command:
    powermote_sleep:
      url: "https://<your-tunnel>/webhook?key=<webhookKey>&action=sleep"
  ```
- Without a tunnel the webhook only works on your LAN (plain HTTP). Wrong keys get 403 + 0.5 s delay; no webhookKey = 403 disabled.
- **Linux/macOS:** `pc/install_linux.sh` (systemd --user) and `pc/install_macos.sh` (LaunchAgent) are included but untested here; macOS has no tray icon, Linux/Wayland power commands can need extra permissions.

## 7. Configuration (`pc\pc_server_config.json`)

```json
{
  "token": "your-token-stays-here",
  "webhookKey": "a-long-random-secret",
  "uploadDir": "C:\\Users\\you\\Downloads\\PowerMote",
  "mac": "AA:BB:CC:DD:EE:FF",
  "commands": {
    "Open Notepad": "notepad.exe",
    "Open Downloads": "explorer.exe \"%USERPROFILE%\\Downloads\""
  },
  "scenes": [
    { "id": "movie", "label": "Movie night", "steps": ["media_play_pause", "lock", "monitoroff"] },
    { "id": "goodnight", "label": "Good night", "steps": ["sleep"] }
  ],
  "schedules": [
    { "id": "night", "label": "Nightly sleep", "at": "23:30", "days": "daily", "action": "sleep" },
    { "id": "friday", "label": "Friday shutdown", "at": "19:00", "days": ["fri"], "action": "shutdown" }
  ]
}
```

- `commands`, `scenes`, `schedules` and `webhookKey` are re-read on every use — **no server restart needed**.
- **commands:** up to 24 named buttons (≤ 40 chars), run via `cmd.exe` on the PC; the phone can only request them by name.
- **scenes:** up to 12; each has 1–10 action steps from the built-in action list (power, media and volume actions; custom commands are not allowed inside scenes). Steps run 0.7 s apart after the confirmation dialog. Unknown/invalid steps are skipped when the config loads.
- **schedules:** up to 20; `at` HH:MM local, `days` = `daily` / `weekdays` / `weekends` / list like `["mon","wed","fri"]`. Missed by > 2 min = skipped; **Skip next** postpones one occurrence. Fired runs and skips are remembered in `scheduler_state.json` so they survive the boot→login hand-off and restarts.
- `uploadDir` default `Downloads\PowerMote`; `mac` overrides Wake-on-LAN detection.

## Protocol (API version 3, server 1.4)

Every request except `/pair`, `/webhook` and the localhost status page needs `X-Auth-Token: <token>`.

| Request | Body | Response / effect |
| --- | --- | --- |
| `GET /ping` | — | `ok`, `apiVersion`, `serverVersion`, `hostname`, `os`, `mac`, `actions`, `customActions`, `pending`, `schedules`, `scenes`, `uptimeSeconds`, `batteryPercent`, `batteryPlugged` |
| `GET /stats` | — | Full snapshot: user, CPU load, memory, system disk, battery, last action |
| `POST /action` | `{"action":"sleep"}` (+ hibernate, shutdown, restart, signout, lock, monitoroff, media_play_pause, media_next, media_previous, volume_up, volume_down, volume_mute, custom run) | Runs 0.6 s after replying; `delaySeconds` for sleep/hibernate/shutdown/restart; `cancel` clears pending + `shutdown /a` |
| `POST /scene` | `{"id":"movie"}` | `{"ok":true,"action":"scene","id":…,"label":…,"steps":[…],"message":"Running scene: …"}`; steps run in order |
| `POST /schedules/skip` | `{"id":"night"}` | Skips next occurrence, returns following `nextRunAt` |
| `POST /clipboard` | `{"text":"…"}` (≤ 8000 chars) | Copies to PC clipboard |
| `POST /open` | `{"url":"https://…"}` | Opens in PC default browser (http/https only) |
| `POST /upload?name=<file>` | Raw bytes, Content-Length ≤ 200 MB | Saves to upload folder |
| `POST /pair` | `{"code":"123456"}` (no token) | Returns token + info; 401 wrong code, 429 lockout after 5 tries / 10 min |
| `GET /webhook?key=…&action=…[&delaySeconds=N]` (also POST) | — | Webhook trigger, authorised by `webhookKey` in config |
| `GET /` | — | Status page (127.0.0.1 only) |
| UDP 8766 broadcast | `POWERMOTE_DISCOVER_V1` | Discovery reply JSON |

Errors: `{"ok":false,"error":"…"}` with 400/401/403/404/413/429/500.

## Security notes

- LAN traffic is plain **HTTP**; token in `X-Auth-Token`. Use only trusted networks, or Tailscale / HTTPS. Never port-forward 8765 directly.
- Token compared in constant time; wrong token = 0.5 s delay. Pairing code: random 6 digits per run, 5 wrong tries → 10 min lockout. Webhook key: separate from token, query param — use a long random key and HTTPS only.
- Uploads: sanitized filenames, 200 MB cap, `Downloads\PowerMote` (or `uploadDir`). `/open` only http/https. Scenes/commands only run what the PC's own config defines.
- App components: widget action receiver and notification-cancel receiver are **not exported**; tiles require `BIND_QUICK_SETTINGS_TILE`; background uploads run as a `dataSync` foreground service via WorkManager. In-app buttons, deep links, shortcuts and scenes confirm first (except Sleep when *Ask before Sleep* is off). Widgets and Quick Settings tiles are explicit one-tap controls and act immediately, and scenes confirm once.
- The token is kept in private SharedPreferences (not Keystore-encrypted; app lock not implemented). Android cloud backup and device transfer are disabled for the app's preferences, so the token is not copied into backups.

## Troubleshooting

| Symptom | Check |
| --- | --- |
| Discovery finds nothing | LAN only; same Wi-Fi/non-guest network; UDP 8766 allowed (`setup_pc.bat`); over VPN/Tailscale type the address instead. |
| *Could not reach…* | Server running (tray icon / status page)? TCP 8765 allowed? Tailscale connected + `setup_pc.bat tailscale` for plain 100.x. |
| *Wrong token* / *Wrong pairing code* | Copy again from `http://127.0.0.1:8765/`; pairing code changes every restart. |
| Too many wrong codes | Wait 10 minutes. |
| Webhook returns 403 | `webhookKey` missing/wrong, or tunnel not pointing at `http://127.0.0.1:8765`. |
| Drop file seems stuck | Check the upload notification / allow notifications for PowerMote; WorkManager retries network failures 3 times; server must be reachable from the phone (LAN or tunnel). |
| Widget status stale | It refreshes when the app pings and every 30 min; tap refresh in the app or reopen the widget picker. |
| Tray icon missing | Is PowerMote.exe running? Check `pc_server.log`; headless sessions may not show a tray (use `start_server.bat`). |
| Smart tile says offline | It pings the saved PC when the panel opens; if PC is asleep/off, tapping sends Wake-on-LAN (needs saved MAC). |
| Timer notification no countdown | Android 13+: allow notifications for PowerMote. |
| Wake PC / Sleep / Monitor off not working | See earlier checklist: WoL in BIOS + adapter settings; `powercfg /a` for Sleep; Monitor off needs an interactive session. |

## Tested / status

**Beta.** Feedback and bug reports are welcome via GitHub Issues; see [CONTRIBUTING.md](CONTRIBUTING.md) and [SECURITY.md](SECURITY.md).

- In this environment: **93 Python tests** pass; **74 Android JVM tests** pass (44 client/helpers, 4 discovery, 16 Compose UI on Robolectric, 3 widget, 6 status helpers, 1 live integration against `pc_server.py` dry-run with temp upload folder); lint 0 errors.
- `PowerMote.exe` is rebuilt with PyInstaller 6.22.3 from the same server source; the server ran in dry-run tray mode during testing.
- **Lock-screen boot mode:** the supervisor was exercised with a simulated "nobody signed in" run (boot server starts, user-session instance hands over the port within ~4 s, old boot child exits, killing the user instance makes the supervisor restart the boot server). `setup_lock_screen.bat` registered the `PowerMote` boot task on the development PC and the supervisor was confirmed running as SYSTEM in session 0; a full reboot was not performed in the test session. Pending timers, `Skip next` and fired-schedule bookkeeping are persisted in `pending_action.json` / `scheduler_state.json` so they survive the boot→login hand-off (covered by Python tests); the supervisor clears stale hand-off files. Session-0 desktop hand-off (`CreateProcessAsUser` for lock/clipboard/custom buttons when the fallback boot server is serving after a crash) uses a `MAXIMUM_ALLOWED` duplicated user token with a normal-subprocess fallback and has not been exercised on a locked desktop.
- **Not exercised here:** no physical phone/emulator (APK not run on a device); real sleep/shutdown/clipboard/browser never executed by tests; WorkManager uploads were compile-checked and their HTTP layer unit-tested, but no background upload was run on a device; tray menu clicks, Light/Pure-black themes, and the lock-screen boot path were not visually inspected on a phone/locked desktop (UI tests run with the Compose runtime; Home/Onboarding/Settings were rendered under Robolectric for the redesign); webhook/Linux/macOS installers are untested on those OSes. `setup_pc.bat` was syntax-reviewed after fixing its hidden-start step but not re-run end-to-end on a fresh PC.
- The Wear OS tile idea is **not** included: the CMF Watch 2 Pro runs CMF OS, not Wear OS. Use the phone's Quick Settings tile, the home-screen widget, or an NFC sticker with `powermote://sleep` instead.

## Build from source

Requirements: JDK 17, Android SDK platform 36 + build-tools 37.0.0 (`ANDROID_HOME` set).

```powershell
cd android
.\gradlew.bat assembleDebug        # -> app\build\outputs\apk\debug\app-debug.apk
.\gradlew.bat testDebugUnitTest    # 74 tests
.\gradlew.bat lintDebug

cd ..\pc
python -m unittest -v test_pc_server   # 93 tests, dry-run only
.\build_exe.bat                        # rebuild PowerMote.exe
```
