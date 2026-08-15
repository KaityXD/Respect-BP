#!/bin/sh
# One-time Cloudflare Tunnel setup for the Respect auth server.
# usage: ./scripts/tunnel.sh auth.yourdomain.com
set -e

DOMAIN="${1:?usage: ./scripts/tunnel.sh <your-subdomain.yourdomain.com>}"
CF="$HOME/.local/bin/cloudflared"

echo "[1/4] logging in to cloudflare (opens browser)…"
$CF tunnel login

echo "[2/4] creating tunnel 'respect-auth'…"
$CF tunnel create respect-auth

echo "[3/4] routing dns for $DOMAIN…"
$CF tunnel route dns respect-auth "$DOMAIN"

UUID=$($CF tunnel list | awk '$2=="respect-auth"{print $1}')
if [ -z "$UUID" ]; then
    echo "could not find tunnel id — run: cloudflared tunnel list"
    exit 1
fi

echo "[4/4] writing config for tunnel $UUID…"
mkdir -p "$HOME/.cloudflared"
cat > "$HOME/.cloudflared/config.yml" <<EOF
tunnel: $UUID
credentials-file: $HOME/.cloudflared/$UUID.json
ingress:
  - hostname: $DOMAIN
    service: http://localhost:18443
  - service: http_status:404
EOF

echo
echo "done. start the tunnel with:"
echo "  $CF tunnel run respect-auth"
echo
echo "then test: curl https://$DOMAIN/api/health"
