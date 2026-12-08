#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$ROOT_DIR/oxygen-player"

echo "==> Сборка Oxygen Player v1.0.0 (RPM)..."
gradle packageRpm

RPM_FILE="$(find build/compose/binaries/main/rpm -maxdepth 1 -name '*.rpm' | head -n 1)"
if [[ -z "$RPM_FILE" ]]; then
    echo "Ошибка: RPM-пакет не найден в build/compose/binaries/main/rpm"
    exit 1
fi

echo "==> Установка пакета: $RPM_FILE"
sudo dnf install -y "$RPM_FILE"

echo "==> Готово! Oxygen Player v1.0.0 установлен."
