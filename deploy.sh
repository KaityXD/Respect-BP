#!/usr/bin/env bash
set -eo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SERVER_DIR="${ROOT}/server"
CONFIG_FILE="${SERVER_DIR}/config.json"

export PATH="${HOME}/.deno/bin:${HOME}/.local/bin:${PATH}"

C_RESET='\033[0m'
C_BOLD='\033[1m'
C_GREEN='\033[0;32m'
C_YELLOW='\033[0;33m'
C_BLUE='\033[0;34m'
C_CYAN='\033[0;36m'
C_RED='\033[0;31m'

log_info() { echo -e " ${C_CYAN}ℹ${C_RESET}  $1"; }
log_ok()   { echo -e " ${C_GREEN}✔${C_RESET}  $1"; }
log_warn() { echo -e " ${C_YELLOW}⚠${C_RESET}  $1"; }
log_err()  { echo -e " ${C_RED}✖${C_RESET}  $1" >&2; }
log_step() { echo -e " ${C_BOLD}${C_BLUE}==>${C_RESET} ${C_BOLD}$1${C_RESET}"; }

MODE="tmux"

while [[ $# -gt 0 ]]; do
    case "$1" in
        --docker) MODE="docker"; shift ;;
        --systemd) MODE="systemd"; shift ;;
        --tmux) MODE="tmux"; shift ;;
        --help|-h)
            echo "Usage: ./deploy.sh [OPTIONS]"
            echo "  --docker    Deploy using Docker Compose"
            echo "  --systemd   Deploy as systemd background services"
            echo "  --tmux      Deploy in background tmux session (default)"
            exit 0
            ;;
        *)
            echo "Unknown option: $1" >&2
            exit 1
            ;;
    esac
done

echo -e "${C_BOLD}================================================================${C_RESET}"
echo -e "${C_BOLD}           Respect Auth Server & Bot Deployment Manager         ${C_RESET}"
echo -e "${C_BOLD}================================================================${C_RESET}"

mkdir -p "${SERVER_DIR}/data" "${SERVER_DIR}/modules" "${SERVER_DIR}/logs"

if [[ ! -f "$CONFIG_FILE" ]]; then
    log_warn "config.json not found in server/ directory."
    log_step "Generating fresh configuration with cryptographic keys..."
    if command -v deno >/dev/null 2>&1 || [[ -x "${HOME}/.deno/bin/deno" ]]; then
        DENO_BIN="$(command -v deno 2>/dev/null || echo "${HOME}/.deno/bin/deno")"
        cd "${SERVER_DIR}"
        "$DENO_BIN" task gen-keys > "${CONFIG_FILE}" 2>/dev/null || true
        cd "${ROOT}"
    fi
    if [[ ! -f "$CONFIG_FILE" || ! -s "$CONFIG_FILE" ]]; then
        python3 -c '
import json, secrets, base64
print(json.dumps({
    "port": 18443,
    "publicUrl": "http://localhost:18443",
    "ed25519": {
        "publicKey": secrets.token_urlsafe(32),
        "privateKey": secrets.token_urlsafe(32)
    },
    "moduleMasterKey": secrets.token_urlsafe(32),
    "adminToken": secrets.token_hex(32),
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
        "enabled": False,
        "botToken": "",
        "guildId": "",
        "adminRoleId": "",
        "adminUserIds": [],
        "buildChannelId": "",
        "buildWebhookUrl": "",
        "authWebhookUrl": "",
        "alertWebhookUrl": "",
        "auditWebhookUrl": "",
        "buyerRoleId": ""
    },
    "botApiUrl": "http://127.0.0.1:18443",
    "tlsPin": ""
}, indent=2))' > "$CONFIG_FILE"
    fi
    log_ok "Generated default ${CONFIG_FILE}"
fi

if [[ "$MODE" == "docker" ]]; then
    log_step "Deploying with Docker Compose..."
    if ! command -v docker >/dev/null 2>&1; then
        log_err "Docker is not installed."
        exit 1
    fi
    cd "${SERVER_DIR}"
    if docker compose version >/dev/null 2>&1; then
        docker compose up -d --build
    else
        docker-compose up -d --build
    fi
    cd "${ROOT}"
    log_ok "Respect Auth Server & Bot deployed via Docker!"
    echo "Check status with: docker compose -f server/docker-compose.yml ps"
    exit 0
fi

if [[ "$MODE" == "systemd" ]]; then
    log_step "Configuring systemd user services..."
    mkdir -p "${HOME}/.config/systemd/user"

    DENO_BIN="$(command -v deno 2>/dev/null || echo "${HOME}/.deno/bin/deno")"
    if [[ ! -x "$DENO_BIN" ]]; then
        log_step "Installing Deno to ~/.deno/bin/deno..."
        curl -fsSL https://deno.land/install.sh | sh -s -- -y
        DENO_BIN="${HOME}/.deno/bin/deno"
    fi

    PY_BIN="${SERVER_DIR}/.venv/bin/python3"
    if [[ ! -x "$PY_BIN" ]]; then
        log_step "Setting up Python virtual environment..."
        python3 -m venv "${SERVER_DIR}/.venv"
        "${SERVER_DIR}/.venv/bin/pip" install --quiet -r "${SERVER_DIR}/requirements.txt"
    fi

    cat << EOF_SVC > "${HOME}/.config/systemd/user/respect-auth.service"
[Unit]
Description=Respect Auth Server
After=network.target

[Service]
Type=simple
WorkingDirectory=${SERVER_DIR}
ExecStart=${DENO_BIN} run --allow-net --allow-read --allow-write --allow-env --unstable-kv src/main.ts
Restart=always
RestartSec=5
StandardOutput=append:${SERVER_DIR}/logs/auth-server.log
StandardError=append:${SERVER_DIR}/logs/auth-server.log

[Install]
WantedBy=default.target
EOF_SVC

    cat << EOF_BOT > "${HOME}/.config/systemd/user/respect-bot.service"
[Unit]
Description=Respect Discord Bot
After=network.target respect-auth.service

[Service]
Type=simple
WorkingDirectory=${SERVER_DIR}
ExecStart=${PY_BIN} bot.py
Restart=always
RestartSec=5
StandardOutput=append:${SERVER_DIR}/logs/discord-bot.log
StandardError=append:${SERVER_DIR}/logs/discord-bot.log

[Install]
WantedBy=default.target
EOF_BOT

    systemctl --user daemon-reload
    systemctl --user enable --now respect-auth.service
    systemctl --user enable --now respect-bot.service

    log_ok "Services enabled and started via systemd!"
    echo "Check server: systemctl --user status respect-auth.service"
    echo "Check bot:    systemctl --user status respect-bot.service"
    exit 0
fi

log_step "Preparing local dependencies..."

if ! command -v deno >/dev/null 2>&1 && [[ ! -x "${HOME}/.deno/bin/deno" ]]; then
    log_info "Installing Deno to ~/.deno/bin/deno..."
    curl -fsSL https://deno.land/install.sh | sh -s -- -y
fi

if [[ ! -d "${SERVER_DIR}/.venv" ]]; then
    log_info "Creating Python virtualenv at server/.venv..."
    python3 -m venv "${SERVER_DIR}/.venv"
    log_info "Installing requirements (py-cord)..."
    "${SERVER_DIR}/.venv/bin/pip" install --quiet -r "${SERVER_DIR}/requirements.txt"
fi

log_step "Launching services using ./auth.sh..."
"${ROOT}/auth.sh" start
"${ROOT}/auth.sh" status
log_ok "Deployment complete! Attach to console with: ./auth.sh attach"
