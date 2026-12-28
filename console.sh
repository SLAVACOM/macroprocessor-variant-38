#!/bin/sh
set -eu

if [ "$#" -gt 1 ]; then
    printf 'Использование: %s [файл]\n' "$0" >&2
    exit 2
fi

root=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
launcher="$root/build/macos/Macro38.app/Contents/MacOS/Macro38"
if [ ! -x "$launcher" ]; then
    printf '%s\n' 'Сначала выполните в папке проекта ./gradlew -q --console=plain packageMac' >&2
    exit 1
fi

if [ "$#" -eq 1 ]; then
    set -- -input_file "$1"
fi
exec "$launcher" -interactive "$@"
