# Respect Server & Bot Deployment Guide

Production deployment guide for the Respect Auth Server and Discord Sentinel Bot.

---

## 🚀 Quick Start (1-Command Deploy)

Choose the deployment method that fits your environment:

### Method A: One-Click Deploy Script
```bash
./deploy.sh
```
Automatically checks dependencies, installs Deno and Python virtual environment if missing, generates secure cryptographic secrets, and starts background services in `tmux`.

### Method B: Docker Compose (Recommended for VPS)
```bash
cd server
docker compose up -d --build
```
Runs the containerized Deno Auth Server and Python Discord Bot with persistent storage for `./data` and `./modules`, automated restarts, and built-in health checks.

### Method C: Systemd Daemons (Linux System Services)
```bash
./deploy.sh --systemd
```
Configures background user services (`respect-auth.service` and `respect-bot.service`) that automatically boot on system startup and restart on failure.

---

## ⚙️ Configuration (`server/config.json`)

```json
{
  "port": 18443,
  "publicUrl": "https://auth.yourdomain.com",
  "ed25519": {
    "publicKey": "<base64url-public-key>",
    "privateKey": "<base64url-private-key>"
  },
  "moduleMasterKey": "<32-byte-master-key>",
  "adminToken": "<secure-random-hex-token>",
  "auth": {
    "sessionHours": 12,
    "heartbeatSeconds": 60,
    "offlineGraceHours": 48,
    "requireDiscordClaim": false,
    "singleSession": false
  },
  "rateLimit": {
    "loginPerWindow": 5,
    "windowSeconds": 300
  },
  "discord": {
    "enabled": true,
    "botToken": "DISCORD_BOT_TOKEN",
    "guildId": "DISCORD_GUILD_ID",
    "adminRoleId": "ADMIN_ROLE_ID",
    "buyerRoleId": "BUYER_ROLE_ID",
    "adminUserIds": [],
    "buildChannelId": "CHANNEL_ID",
    "buildWebhookUrl": "https://discord.com/api/webhooks/...",
    "authWebhookUrl": "https://discord.com/api/webhooks/...",
    "alertWebhookUrl": "https://discord.com/api/webhooks/...",
    "auditWebhookUrl": "https://discord.com/api/webhooks/..."
  },
  "botApiUrl": "http://127.0.0.1:18443",
  "tlsPin": "<sha256-spki-pin>"
}
```

---

## 🔔 Discord Webhook Sentinel Integration

The server dispatches real-time security and operational events to Discord webhooks:

| Webhook Setting | Event Type | Description |
| :--- | :--- | :--- |
| `authWebhookUrl` | **Login & Registrations** | Successful logins, new account registrations, store purchases |
| `alertWebhookUrl` | **Security Alerts** | Rate limit violations, invalid credentials, HWID mismatch, ban hits |
| `auditWebhookUrl` | **Administrative Actions** | Key generation, key revocation, HWID resets, user bans |
| `buildWebhookUrl` | **Build Releases** | New client jar notifications and uploads |

---

## 🌐 Reverse Proxy (TLS + SPKI Pinning)

### Caddy (`Caddyfile`):
```caddy
auth.yourdomain.com {
    reverse_proxy 127.0.0.1:18443
}
```

### Generate SPKI Pin for Client Build:
```bash
~/.deno/bin/deno run --allow-net server/scripts/spki-pin.ts https://auth.yourdomain.com
```

Bake secrets into client jar:
```bash
JAVA_HOME=~/.local/share/jdks/jdk-25.0.4.1+1 ./build.sh
```
