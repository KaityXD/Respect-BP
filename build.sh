#!/usr/bin/env bash
# ==============================================================================
# Respect b2 — one-shot production build
# ==============================================================================
#   ./build.sh               build modules + client jar (prod flags from config.json)
#   ./build.sh --deploy      also copy the jar into the Prism Launcher instance
#   ./build.sh --dev         build with dev defaults (no prod secrets needed)
# ==============================================================================

set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
CONFIG="${ROOT}/server/config.json"
JAR="${ROOT}/build/libs/respect-b2-b2.0.jar"
PRISM_MODS="${HOME}/.var/app/org.prismlauncher.PrismLauncher/data/PrismLauncher/instances/Respect B+/minecraft/mods"

MODE="prod"
DEPLOY="false"
for arg in "$@"; do
    case "$arg" in
        --deploy) DEPLOY="true" ;;
        --dev) MODE="dev" ;;
        *) echo "unknown argument: $arg" >&2; exit 1 ;;
    esac
done

if [[ "$MODE" == "dev" ]]; then
    echo "==> dev build (no auth secrets)"
    cd "$ROOT"
    ./gradlew build --console=plain
    echo "==> done: ${JAR}"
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
TLS_PIN="$(read_js "['tlsPin']")"

if [[ -z "$SERVER_URL" || -z "$SERVER_PUBKEY" ]]; then
    echo "error: missing publicUrl / ed25519.publicKey in config.json" >&2
    exit 1
fi
if [[ -z "$TLS_PIN" ]]; then
    echo "error: missing tlsPin in config.json — set it to the sha256 SPKI pin of your TLS intermediate" >&2
    exit 1
fi

echo "==> exporting obfuscator runtime + game classpath + deploying modules"
cd "$ROOT"
./gradlew exportObfuscator :modules:exportGameClasspath :modules:deployModules --console=plain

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
    -PrespectSpkiPin="${TLS_PIN}" \
    --console=plain

echo "==> obfuscating client jar"
./gradlew obfuscate \
    -PrespectServerUrl="${SERVER_URL}" \
    -PrespectServerPubkey="${SERVER_PUBKEY}" \
    -PrespectSpkiPin="${TLS_PIN}" \
    --console=plain

# refresh the exported game classpath so the server-side obfuscator always
# sees the client jar that the modules were compiled against
./gradlew :modules:exportGameClasspath --console=plain

JAR="${ROOT}/build/libs/respect-b2-b2.0-obf.jar"

# the server rejects logins from any jar whose sha256 isn't on this list
sha256sum "$JAR" | awk '{print $1}' > "${ROOT}/server/modules/client-jar.sha256"
echo "==> client jar hash pinned: $(cat "${ROOT}/server/modules/client-jar.sha256")"

if [[ "$DEPLOY" == "true" ]]; then
    if [[ -d "$PRISM_MODS" ]]; then
        cp "$JAR" "${PRISM_MODS}/respect-b2-b2.0.jar"
        echo "==> deployed to ${PRISM_MODS}"
    else
        echo "warning: Prism instance not found at ${PRISM_MODS} — jar not deployed" >&2
    fi
fi

md5sum "$JAR"
echo "==> done"