#!/usr/bin/env bash
# PowerMote server for macOS: installs a LaunchAgent (not tested in CI; tray icon is Windows-only).
set -euo pipefail
DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PLIST="$HOME/Library/LaunchAgents/com.powermote.server.plist"
mkdir -p "$(dirname "$PLIST")"
cat > "$PLIST" <<EOF
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0"><dict>
  <key>Label</key><string>com.powermote.server</string>
  <key>ProgramArguments</key><array>
    <string>/usr/bin/env</string><string>python3</string>
    <string>$DIR/pc_server.py</string><string>--quiet</string>
  </array>
  <key>WorkingDirectory</key><string>$DIR</string>
  <key>RunAtLoad</key><true/>
  <key>KeepAlive</key><true/>
  <key>StandardOutPath</key><string>$DIR/pc_server.log</string>
  <key>StandardErrorPath</key><string>$DIR/pc_server.log</string>
</dict></plist>
EOF
launchctl unload "$PLIST" 2>/dev/null || true
launchctl load "$PLIST"
echo "PowerMote LaunchAgent loaded. Status page: http://127.0.0.1:8765/"
echo "macOS may ask to allow incoming connections for python3; allow on private networks."
echo "Remove with: launchctl unload \"$PLIST\" && rm \"$PLIST\""
