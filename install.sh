#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$ROOT_DIR/oxygen-player"

if ! command -v gradle >/dev/null 2>&1; then
    GRADLE_VER="8.10.2"
    GRADLE_DIR="$HOME/.local/share/oxygen-gradle-$GRADLE_VER"
    if [[ ! -x "$GRADLE_DIR/bin/gradle" ]]; then
        echo "==> Downloading Gradle $GRADLE_VER..."
        mkdir -p "$HOME/.local/share"
        TMP_ZIP="$(mktemp /tmp/gradle-XXXXXX.zip)"
        curl -fsSL "https://services.gradle.org/distributions/gradle-${GRADLE_VER}-bin.zip" -o "$TMP_ZIP"
        unzip -q "$TMP_ZIP" -d "$HOME/.local/share"
        mv "$HOME/.local/share/gradle-$GRADLE_VER" "$GRADLE_DIR"
        rm -f "$TMP_ZIP"
    fi
    export PATH="$GRADLE_DIR/bin:$PATH"
fi

echo "==> Building Oxygen Player v2.1.1 (RPM)..."
gradle packageRpm

RPM_FILE="$(find build/compose/binaries/main/rpm -maxdepth 1 -name '*.rpm' | head -n 1)"
if [[ -z "$RPM_FILE" ]]; then
    echo "Error: RPM package not found in build/compose/binaries/main/rpm"
    exit 1
fi

echo "==> Installing package: $RPM_FILE"
sudo dnf install -y "$RPM_FILE"

if ! command -v mpv >/dev/null 2>&1; then
    echo "==> NOTE: mpv is not installed. Run: sudo dnf install -y mpv (RPM Fusion required), or the app will offer to install it."
fi

echo "==> Done! Oxygen Player v2.1.1 has been installed."
