#!/usr/bin/env bash
# Лёгкая замена gradle wrapper: скачивает Gradle и запускает его.
set -euo pipefail
VER=8.10
DIR="${XDG_CACHE_HOME:-$HOME/.cache}/freecursor-gradle"
BIN="$DIR/gradle-$VER/bin/gradle"
if [ ! -x "$BIN" ]; then
    mkdir -p "$DIR"
    URL="https://services.gradle.org/distributions/gradle-$VER-bin.zip"
    echo "Скачиваю Gradle $VER..."
    curl -fL "$URL" -o "$DIR/gradle.zip"
    echo "$(curl -fsSL "$URL.sha256")  $DIR/gradle.zip" | sha256sum -c -
    unzip -qo "$DIR/gradle.zip" -d "$DIR"
    rm "$DIR/gradle.zip"
fi
cd "$(dirname "$0")"
exec "$BIN" "$@"
