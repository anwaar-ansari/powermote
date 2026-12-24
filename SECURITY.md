# Security policy

PowerMote is a local-network remote control for your own PC. It is a small
self-hosted tool, not an internet-facing service.

## Reporting a vulnerability

Please **do not open a public issue** for security problems.

Use GitHub's private vulnerability reporting on this repository:
**Security → Report a vulnerability**. Include the affected version, the
steps to reproduce, and what an attacker could do. This is a spare-time
project, so expect a best-effort reply rather than a fixed SLA.

## Supported versions

Only the latest `main` and the latest release are supported.

## Threat model (what the design assumes)

- **Trusted network by default.** The phone and PC talk over plain HTTP on
  your LAN (port 8765) or over a tunnel you choose (Tailscale, HTTPS reverse
  proxy). Anyone who can watch that traffic or reach the PC's port can try the
  API. Use Tailscale / HTTPS for anything outside a trusted home network and
  never port-forward 8765 on your router.
- **Shared secrets, not accounts.** The phone holds a token, sent in the
  `X-Auth-Token` header and compared in constant time. Pairing uses a random
  6-digit code per server run (5 wrong codes = 10-minute lockout). Webhooks use
  a separate `webhookKey` in the query string (use only with HTTPS).
- **Limited actions.** The server runs only built-in actions plus commands,
  scenes and schedules that are defined in `pc_server_config.json` on the PC.
  The phone can request a custom button by name, never send arbitrary
  commands. `/open` accepts only http/https URLs; `/upload` sanitizes filenames
  and caps files at 200 MB.
- **Local-only extras.** The status page (`/`) is answered only to
  `127.0.0.1`. LAN discovery is a UDP broadcast reply on port 8766.
- **Secrets at rest are not hardened yet.** The token is stored in the app's
  private SharedPreferences, not in Android Keystore, and there is no app lock
  or biometric gate. Android backup and device transfer are disabled for the
  app (see `PRIVACY.md`). Treat a rooted/compromised phone as having the token.
- **Release artifacts are not signed with a paid certificate.** The APK is
  debug-signed and `PowerMote.exe` is an unsigned PyInstaller build; verify
  checksums from the release page. Do not run released binaries where you
  would not run code from a stranger.

## Never commit

`pc_server_config.json`, logs, signing keys, keystores, local properties or
tokens. They are listed in `.gitignore`; if a secret was ever committed or
shared, rotate it (delete the config file on the PC to generate a new token,
and change `webhookKey`). Local server state (`pending_action.json`,
`scheduler_state.json`, heartbeat / hand-off files) is ignored too.
