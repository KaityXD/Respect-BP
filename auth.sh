#!/usr/bin/env bash

set -eo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
if [[ -f "${SCRIPT_DIR}/server/src/main.ts" ]]; then
    WORKSPACE_ROOT="${SCRIPT_DIR}"
    SERVER_DIR="${SCRIPT_DIR}/server"
elif [[ -f "${SCRIPT_DIR}/src/main.ts" ]]; then
    SERVER_DIR="${SCRIPT_DIR}"
    WORKSPACE_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"
else
    WORKSPACE_ROOT="${SCRIPT_DIR}"
    SERVER_DIR="${SCRIPT_DIR}/server"
fi

CONFIG_FILE="${SERVER_DIR}/config.json"
LOG_DIR="${SERVER_DIR}/logs"
TMUX_SESSION="${TMUX_SESSION:-respect-auth}"

C_RESET='\033[0m'
C_BOLD='\033[1m'
C_DIM='\033[2m'
C_RED='\033[0;31m'
C_GREEN='\033[0;32m'
C_YELLOW='\033[0;33m'
C_BLUE='\033[0;34m'
C_MAGENTA='\033[0;35m'
C_CYAN='\033[0;36m'
C_WHITE='\033[1;37m'
C_BG_DARK='\033[48;5;236m'

log_info() {
    echo -e " ${C_CYAN}ℹ${C_RESET}  $1"
}

log_success() {
    echo -e " ${C_GREEN}✔${C_RESET}  $1"
}

log_warn() {
    echo -e " ${C_YELLOW}⚠${C_RESET}  $1"
}

log_error() {
    echo -e " ${C_RED}✖${C_RESET}  $1" >&2
}

log_step() {
    echo -e " ${C_BOLD}${C_BLUE}==>${C_RESET} ${C_BOLD}$1${C_RESET}"
}

get_config_port() {
    if [[ -f "$CONFIG_FILE" ]]; then
        grep -o '"port"[[:space:]]*:[[:space:]]*[0-9]*' "$CONFIG_FILE" | head -n 1 | grep -o '[0-9]*' || echo "18443"
    else
        echo "18443"
    fi
}

export PATH="${HOME}/.deno/bin:${HOME}/.local/bin:${PATH}"

get_deno_bin() {
    if command -v deno >/dev/null 2>&1; then
        command -v deno
    elif [[ -x "${HOME}/.deno/bin/deno" ]]; then
        echo "${HOME}/.deno/bin/deno"
    else
        echo "deno"
    fi
}

