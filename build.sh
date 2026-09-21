#!/usr/bin/env bash

set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
CONFIG="${ROOT}/server/config.json"
DATE="$(LC_ALL=C date +%Y%m%d)"
JAR="${ROOT}/build/libs/Respect-b+-[${DATE}].jar"
PRISM_MODS="${HOME}/.local/share/PrismLauncher/instances/26.1.2/minecraft/mods"
if [[ ! -d "$PRISM_MODS" ]]; then
    PRISM_MODS="${HOME}/.var/app/org.prismlauncher.PrismLauncher/data/PrismLauncher/instances/Respect B+/minecraft/mods"
fi

# ==============================================================================
# Build Toggles (change true/false here or use CLI flags --drm / --no-drm / --obf / --no-obf)
# ==============================================================================
ENABLE_DRM="false"
ENABLE_OBF="false"

MODE="prod"
DEPLOY="false"
SEND_DISCORD="true"
RELEASE_NOTES=""

OVERRIDE_URL=""
OVERRIDE_PIN=""

while [[ $# -gt 0 ]]; do
    case "$1" in
        --deploy) DEPLOY="true"; shift ;;
        --dev) MODE="dev"; shift ;;
        --self-contained) MODE="self-contained"; shift ;;
        --drm) ENABLE_DRM="true"; shift ;;
        --no-drm) ENABLE_DRM="false"; shift ;;
        --obf) ENABLE_OBF="true"; shift ;;
        --no-obf) ENABLE_OBF="false"; shift ;;
        --url) OVERRIDE_URL="$2"; shift 2 ;;
        --pin|--spki-pin) OVERRIDE_PIN="$2"; shift 2 ;;
        --no-send|--no-webhook) SEND_DISCORD="false"; shift ;;
        --send|--webhook) SEND_DISCORD="true"; shift ;;
        --notes|--changelog) RELEASE_NOTES="$2"; shift 2 ;;
        *) echo "unknown argument: $1" >&2; exit 1 ;;
    esac
done

if [[ "$MODE" == "dev" ]]; then
    echo "==> dev build (no auth secrets) [DRM=${ENABLE_DRM}, OBF=${ENABLE_OBF}]"
    cd "$ROOT"
    ./gradlew build -PrespectDrm="${ENABLE_DRM}" -PrespectObf="${ENABLE_OBF}" --console=plain
    echo "==> done: ${JAR}"
    if [[ "$SEND_DISCORD" == "true" && -f "${ROOT}/server/scripts/send_build.py" ]]; then
        echo "==> sending dev build to Discord"
        python3 "${ROOT}/server/scripts/send_build.py" --jar "$JAR" --mode "dev" ${RELEASE_NOTES:+--notes "$RELEASE_NOTES"} || true
    fi
    exit 0
fi

if [[ "$MODE" == "self-contained" ]]; then
    echo "==> self-contained build (modules bundled, no auth/server) [DRM=${ENABLE_DRM}, OBF=${ENABLE_OBF}]"
    cd "$ROOT"
    ./gradlew build -PrespectSelfContained=true -PrespectDrm="${ENABLE_DRM}" -PrespectObf="${ENABLE_OBF}" --console=plain
    if [[ "$ENABLE_OBF" == "true" ]]; then
        echo "==> obfuscating client jar"
        ./gradlew obfuscate -PrespectSelfContained=true -PrespectDrm="${ENABLE_DRM}" -PrespectObf="${ENABLE_OBF}" --console=plain
        JAR="${ROOT}/build/libs/Respect-b+-[${DATE}]-obf.jar"
    else
        echo "==> skipping obfuscation (ENABLE_OBF=false)"
        JAR="${ROOT}/build/libs/Respect-b+-[${DATE}].jar"
    fi
    if [[ "$DEPLOY" == "true" ]]; then
        if [[ -d "$PRISM_MODS" ]]; then
            rm -f "${PRISM_MODS}"/respect-b2*.jar "${PRISM_MODS}"/Respect-b+*.jar
            cp "$JAR" "${PRISM_MODS}/$(basename "$JAR")"
            echo "==> deployed $(basename "$JAR") to ${PRISM_MODS}"
        else
            echo "warning: Prism instance not found at ${PRISM_MODS} — jar not deployed" >&2
        fi
    fi
    md5sum "$JAR"
    if [[ "$SEND_DISCORD" == "true" && -f "${ROOT}/server/scripts/send_build.py" ]]; then
        echo "==> uploading build to Discord"
        python3 "${ROOT}/server/scripts/send_build.py" --jar "$JAR" --mode "self-contained" ${RELEASE_NOTES:+--notes "$RELEASE_NOTES"} || true
    fi
    echo "==> done"
    exit 0
