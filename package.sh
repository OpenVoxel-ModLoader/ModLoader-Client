#!/usr/bin/env bash
# Builds the ready-to-use client bundle: dist/ModLoader-Client-v1.2.0-pre1-vgame-0.0.8.zip
set -euo pipefail
cd "$(dirname "$0")"
JAR="dist/ModLoader-v1.2.0-pre1-vgame-0.0.8-client.jar"
[ -f "$JAR" ] || ./build.sh
STAGE="$(mktemp -d)/ModLoader-Client"
mkdir -p "$STAGE/dist" "$STAGE"/instance/{mods,config,lang,resourcepacks,sounds,music,logs,plugins,server}
cp "$JAR" "$STAGE/dist/"
cp launch.bat launch.ps1 launch.sh README.md LICENSE "$STAGE/"
cp instance/README.md "$STAGE/instance/"; cp instance/sounds/README.md "$STAGE/instance/sounds/"; cp instance/music/README.md "$STAGE/instance/music/"
# Singleplayer runs the ModLoader server core in the integrated server: ship it (from ModLoader-Server next to this repo).
CORE=$(ls ../ModLoader-Server/dist/ModLoader-v1.2.0-pre1-*-server.jar instance/server/ModLoader-v1.2.0-pre1-*-server.jar 2>/dev/null | grep -v javadoc | head -1)
if [ -n "$CORE" ]; then cp "$CORE" "$STAGE/instance/server/"; else echo "warning: ModLoader server jar not found: singleplayer will run without server mods" >&2; fi
chmod +x "$STAGE/launch.sh"
ZIP="$PWD/dist/ModLoader-Client-v1.2.0-pre1-vgame-0.0.8.zip"
rm -f "$ZIP"
(cd "$STAGE/.." && zip -qr "$ZIP" ModLoader-Client)
rm -rf "$(dirname "$STAGE")"
echo "Built $ZIP"