check_prerequisites() {
    local missing=()
    command -v tmux >/dev/null 2>&1 || missing+=("tmux")
    command -v python3 >/dev/null 2>&1 || missing+=("python3")

    if ! command -v deno >/dev/null 2>&1 && [[ ! -x "${HOME}/.deno/bin/deno" ]]; then
        log_info "Deno not found. Installing Deno automatically to ~/.deno/bin/deno..."
        curl -fsSL https://deno.land/install.sh | sh -s -- -y
        export PATH="${HOME}/.deno/bin:${PATH}"
    fi

    if [[ ${#missing[@]} -gt 0 ]]; then
        log_error "Missing required dependencies: ${missing[*]}"
        echo -e "Please install them to proceed."
        exit 1
    fi

    if [[ ! -d "${SERVER_DIR}/.venv" ]]; then
        log_info "Setting up Python virtual environment in ${SERVER_DIR}/.venv..."
        python3 -m venv "${SERVER_DIR}/.venv"
        "${SERVER_DIR}/.venv/bin/pip" install --quiet -r "${SERVER_DIR}/requirements.txt" || true
    fi

    mkdir -p "$LOG_DIR"
    mkdir -p "${SERVER_DIR}/data"
    mkdir -p "${SERVER_DIR}/modules"
}

session_exists() {
    tmux has-session -t "$TMUX_SESSION" 2>/dev/null
}

window_exists() {
    local window_name="$1"
    if ! session_exists; then
        return 1
    fi
    tmux list-windows -t "$TMUX_SESSION" -F "#{window_name}" 2>/dev/null | grep -qx "$window_name"
}

is_port_listening() {
    local port="$1"
    if command -v ss >/dev/null 2>&1; then
        ss -tulpn 2>/dev/null | grep -q ":${port} "
    elif command -v lsof >/dev/null 2>&1; then
        lsof -i ":${port}" >/dev/null 2>&1
    elif command -v fuser >/dev/null 2>&1; then
        fuser "${port}/tcp" >/dev/null 2>&1
    else
        return 1
    fi
}

is_server_running() {
    local port
    port="$(get_config_port)"
    if is_port_listening "$port"; then
        return 0
    fi
    if pgrep -f "deno.*src/main.ts" >/dev/null 2>&1; then
        return 0
    fi
    return 1
}

is_bot_running() {
    pgrep -f "python.*bot.py" >/dev/null 2>&1
}

is_tunnel_running() {
    pgrep -f "cloudflared.*(respect-auth|--url)" >/dev/null 2>&1
}

get_python_bin() {
    if [[ -x "${SERVER_DIR}/.venv/bin/python3" ]]; then
        echo "${SERVER_DIR}/.venv/bin/python3"
    elif [[ -x "${SERVER_DIR}/.venv/bin/python" ]]; then
        echo "${SERVER_DIR}/.venv/bin/python"
    else
        echo "python3"
    fi
}

get_cloudflared_bin() {
    if [[ -x "$HOME/.local/bin/cloudflared" ]]; then
        echo "$HOME/.local/bin/cloudflared"
    elif [[ -x "/usr/local/bin/cloudflared" ]]; then
        echo "/usr/local/bin/cloudflared"
    elif command -v cloudflared >/dev/null 2>&1; then
        command -v cloudflared
    else
        echo ""
    fi
}

update_config_public_url() {
    local url="$1"
    if [[ -f "$CONFIG_FILE" && -n "$url" ]]; then
        python3 -c "
import json
p = '${CONFIG_FILE}'
try:
    with open(p, 'r') as f:
        d = json.load(f)
    if d.get('publicUrl') != '${url}':
        d['publicUrl'] = '${url}'
        with open(p, 'w') as f:
            json.dump(d, f, indent=2)
except Exception:
    pass
" 2>/dev/null || true
    fi
}

start_server_window() {
    local port
    port="$(get_config_port)"
    local log_file="${LOG_DIR}/auth-server.log"

    if is_server_running; then
        log_warn "Auth server is already running (port ${port} is active)."
        return 0
    fi

    log_step "Starting Respect Auth Server on port ${port}..."

    local deno_bin
    deno_bin="$(get_deno_bin)"
    local start_cmd="\"${deno_bin}\" run --allow-net --allow-read --allow-write --allow-env --unstable-kv src/main.ts 2>&1 | tee -a \"${log_file}\""

    if ! session_exists; then
        tmux new-session -d -s "$TMUX_SESSION" -n "server" -c "$SERVER_DIR"
        tmux send-keys -t "${TMUX_SESSION}:server" "$start_cmd" C-m
    else
        if window_exists "server"; then
            tmux send-keys -t "${TMUX_SESSION}:server" C-c
            sleep 0.5
            tmux send-keys -t "${TMUX_SESSION}:server" "$start_cmd" C-m
        else
            tmux new-window -t "$TMUX_SESSION" -n "server" -c "$SERVER_DIR"
            tmux send-keys -t "${TMUX_SESSION}:server" "$start_cmd" C-m
        fi
    fi

    local attempts=0
    local max_attempts=15
    local ready=0

    while [[ $attempts -lt $max_attempts ]]; do
        sleep 0.5
        if curl -s "http://127.0.0.1:${port}/api/health" 2>/dev/null | grep -q '"ok":true'; then
            ready=1
            break
        fi
        attempts=$((attempts + 1))
    done

    if [[ $ready -eq 1 ]]; then
        log_success "Auth server is live at http://127.0.0.1:${port} (tmux window: ${C_BOLD}${TMUX_SESSION}:server${C_RESET})"
    else
        log_warn "Auth server started in tmux, but health check is taking longer than usual. Check logs with: ${C_CYAN}./auth.sh logs -s${C_RESET}"
    fi
}

start_bot_window() {
    local python_bin
    python_bin="$(get_python_bin)"
    local log_file="${LOG_DIR}/discord-bot.log"

    if is_bot_running; then
        log_warn "Discord bot is already running."
        return 0
    fi

    log_step "Starting Discord Bot..."

    local start_cmd="PYTHONUNBUFFERED=1 \"${python_bin}\" -u bot.py 2>&1 | tee -a \"${log_file}\""

    if ! session_exists; then
        tmux new-session -d -s "$TMUX_SESSION" -n "bot" -c "$SERVER_DIR"
        tmux send-keys -t "${TMUX_SESSION}:bot" "$start_cmd" C-m
    else
        if window_exists "bot"; then
            tmux send-keys -t "${TMUX_SESSION}:bot" C-c
            sleep 0.5
            tmux send-keys -t "${TMUX_SESSION}:bot" "$start_cmd" C-m
        else
            tmux new-window -t "$TMUX_SESSION" -n "bot" -c "$SERVER_DIR"
            tmux send-keys -t "${TMUX_SESSION}:bot" "$start_cmd" C-m
        fi
    fi

    sleep 1
    if is_bot_running; then
        log_success "Discord bot is running (tmux window: ${C_BOLD}${TMUX_SESSION}:bot${C_RESET})"
    else
        log_warn "Discord bot started in tmux. Check logs with: ${C_CYAN}./auth.sh logs -b${C_RESET}"
    fi
}

start_tunnel_window() {
    local cf_bin
    cf_bin="$(get_cloudflared_bin)"
    local log_file="${LOG_DIR}/tunnel.log"
    local port
    port="$(get_config_port)"

    if [[ -z "$cf_bin" ]]; then
        log_error "cloudflared binary not found in PATH or ~/.local/bin/cloudflared"
        return 1
    fi

    if is_tunnel_running; then
        log_warn "Cloudflare tunnel is already running."
        local cur_url=""
        if [[ -f "${SERVER_DIR}/tunnel-url.txt" ]]; then
            cur_url=$(head -n 1 "${SERVER_DIR}/tunnel-url.txt" | tr -d '\r\n')
        elif [[ -f "$log_file" ]]; then
            cur_url=$(grep -o 'https://[a-zA-Z0-9.-]*\.trycloudflare\.com' "$log_file" 2>/dev/null | tail -n 1 || true)
        fi
        if [[ -n "$cur_url" ]]; then
            echo "$cur_url" > "${SERVER_DIR}/tunnel-url.txt"
            update_config_public_url "$cur_url"
            log_info "Active tunnel URL: ${C_BOLD}${cur_url}${C_RESET}"
        fi
        return 0
    fi

    log_step "Starting Cloudflare Tunnel..."

    if [[ -f "$log_file" ]]; then
        cp "$log_file" "${log_file}.old" 2>/dev/null || true
        > "$log_file"
    fi
    rm -f "${SERVER_DIR}/tunnel-url.txt"

    local start_cmd
    if [[ -f "$HOME/.cloudflared/config.yml" || -f "/etc/cloudflared/config.yml" ]]; then
        start_cmd="\"${cf_bin}\" tunnel run respect-auth 2>&1 | tee -a \"${log_file}\""
    else
        start_cmd="\"${cf_bin}\" tunnel --url \"http://127.0.0.1:${port}\" --protocol http2 --no-autoupdate 2>&1 | tee -a \"${log_file}\""
    fi

    if ! session_exists; then
        tmux new-session -d -s "$TMUX_SESSION" -n "tunnel" -c "$SERVER_DIR"
        tmux send-keys -t "${TMUX_SESSION}:tunnel" "$start_cmd" C-m
    else
        if window_exists "tunnel"; then
            tmux send-keys -t "${TMUX_SESSION}:tunnel" C-c
            sleep 0.5
            tmux send-keys -t "${TMUX_SESSION}:tunnel" "$start_cmd" C-m
        else
            tmux new-window -t "$TMUX_SESSION" -n "tunnel" -c "$SERVER_DIR"
            tmux send-keys -t "${TMUX_SESSION}:tunnel" "$start_cmd" C-m
        fi
    fi

    local attempts=0
    local max_attempts=30
    local tunnel_url=""

    log_info "Waiting for Cloudflare tunnel URL..."
    while [[ $attempts -lt $max_attempts ]]; do
        sleep 1
        if [[ -f "$log_file" ]]; then
            tunnel_url=$(grep -o 'https://[a-zA-Z0-9.-]*\.trycloudflare\.com' "$log_file" 2>/dev/null | tail -n 1 || true)
            if [[ -n "$tunnel_url" ]]; then
                break
            fi
        fi
        attempts=$((attempts + 1))
    done

    if [[ -n "$tunnel_url" ]]; then
        echo "$tunnel_url" > "${SERVER_DIR}/tunnel-url.txt"
        update_config_public_url "$tunnel_url"
        log_success "Cloudflare tunnel is live at: ${C_BOLD}${C_GREEN}${tunnel_url}${C_RESET}"
        log_info "Updated publicUrl in ${CONFIG_FILE} to ${tunnel_url}"
    elif is_tunnel_running; then
        log_success "Cloudflare tunnel is running (tmux window: ${C_BOLD}${TMUX_SESSION}:tunnel${C_RESET})"
    else
        log_warn "Cloudflare tunnel started in tmux. Check logs with: ${C_CYAN}./auth.sh logs -t${C_RESET}"
    fi
}

stop_server_window() {
    log_step "Stopping Respect Auth Server..."
    local port
    port="$(get_config_port)"

    if window_exists "server"; then
        tmux send-keys -t "${TMUX_SESSION}:server" C-c
        sleep 1
        if is_server_running; then
            tmux send-keys -t "${TMUX_SESSION}:server" C-c
            sleep 1
        fi
        tmux kill-window -t "${TMUX_SESSION}:server" 2>/dev/null || true
    fi

    local pids
    pids=$(pgrep -f "deno.*src/main.ts" || true)
    if [[ -n "$pids" ]]; then
        kill $pids 2>/dev/null || true
        sleep 0.5
        kill -9 $pids 2>/dev/null || true
    fi

    if ! is_server_running; then
        log_success "Auth server stopped."
    else
        log_warn "Auth server may still be bound to port ${port}."
    fi

    if session_exists; then
        local win_count
        win_count=$(tmux list-windows -t "$TMUX_SESSION" 2>/dev/null | wc -l || echo 0)
        if [[ $win_count -eq 0 ]]; then
            tmux kill-session -t "$TMUX_SESSION" 2>/dev/null || true
        fi
    fi
}

stop_bot_window() {
    log_step "Stopping Discord Bot..."

    if window_exists "bot"; then
        tmux send-keys -t "${TMUX_SESSION}:bot" C-c
        sleep 1
        tmux kill-window -t "${TMUX_SESSION}:bot" 2>/dev/null || true
    fi

    local pids
    pids=$(pgrep -f "python.*bot.py" || true)
    if [[ -n "$pids" ]]; then
        kill $pids 2>/dev/null || true
        sleep 0.5
        kill -9 $pids 2>/dev/null || true
    fi

    if ! is_bot_running; then
        log_success "Discord bot stopped."
    else
        log_warn "Discord bot process is still stopping."
    fi

    if session_exists; then
        local win_count
        win_count=$(tmux list-windows -t "$TMUX_SESSION" 2>/dev/null | wc -l || echo 0)
        if [[ $win_count -eq 0 ]]; then
            tmux kill-session -t "$TMUX_SESSION" 2>/dev/null || true
        fi
    fi
}

stop_tunnel_window() {
    log_step "Stopping Cloudflare Tunnel..."

    if window_exists "tunnel"; then
        tmux send-keys -t "${TMUX_SESSION}:tunnel" C-c
        sleep 1
        tmux kill-window -t "${TMUX_SESSION}:tunnel" 2>/dev/null || true
    fi

    local pids
    pids=$(pgrep -f "cloudflared.*(respect-auth|--url)" || true)
    if [[ -n "$pids" ]]; then
        kill $pids 2>/dev/null || true
        sleep 0.5
        kill -9 $pids 2>/dev/null || true
    fi

    rm -f "${SERVER_DIR}/tunnel-url.txt"

    if ! is_tunnel_running; then
        log_success "Cloudflare tunnel stopped."
    else
        log_warn "Tunnel process is still stopping."
    fi

    if session_exists; then
        local win_count
        win_count=$(tmux list-windows -t "$TMUX_SESSION" 2>/dev/null | wc -l || echo 0)
        if [[ $win_count -eq 0 ]]; then
            tmux kill-session -t "$TMUX_SESSION" 2>/dev/null || true
        fi
    fi
}

stop_all() {
    log_step "Stopping all Respect services and tmux session '${TMUX_SESSION}'..."

    if session_exists; then
        local panes
        panes=$(tmux list-panes -s -t "$TMUX_SESSION" -F "#{pane_id}" 2>/dev/null || true)
        for pane in $panes; do
            tmux send-keys -t "$pane" C-c 2>/dev/null || true
        done
        sleep 1
        tmux kill-session -t "$TMUX_SESSION" 2>/dev/null || true
    fi

    pkill -f "deno.*src/main.ts" 2>/dev/null || true
    pkill -f "python.*bot.py" 2>/dev/null || true
    pkill -f "cloudflared.*(respect-auth|--url)" 2>/dev/null || true
    rm -f "${SERVER_DIR}/tunnel-url.txt"

    log_success "All services stopped."
}

show_status() {
    local port
    port="$(get_config_port)"

    echo -e "${C_BOLD}${C_WHITE}═══════════════════════════════════════════════════════════════════${C_RESET}"
    echo -e "${C_BOLD}${C_CYAN}  🤡 RESPECT AUTH & BOT SERVICE STATUS${C_RESET}"
    echo -e "${C_BOLD}${C_WHITE}═══════════════════════════════════════════════════════════════════${C_RESET}"

    if session_exists; then
        local windows
        windows=$(tmux list-windows -t "$TMUX_SESSION" -F "  • Window #{window_index}: #{window_name} (#{window_panes} panes, #{?window_active,active,inactive})" 2>/dev/null)
        echo -e " ${C_BOLD}Tmux Session:${C_RESET}     ${C_GREEN}● ACTIVE${C_RESET} (${TMUX_SESSION})"
        echo -e "${C_DIM}${windows}${C_RESET}"
    else
        echo -e " ${C_BOLD}Tmux Session:${C_RESET}     ${C_RED}○ INACTIVE${C_RESET} (${TMUX_SESSION})"
    fi
    echo

    echo -e " ${C_BOLD}[Auth Server (Deno)]${C_RESET}"
    local srv_pids
    srv_pids=$(pgrep -f "deno.*src/main.ts" | tr '\n' ' ' || true)
    if is_server_running; then
        echo -e "  Status:         ${C_GREEN}● RUNNING${C_RESET}"
        echo -e "  Port:           ${C_BOLD}${port}${C_RESET} (Listening)"
        if [[ -n "$srv_pids" ]]; then
            echo -e "  PID:            ${srv_pids}"
        fi

        local health_res
        health_res=$(curl -s --max-time 2 "http://127.0.0.1:${port}/api/health" 2>/dev/null || echo "")
        if [[ -n "$health_res" ]]; then
            echo -e "  Health Check:   ${C_GREEN}✔ HTTP 200 OK${C_RESET} ${C_DIM}${health_res}${C_RESET}"
        else
            echo -e "  Health Check:   ${C_YELLOW}⚠ No response on /api/health${C_RESET}"
        fi
    else
        echo -e "  Status:         ${C_RED}○ STOPPED${C_RESET}"
        echo -e "  Port:           ${port} (Closed)"
    fi
    echo

    echo -e " ${C_BOLD}[Discord Bot (Python py-cord)]${C_RESET}"
    local bot_pids
    bot_pids=$(pgrep -f "python.*bot.py" | tr '\n' ' ' || true)
    if is_bot_running; then
        echo -e "  Status:         ${C_GREEN}● RUNNING${C_RESET}"
        if [[ -n "$bot_pids" ]]; then
            echo -e "  PID:            ${bot_pids}"
        fi
    else
        echo -e "  Status:         ${C_RED}○ STOPPED${C_RESET}"
    fi
    echo

    echo -e " ${C_BOLD}[Cloudflare Tunnel (cloudflared)]${C_RESET}"
    local tun_pids
    tun_pids=$(pgrep -f "cloudflared.*(respect-auth|--url)" | tr '\n' ' ' || true)
    if is_tunnel_running; then
        echo -e "  Status:         ${C_GREEN}● RUNNING${C_RESET}"
        if [[ -n "$tun_pids" ]]; then
            echo -e "  PID:            ${tun_pids}"
        fi
        local cur_url=""
        if [[ -f "${SERVER_DIR}/tunnel-url.txt" ]]; then
            cur_url=$(head -n 1 "${SERVER_DIR}/tunnel-url.txt" | tr -d '\r\n')
        fi
        if [[ -z "$cur_url" && -f "$CONFIG_FILE" ]]; then
            cur_url=$(python3 -c "import json; print(json.load(open('$CONFIG_FILE')).get('publicUrl', ''))" 2>/dev/null || true)
        fi
        if [[ -n "$cur_url" ]]; then
            echo -e "  Public URL:     ${C_CYAN}${cur_url}${C_RESET}"
            local health
            health=$(curl -s -m 3 "${cur_url}/api/health" 2>/dev/null || true)
            if echo "$health" | grep -q '"ok":true'; then
                echo -e "  Public Check:   ${C_GREEN}✔ Reachable via Tunnel (HTTP 200 OK)${C_RESET}"
            else
                echo -e "  Public Check:   ${C_YELLOW}⚠ Not responding at public URL yet${C_RESET}"
            fi
        fi
    else
        echo -e "  Status:         ${C_RED}○ STOPPED${C_RESET}"
    fi

    echo -e "${C_BOLD}${C_WHITE}───────────────────────────────────────────────────────────────────${C_RESET}"
    echo -e " ${C_BOLD}Quick commands:${C_RESET}"
    echo -e "  Attach to tmux console:  ${C_CYAN}./auth.sh attach${C_RESET}"
    echo -e "  Start all services:      ${C_CYAN}./auth.sh start${C_RESET}"
    echo -e "  Stop all services:       ${C_CYAN}./auth.sh stop${C_RESET}"
    echo -e "  View recent logs:        ${C_CYAN}./auth.sh logs -s${C_RESET} or ${C_CYAN}./auth.sh logs -b${C_RESET}"
    echo -e "${C_BOLD}${C_WHITE}═══════════════════════════════════════════════════════════════════${C_RESET}"
}

attach_session() {
    local target_win="$1"

    if ! session_exists; then
        log_error "Tmux session '${TMUX_SESSION}' does not exist. Start services first with: ./auth.sh start"
        exit 1
    fi

    if [[ -n "$target_win" ]] && window_exists "$target_win"; then
        tmux select-window -t "${TMUX_SESSION}:${target_win}"
    fi

    log_info "Attaching to tmux session '${TMUX_SESSION}' (Press 'Ctrl+b' then 'd' to detach)..."
    exec tmux attach-session -t "$TMUX_SESSION"
}

show_logs() {
    local target="$1"
    local lines="${2:-40}"
    local follow="$3"

    case "$target" in
        server|s)
            local log_file="${LOG_DIR}/auth-server.log"
            if window_exists "server" && [[ "$follow" != "true" ]]; then
                echo -e "${C_BOLD}${C_CYAN}=== Last ${lines} lines from tmux [server] pane ===${C_RESET}"
                tmux capture-pane -p -t "${TMUX_SESSION}:server" -S "-${lines}" 2>/dev/null || true
            elif [[ -f "$log_file" ]]; then
                echo -e "${C_BOLD}${C_CYAN}=== Log file: ${log_file} ===${C_RESET}"
                if [[ "$follow" == "true" ]]; then
                    tail -n "$lines" -f "$log_file"
                else
                    tail -n "$lines" "$log_file"
                fi
            else
                log_warn "No log output found for server yet."
            fi
            ;;
        bot|b)
            local log_file="${LOG_DIR}/discord-bot.log"
            if window_exists "bot" && [[ "$follow" != "true" ]]; then
                echo -e "${C_BOLD}${C_CYAN}=== Last ${lines} lines from tmux [bot] pane ===${C_RESET}"
                tmux capture-pane -p -t "${TMUX_SESSION}:bot" -S "-${lines}" 2>/dev/null || true
            elif [[ -f "$log_file" ]]; then
                echo -e "${C_BOLD}${C_CYAN}=== Log file: ${log_file} ===${C_RESET}"
                if [[ "$follow" == "true" ]]; then
                    tail -n "$lines" -f "$log_file"
                else
                    tail -n "$lines" "$log_file"
                fi
            else
                log_warn "No log output found for bot yet."
            fi
            ;;
        tunnel|t)
            local log_file="${LOG_DIR}/tunnel.log"
            if window_exists "tunnel" && [[ "$follow" != "true" ]]; then
                echo -e "${C_BOLD}${C_CYAN}=== Last ${lines} lines from tmux [tunnel] pane ===${C_RESET}"
                tmux capture-pane -p -t "${TMUX_SESSION}:tunnel" -S "-${lines}" 2>/dev/null || true
            elif [[ -f "$log_file" ]]; then
                echo -e "${C_BOLD}${C_CYAN}=== Log file: ${log_file} ===${C_RESET}"
                if [[ "$follow" == "true" ]]; then
                    tail -n "$lines" -f "$log_file"
                else
                    tail -n "$lines" "$log_file"
                fi
            else
                log_warn "No log output found for tunnel yet."
            fi
            ;;
        *)
            echo -e "${C_BOLD}${C_CYAN}=== Auth Server Log (recent) ===${C_RESET}"
            if window_exists "server"; then
                tmux capture-pane -p -t "${TMUX_SESSION}:server" -S "-20" 2>/dev/null || true
            elif [[ -f "${LOG_DIR}/auth-server.log" ]]; then
                tail -n 20 "${LOG_DIR}/auth-server.log"
            fi
            echo
            echo -e "${C_BOLD}${C_CYAN}=== Discord Bot Log (recent) ===${C_RESET}"
            if window_exists "bot"; then
                tmux capture-pane -p -t "${TMUX_SESSION}:bot" -S "-20" 2>/dev/null || true
            elif [[ -f "${LOG_DIR}/discord-bot.log" ]]; then
                tail -n 20 "${LOG_DIR}/discord-bot.log"
            fi
            ;;
    esac
}