fi

if [[ ! -f "$CONFIG" ]]; then
    echo "error: ${CONFIG} not found" >&2
    exit 1
fi

read_js() {
    python3 -c "import json,sys; print(json.load(open('${CONFIG}'))$1)"
}

SERVER_URL="$(read_js "['publicUrl']")"
SERVER_PUBKEY="$(read_js "['ed25519']['publicKey']")"
MODULE_MASTER_KEY="$(read_js "['moduleMasterKey']")"
TLS_PIN="$(read_js "['tlsPin']")"

if [[ -n "$OVERRIDE_URL" ]]; then
    SERVER_URL="$OVERRIDE_URL"
    python3 -c "import json; p='${CONFIG}'; d=json.load(open(p)); d['publicUrl']='${SERVER_URL}'; json.dump(d,open(p,'w'),indent=2)"
elif [[ -z "$SERVER_URL" || "$SERVER_URL" == *"127.0.0.1"* || "$SERVER_URL" == *"localhost"* ]]; then
    echo "==> local URL in config.json; querying remote server direct.tha.pp.ua for active Cloudflare tunnel URL..."
    REMOTE_URL=$(ssh -o BatchMode=yes -o ConnectTimeout=5 -p 2239 root@direct.tha.pp.ua "/root/respect/auth.sh url 2>/dev/null || cat /root/respect/server/tunnel-url.txt 2>/dev/null || grep -o 'https://[a-zA-Z0-9.-]*\.trycloudflare\.com' /root/respect/server/logs/tunnel.log 2>/dev/null | tail -n 1 || true" || true)
    if [[ -n "$REMOTE_URL" && "$REMOTE_URL" != "error:"* ]]; then
        SERVER_URL="$REMOTE_URL"
        echo "==> detected active remote tunnel: ${SERVER_URL}"
        python3 -c "import json; p='${CONFIG}'; d=json.load(open(p)); d['publicUrl']='${SERVER_URL}'; json.dump(d,open(p,'w'),indent=2)"
    fi
fi

if [[ -n "$OVERRIDE_PIN" ]]; then
    TLS_PIN="$OVERRIDE_PIN"
fi

if [[ -z "$SERVER_URL" || "$SERVER_URL" == *"127.0.0.1"* || "$SERVER_URL" == *"localhost"* ]]; then
    echo "error: publicUrl is set to local/empty ($SERVER_URL). Start the cloudflared tunnel or pass --url <URL>" >&2
    exit 1
fi
if [[ -z "$SERVER_PUBKEY" || -z "$MODULE_MASTER_KEY" ]]; then
    echo "error: missing ed25519.publicKey or moduleMasterKey in config.json" >&2
    exit 1
fi

echo "==> building + deploying modules [DRM=${ENABLE_DRM}, OBF=${ENABLE_OBF}]"
cd "$ROOT"
./gradlew :modules:deployModules \
    -PrespectDrm="${ENABLE_DRM}" \
    -PrespectObf="${ENABLE_OBF}" \
    --console=plain

ADMIN_TOKEN="$(read_js "['adminToken']")"

