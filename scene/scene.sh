#!/bin/sh
# Runs the mod with the graphics code of the game on any Vulkan driver, without a window.
# JAVA25 is the folder of a JDK 25, LIBS has the libraries of the game (JOML, LWJGL, fastutil...).
set -eu

cd "$(dirname "$0")"
client=${1:?usage: scene.sh CLIENT_JAR LIBS OUTPUT [MOVEMENT...]} libs=$2 out=$3
shift 3
build=${BUILD:-../build/scene}
cp=$(ls "$libs"/*.jar | tr '\n' ':')
rm -rf $build && mkdir -p $build/classes $build/config
printf 'enabled=%s\nmeasure=true\nstart_blocks=%s\nseconds=%s\npixels=%s\nsteady=%s\nonly_if_needed=%s\nrefresh_seconds=%s\n' "${ENABLED:-true}" "${START:-256}" "${SECONDS_KEPT:-0.1}" "${PIXELS:-10}" "${STEADY:-true}" "${NEEDED:-true}" "${REFRESH:-auto}" \
    > $build/config/horizon-cache.properties
"$JAVA25/bin/javac" -nowarn -proc:none -implicit:class -d $build/classes -cp "$client:$cp" \
    -sourcepath fakes:../stubs-mods src/Scene.java $(find fakes -name '*.java') \
    ../src/main/java/io/github/horizoncache/*.java ${EXTRA:-}
cp -r ../src/main/resources/horizoncache $build/classes/
SDL_VIDEODRIVER=offscreen "$JAVA25/bin/java" --enable-native-access=ALL-UNNAMED -Dorg.slf4j.simpleLogger.defaultLogLevel=warn -Drenderpearl.vulkan.allowcpudevice=true -Dframes=${FRAMES:-11} -Dconfig=$build/config -cp "$build/classes:$cp:$client" Scene "$out" "$@"
