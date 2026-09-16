#!/usr/bin/env bash
# Headless verification that the mod's CameraMixin really applies to Minecraft 26.1.2's Camera.
#
# What it does:
#   1. Boots Fabric Loader with -Dfabric.skipMcProvider=true plus a stub GameProvider
#      (provider/harness/HarnessGameProvider.java) so no game window, GL context or display is needed.
#   2. Hands Knot the real Minecraft jar, so Knot loads and mixin-transforms game classes itself.
#   3. Loads net.minecraft.client.Camera through Knot and asserts every CameraMixin handler landed
#      on the target class.
#
# Because the config uses "injectors.defaultRequire = 1", a wrong method name, descriptor, shadow
# or injection point makes the mixin fail and the class load blows up - so success here means the
# injections resolved and were applied against the real game class.
#
# Usage: bash scratch/mixin-harness/run.sh      (after ./gradlew :compileJava)
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
HARNESS="${ROOT}/scratch/mixin-harness"
GAME="${ROOT}/server/tools/game"
GRADLE_CACHE="${HOME}/.gradle/caches/modules-2/files-2.1"

find_jar() {
    find "${GRADLE_CACHE}/$1" -name "$2" 2>/dev/null | head -n 1
}

LOADER="$(find_jar net.fabricmc/fabric-loader 'fabric-loader-*.jar')"
MIXIN="$(find_jar net.fabricmc/sponge-mixin 'sponge-mixin-*.jar')"
JOML="$(find_jar org.joml/joml 'joml-*.jar')"
LOG4J_API="$(find "$HOME/.local/share/PrismLauncher/libraries/org/apache/logging/log4j/log4j-api" -name 'log4j-api-*.jar' 2>/dev/null | head -n 1)"
MC_JAR="${GAME}/minecraft-merged-deobf-26.1.2.jar"

for jar in "$LOADER" "$MIXIN" "$JOML" "$LOG4J_API" "$MC_JAR"; do
    if [[ -z "$jar" || ! -f "$jar" ]]; then
        echo "missing required jar (checked: $jar)" >&2
        exit 2
    fi
done

CAMERA_MIXIN_CLASS="${ROOT}/build/classes/java/main/kat/respect/b2/mixin/CameraMixin.class"
BRIDGE_CLASS="${ROOT}/build/classes/java/main/kat/respect/b2/bridge/FreeLookBridge.class"
if [[ ! -f "$CAMERA_MIXIN_CLASS" || ! -f "$BRIDGE_CLASS" ]]; then
    echo "compile the mod first: ./gradlew :compileJava" >&2
    exit 2
fi

# Assemble the harness "mod": the compiled mixin + bridge straight out of the real build output.
mkdir -p "${HARNESS}/mod/kat/respect/b2/mixin" "${HARNESS}/mod/kat/respect/b2/bridge"
cp "$CAMERA_MIXIN_CLASS" "${HARNESS}/mod/kat/respect/b2/mixin/"
cp "$BRIDGE_CLASS" "${HARNESS}/mod/kat/respect/b2/bridge/"

BUILD_CP="${LOADER}:${MIXIN}:${MC_JAR}"
javac -cp "${BUILD_CP}" -d "${HARNESS}/provider" "${HARNESS}/provider/harness/HarnessGameProvider.java"
javac -cp "${BUILD_CP}" -d "${HARNESS}/mod" "${HARNESS}/mod-src/harness/MixinApplyHarness.java"

# The Minecraft jar is deliberately NOT on the JVM classpath: it is handed to Knot via
# -Dharness.gameJar so Knot loads (and mixin-transforms) the game classes itself.
CLASSPATH="${HARNESS}/provider:${LOADER}:${MIXIN}:${JOML}:${LOG4J_API}"
CLASSPATH="${CLASSPATH}:${GAME}/asm-9.9.jar:${GAME}/asm-tree-9.9.jar:${GAME}/asm-commons-9.9.jar"
CLASSPATH="${CLASSPATH}:${GAME}/asm-analysis-9.9.jar:${GAME}/asm-util-9.9.jar"

RUN_DIR="$(mktemp -d /tmp/respect-mixin-harness.XXXXXX)"
cd "${RUN_DIR}"   # keep loader logs out of the repo

exec java -cp "${CLASSPATH}" \
    -Dfabric.skipMcProvider=true \
    -Dfabric.development=true \
    -Dfabric.side=client \
    -Dfabric.addMods="${HARNESS}/mod" \
    -Dharness.gameJar="${MC_JAR}" \
    net.fabricmc.loader.impl.launch.knot.KnotClient