# Sync modules to remote server if accessible
if ssh -o BatchMode=yes -o ConnectTimeout=4 -p 2239 root@direct.tha.pp.ua "true" 2>/dev/null; then
    echo "==> syncing built modules to remote server direct.tha.pp.ua..."
    rsync -az -e "ssh -p 2239" "${ROOT}/server/modules/" "root@direct.tha.pp.ua:/root/respect/server/modules/"
    ssh -p 2239 root@direct.tha.pp.ua "curl -s -m 5 -X POST -H 'Authorization: Bearer ${ADMIN_TOKEN}' http://127.0.0.1:18443/api/admin/reload-modules" || true
    echo "==> remote server module cache reloaded"
fi

if curl -s -m 3 -o /dev/null -X POST \
    -H "Authorization: Bearer ${ADMIN_TOKEN}" \
    http://127.0.0.1:18443/api/admin/reload-modules 2>/dev/null; then
    echo "==> local server module cache reloaded"
elif curl -s -m 5 -o /dev/null -X POST \
    -H "Authorization: Bearer ${ADMIN_TOKEN}" \
    "${SERVER_URL}/api/admin/reload-modules" 2>/dev/null; then
    echo "==> public server module cache reloaded (${SERVER_URL})"
fi

echo "==> building client jar (server: ${SERVER_URL}, tls pin: ${TLS_PIN:0:12}…, DRM=${ENABLE_DRM}, OBF=${ENABLE_OBF})"
./gradlew build \
    -PrespectServerUrl="${SERVER_URL}" \
    -PrespectServerPubkey="${SERVER_PUBKEY}" \
    -PrespectModuleMasterKey="${MODULE_MASTER_KEY}" \
    -PrespectSpkiPin="${TLS_PIN}" \
    -PrespectDrm="${ENABLE_DRM}" \
    -PrespectObf="${ENABLE_OBF}" \
    --console=plain

if [[ "$ENABLE_OBF" == "true" ]]; then
    echo "==> obfuscating client jar"
    ./gradlew obfuscate \
        -PrespectServerUrl="${SERVER_URL}" \
        -PrespectServerPubkey="${SERVER_PUBKEY}" \
        -PrespectModuleMasterKey="${MODULE_MASTER_KEY}" \
        -PrespectSpkiPin="${TLS_PIN}" \
        -PrespectDrm="${ENABLE_DRM}" \
        -PrespectObf="${ENABLE_OBF}" \
        --console=plain
    JAR="${ROOT}/build/libs/Respect-b+-[${DATE}]-obf.jar"
else
    echo "==> skipping obfuscation (ENABLE_OBF=false)"
    JAR="${ROOT}/build/libs/Respect-b+-[${DATE}].jar"
fi

if [[ "$DEPLOY" == "true" ]]; then
    if [[ -d "$PRISM_MODS" ]]; then
        rm -f "${PRISM_MODS}"/respect-b2*.jar "${PRISM_MODS}"/Respect-b+*.jar
        cp "$JAR" "${PRISM_MODS}/$(basename "$JAR")"
        echo "==> deployed $(basename "$JAR") to ${PRISM_MODS}"
    else
        echo "warning: Prism instance not found at ${PRISM_MODS} — jar not deployed" >&2
    fi
fi

md5sum "$JAR"

# Sync latest jar to remote server
if ssh -o BatchMode=yes -o ConnectTimeout=4 -p 2239 root@direct.tha.pp.ua "true" 2>/dev/null; then
    echo "==> copying latest client jar to remote server..."
    ssh -p 2239 root@direct.tha.pp.ua "mkdir -p /root/respect/build/libs"
    rsync -az -e "ssh -p 2239" "$JAR" "root@direct.tha.pp.ua:/root/respect/build/libs/$(basename "$JAR")"
    echo "==> copied $(basename "$JAR") to remote server"
fi

if [[ "$SEND_DISCORD" == "true" && -f "${ROOT}/server/scripts/send_build.py" ]]; then
    echo "==> uploading latest build to Discord"
    python3 "${ROOT}/server/scripts/send_build.py" --jar "$JAR" --mode "prod" ${RELEASE_NOTES:+--notes "$RELEASE_NOTES"} || true
fi

echo "==> done"
