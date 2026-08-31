#!/usr/bin/env bash
# ==============================================================================
# Respect b2 — one-shot production build
# ==============================================================================
#   ./build.sh               build modules + client jar & upload to Discord
#   ./build.sh --deploy      also copy the jar into the Prism Launcher instance
#   ./build.sh --dev         build with dev defaults (no prod secrets needed)
#   ./build.sh --self-contained   self-contained build: modules bundled, no auth/server needed
#   ./build.sh --no-send     skip uploading the build to Discord
#   ./build.sh --notes "..." attach changelog / notes to the Discord message
# ==============================================================================

set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
CONFIG="${ROOT}/server/config.json"
JAR="${ROOT}/build/libs/respect-b2-b2.0.jar"
PRISM_MODS="${HOME}/.var/app/org.prismlauncher.PrismLauncher/data/PrismLauncher/instances/Respect B+/minecraft/mods"

MODE="prod"
DEPLOY="false"
SEND_DISCORD="true"
RELEASE_NOTES=""

while [[ $# -gt 0 ]]; do
    case "$1" in
        --deploy) DEPLOY="true"; shift ;;
        --dev) MODE="dev"; shift ;;
        --self-contained) MODE="self-contained"; shift ;;
        --no-send|--no-webhook) SEND_DISCORD="false"; shift ;;
        --send|--webhook) SEND_DISCORD="true"; shift ;;
        --notes|--changelog) RELEASE_NOTES="$2"; shift 2 ;;
        *) echo "unknown argument: $1" >&2; exit 1 ;;
    esac
done

if [[ "$MODE" == "dev" ]]; then
    echo "==> dev build (no auth secrets)"
    cd "$ROOT"
    ./gradlew build --console=plain
    echo "==> done: ${JAR}"
    if [[ "$SEND_DISCORD" == "true" && -f "${ROOT}/server/scripts/send_build.py" ]]; then
        echo "==> sending dev build to Discord"
        python3 "${ROOT}/server/scripts/send_build.py" --jar "$JAR" --mode "dev" ${RELEASE_NOTES:+--notes "$RELEASE_NOTES"} || true
    fi
    exit 0
fi

if [[ "$MODE" == "self-contained" ]]; then
    echo "==> self-contained build (modules bundled, no auth/server)"
    cd "$ROOT"
    ./gradlew build -PrespectSelfContained=true --console=plain
    echo "==> obfuscating client jar"
    ./gradlew obfuscate -PrespectSelfContained=true --console=plain
    JAR="${ROOT}/build/libs/respect-b2-b2.0-obf.jar"
    if [[ "$DEPLOY" == "true" ]]; then
        if [[ -d "$PRISM_MODS" ]]; then
            cp "$JAR" "${PRISM_MODS}/respect-b2-b2.0.jar"
            echo "==> deployed to ${PRISM_MODS}"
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

if [[ -z "$SERVER_URL" || -z "$SERVER_PUBKEY" || -z "$MODULE_MASTER_KEY" ]]; then
    echo "error: missing publicUrl / ed25519.publicKey / moduleMasterKey in config.json" >&2
    exit 1
fi
if [[ -z "$TLS_PIN" ]]; then
    echo "error: missing tlsPin in config.json — set it to the sha256 SPKI pin of your TLS intermediate" >&2
    exit 1
fi

echo "==> building + deploying modules"
cd "$ROOT"
./gradlew :modules:deployModules --console=plain

# the running server caches the manifest — refresh it so hashes match the new jars
ADMIN_TOKEN="$(read_js "['adminToken']")"
if curl -s -m 5 -o /dev/null -X POST \
    -H "Authorization: Bearer ${ADMIN_TOKEN}" \
    http://127.0.0.1:18443/api/admin/reload-modules; then
    echo "==> server module cache reloaded"
else
    echo "warning: server not reachable — restart it or reload modules from the admin panel" >&2
fi

echo "==> building client jar (server: ${SERVER_URL}, tls pin: ${TLS_PIN:0:12}…)"
./gradlew build \
    -PrespectServerUrl="${SERVER_URL}" \
    -PrespectServerPubkey="${SERVER_PUBKEY}" \
    -PrespectModuleMasterKey="${MODULE_MASTER_KEY}" \
    -PrespectSpkiPin="${TLS_PIN}" \
    --console=plain

echo "==> obfuscating client jar"
./gradlew obfuscate \
    -PrespectServerUrl="${SERVER_URL}" \
    -PrespectServerPubkey="${SERVER_PUBKEY}" \
    -PrespectModuleMasterKey="${MODULE_MASTER_KEY}" \
    -PrespectSpkiPin="${TLS_PIN}" \
    --console=plain
JAR="${ROOT}/build/libs/respect-b2-b2.0-obf.jar"

if [[ "$DEPLOY" == "true" ]]; then
    if [[ -d "$PRISM_MODS" ]]; then
        cp "$JAR" "${PRISM_MODS}/respect-b2-b2.0.jar"
        echo "==> deployed to ${PRISM_MODS}"
    else
        echo "warning: Prism instance not found at ${PRISM_MODS} — jar not deployed" >&2
    fi
fi

md5sum "$JAR"

if [[ "$SEND_DISCORD" == "true" && -f "${ROOT}/server/scripts/send_build.py" ]]; then
    echo "==> uploading latest build to Discord"
    python3 "${ROOT}/server/scripts/send_build.py" --jar "$JAR" --mode "prod" ${RELEASE_NOTES:+--notes "$RELEASE_NOTES"} || true
fi

echo "==> done"