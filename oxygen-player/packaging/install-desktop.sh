#!/bin/bash
# Ручная регистрация ярлыка и иконки Oxygen Player для GNOME (X11/Wayland).
# Нужна только при запуске без RPM (например, `gradle run`): RPM делает это сам.
# WM_CLASS окна = "oxygen-player" (задаётся в Main.kt) = StartupWMClass в .desktop.
set -e
cd "$(dirname "$0")/.."

mkdir -p ~/.local/share/applications
mkdir -p ~/.local/share/icons/hicolor/512x512/apps

cp packaging/oxygen-player.desktop ~/.local/share/applications/
cp packaging/oxygen-player.png ~/.local/share/icons/hicolor/512x512/apps/

update-desktop-database ~/.local/share/applications 2>/dev/null || true
gtk-update-icon-cache ~/.local/share/icons/hicolor -f -t 2>/dev/null || true
echo "Готово. Перезапустите плеер (на X11: Alt+F2, r, Enter, на Wayland: перелогиньтесь, если иконка не обновилась)."
