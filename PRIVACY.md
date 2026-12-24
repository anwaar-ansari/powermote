# Privacy policy — PowerMote

_Last updated: 24 December 2026_

PowerMote is a local-first remote control for your own computer. **The
developer does not collect, receive, sell or share any personal data.**
There are no accounts, no analytics, no advertising SDKs and no crash
reporting SDK in the app or the PC server.

## What the app stores on your phone

Kept in the app's private storage on your device only:

- the PC's address, port, token and MAC address that you enter or pair;
- the last known names of your custom PC buttons and scenes;
- your preferences (theme, "Ask before Sleep", last widget status text).

Clearing the app's data or uninstalling removes them. Android cloud backup and
device-to-device transfer are disabled for the app's preferences, so the token
is not copied into backups. The token is not currently encrypted with Android
Keystore (see SECURITY.md).

## Data the app sends, and where

Everything goes **directly between your phone and your own PC** (or through a
network tunnel you configure, such as Tailscale):

- connection checks and PC status requests (`/ping`, `/stats`);
- the actions you confirm (sleep, shutdown, restart, lock, …) and scenes;
- links or text you choose to send with **Send to PC**;
- files you choose to upload with **Drop file** (saved in `Downloads\PowerMote`
  on your PC by default);
- LAN discovery broadcasts used by **Find my PC on Wi-Fi**.

Nothing is routed through a server run by the developer.

## What the PC server stores on your PC

- `pc_server_config.json` — your token, optional webhook key, optional custom
  commands, scenes and schedules (created by you / the server on your PC);
- `pc_server.log` — local log of actions and connecting client IP addresses;
- `pending_action.json` and `scheduler_state.json` — local bookkeeping for a
  pending timer, skipped occurrences and already-run schedules (so they survive
  a sign-in hand-off or restart); the pending file includes the client address
  only so the log line keeps its source;
- optional lock-screen state files (`system_child.heartbeat`, `handoff.request`);
- uploaded files in the upload folder.

You control these files and can delete them at any time.

## Permissions on Android and why they are needed

| Permission | Purpose |
| --- | --- |
| Internet | Talk to your PC on your network / chosen tunnel |
| Wi-Fi state + change Wi-Fi multicast state | Reliable local-network discovery replies |
| Notifications | Scheduled-action reminder with Cancel, upload progress and results |
| Foreground service (data sync) | Keep file uploads running while you use other apps |

## Third parties

- **Tailscale** is optional. If you use it for remote access, Tailscale's own
  privacy policy applies to its network service.
- The app bundles the Space Grotesk and Inter fonts (SIL OFL) and uses
  AndroidX libraries; none of them sends data to the developer.

## Children

PowerMote is a general-purpose utility and is not directed at children.

## Changes and contact

Changes to this policy will appear in this file in the repository. Questions
or concerns: open a non-sensitive issue on the GitHub repository (or use
private vulnerability reporting for security matters).