show_help() {
    cat <<EOF
Usage: ./auth.sh [COMMAND] [FLAGS...]

Manage the Respect Auth Server, Discord Bot, and Cloudflare Tunnel in tmux.

COMMANDS:
  start                  Start service(s) in tmux (default: server + bot)
  stop                   Stop service(s) or kill tmux session
  restart                Restart service(s)
  status                 Show live service status and health checks
  attach                 Attach to the tmux session
  logs                   View or follow recent log output
  help                   Show this help message

TARGET FLAGS:
  -s, --server           Target Auth Server (Deno) only
  -b, --bot              Target Discord Bot (Python py-cord) only
  -t, --tunnel           Target Cloudflare Tunnel (cloudflared) only
  -a, --all              Target all services (Server, Bot, and Tunnel)
  -T, --with-tunnel      Include Cloudflare Tunnel when running start/restart

LOG & DISPLAY FLAGS:
  -f, --follow           Follow logs in real-time (with 'logs' command)
  -n, --lines <N>        Show last N lines of logs (default: 40)
  -S, --session <NAME>   Custom tmux session name (default: respect-auth)
  -h, --help             Display this help message

EXAMPLES:
  ./auth.sh start
  ./auth.sh start --server
  ./auth.sh start --bot
  ./auth.sh start --with-tunnel
  ./auth.sh stop --server
  ./auth.sh stop --bot
  ./auth.sh stop
  ./auth.sh restart
  ./auth.sh restart -s
  ./auth.sh status
  ./auth.sh attach
  ./auth.sh attach -s
  ./auth.sh logs -s -f
  ./auth.sh logs -b

FLAGS-FIRST SYNTAX (also supported):
  ./auth.sh --start --server
  ./auth.sh --stop --all
  ./auth.sh --status
  ./auth.sh --attach

EOF
}

