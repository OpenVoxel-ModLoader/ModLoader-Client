#!/usr/bin/env bash
# Generates the Javadoc of the whole client (mod API first, then internals) into dist/javadoc (needs the game jar: OPENVOXEL_GAME_JAR or the launcher install).
set -euo pipefail
cd "$(dirname "$0")"
GAME="${OPENVOXEL_GAME_JAR:-}"
for c in ../../../Game/versions/0.0.8-Debug/openvoxel-0.0.8-Debug.jar game/openvoxel.jar; do [ -z "$GAME" ] && [ -f "$c" ] && GAME="$c"; done
[ -n "$GAME" ] || { echo "Game JAR not found; set OPENVOXEL_GAME_JAR." >&2; exit 1; }
rm -rf dist/javadoc
javadoc --release 11 -quiet -Xdoclint:none -encoding UTF-8 -charset UTF-8 -windowtitle "OpenVoxel ModLoader client 1.2.0" \
  -doctitle "OpenVoxel ModLoader client 1.2.0 (game 0.0.8)" -sourcepath src/main/java -classpath "$GAME:lib/asm-9.7.1.jar:lib/asm-tree-9.7.1.jar" \
  -link https://docs.oracle.com/en/java/javase/11/docs/api/ -d dist/javadoc \
  -overview src/main/javadoc/overview.html -subpackages com.happyuky7.openvoxelmoding.loader -group "Mod API" "com.happyuky7.openvoxelmoding.loader" -group "Internals" "com.happyuky7.openvoxelmoding.loader.*"
echo "Javadoc in dist/javadoc"
