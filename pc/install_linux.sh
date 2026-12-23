#!/usr/bin/env bash
# PowerMote server for Linux: installs a systemd --user service (not tested in CI).
set -euo pipefail
DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
UNIT="$HOME/.config/systemd/user/powermote.service"
mkdir -p "$(dirname "$UNIT")"
cat > "$UNIT" <<EOF
[Unit]
Description=PowerMote PC server
After=network-online.target

[Service]
ExecStart=/usr/bin/env python3 "$DIR/pc_server.py" --quiet
WorkingDirectory=$DIR
Restart=on-failure

[Install]
WantedBy=default.target
EOF
systemctl --user daemon-reload
systemctl --user enable --now powermote.service
echo "PowerMote installed as a user service. Status page: http://127.0.0.1:8765/"
echo "Open the firewall for your LAN:"
echo "  ufw:       sudo ufw allow 8765/tcp && sudo ufw allow 8766/udp"
echo "  firewalld: sudo firewall-cmd --permanent --add-port=8765/tcp --add-port=8766/udp && sudo firewall-cmd --reload"
echo "Remove with: systemctl --user disable --now powermote.service && rm \"$UNIT\""