main() {
    check_prerequisites

    local command=""
    local target=""
    local with_tunnel="false"
    local follow="false"
    local lines="40"

    while [[ $# -gt 0 ]]; do
        case "$1" in
            start|--start)
                command="start"
                shift
                ;;
            stop|--stop)
                command="stop"
                shift
                ;;
            restart|--restart)
                command="restart"
                shift
                ;;
            status|--status)
                command="status"
                shift
                ;;
            attach|--attach|console)
                command="attach"
                shift
                ;;
            url|--url|tunnel-url)
                command="url"
                shift
                ;;
            logs|--logs|log)
                command="logs"
                shift
                ;;
            help|--help|-h)
                show_help
                exit 0
                ;;

            -s|--server)
                target="server"
                shift
                ;;
            -b|--bot)
                target="bot"
                shift
                ;;
            -t|--tunnel)
                target="tunnel"
                shift
                ;;
            -a|--all)
                target="all"
                shift
                ;;
            -T|--with-tunnel)
                with_tunnel="true"
                shift
                ;;

            -f|--follow)
                follow="true"
                shift
                ;;
            -n|--lines)
                lines="${2:-40}"
                shift 2
                ;;
            -S|--session)
                TMUX_SESSION="$2"
                shift 2
                ;;
            *)
                log_error "Unknown argument: $1"
                echo "Run './auth.sh --help' for usage."
                exit 1
                ;;
        esac
    done

    if [[ -z "$command" ]]; then
        show_status
        exit 0
    fi

    case "$command" in
        start)
            case "$target" in
                server)
                    start_server_window
                    ;;
                bot)
                    start_bot_window
                    ;;
                tunnel)
                    start_tunnel_window
                    ;;
                all|*)
                    start_server_window
                    start_bot_window
                    start_tunnel_window
                    ;;
            esac
            ;;

        stop)
            case "$target" in
                server)
                    stop_server_window
                    ;;
                bot)
                    stop_bot_window
                    ;;
                tunnel)
                    stop_tunnel_window
                    ;;
                all|"")
                    stop_all
                    ;;
            esac
            ;;

        restart)
            case "$target" in
                server)
                    stop_server_window
                    sleep 0.5
                    start_server_window
                    ;;
                bot)
                    stop_bot_window
                    sleep 0.5
                    start_bot_window
                    ;;
                tunnel)
                    stop_tunnel_window
                    sleep 0.5
                    start_tunnel_window
                    ;;
                all|*)
                    stop_all
                    sleep 1
                    start_server_window
                    start_bot_window
                    start_tunnel_window
                    ;;
            esac
            ;;

        status)
            show_status
            ;;

        url)
            local cur_url=""
            if [[ -f "${SERVER_DIR}/tunnel-url.txt" ]]; then
                cur_url=$(head -n 1 "${SERVER_DIR}/tunnel-url.txt" | tr -d '\r\n')
            fi
            if [[ -z "$cur_url" && -f "$CONFIG_FILE" ]]; then
                cur_url=$(python3 -c "import json; print(json.load(open('$CONFIG_FILE')).get('publicUrl', ''))" 2>/dev/null || true)
            fi
            if [[ -n "$cur_url" && "$cur_url" != *"127.0.0.1"* && "$cur_url" != *"localhost"* ]]; then
                echo "$cur_url"
                exit 0
            else
                echo "error: no active public tunnel url" >&2
                exit 1
            fi
            ;;

        attach)
            attach_session "$target"
            ;;

        logs)
            show_logs "$target" "$lines" "$follow"
            ;;
    esac
}

main "$@"
