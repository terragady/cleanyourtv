#!/usr/bin/env bash
# Push or remove ha-config.json on the TV (via TV_HOST + tools/tv.py) or on a local Android emulator (--emulator).
# Usage:
#   TV_HOST=192.168.50.115 tools/ha-config.sh ha-config.json
#   TV_HOST=192.168.50.115 tools/ha-config.sh --reset
#   tools/ha-config.sh --emulator ha-config.json
#   tools/ha-config.sh --emulator --reset
set -euo pipefail
TOOLS="$(cd "$(dirname "$0")" && pwd)"
PKG="${LAUNCHER_PKG:-com.gathin.tvhome}"
URI="content://${PKG}.ha/config.json"

EMULATOR=0
if [ "${1:-}" = "--emulator" ]; then
  EMULATOR=1
  shift
fi

ARG="${1:?usage: ha-config.sh [--emulator] <ha-config.json | --reset>}"

ADB="${ADB:-$HOME/Library/Android/sdk/platform-tools/adb}"
PY="$TOOLS/venv/bin/python"

if [ "$EMULATOR" = 1 ]; then
  [ -x "$ADB" ] || ADB="$(command -v adb)"
  run_shell() { "$ADB" shell "$1"; }
else
  : "${TV_HOST:?set TV_HOST to the TV IP address, or pass --emulator}"
  export TV_HOST
  run_shell() { "$PY" -I "$TOOLS/tv.py" "$1"; }
fi

if [ "$ARG" = "--reset" ]; then
  run_shell "content delete --uri $URI"
  if [ "$EMULATOR" = 1 ]; then
    "$ADB" shell "am force-stop $PKG; am start -n $PKG/.MainActivity" >/dev/null
  else
    "$PY" -I "$TOOLS/theme_restart.py"
  fi
  echo "Home Assistant config removed."
  exit 0
fi

[ -f "$ARG" ] || { echo "ERROR: file not found: $ARG" >&2; exit 1; }
python3 -c 'import json, sys; json.load(open(sys.argv[1]))' "$ARG"

TMP="/data/local/tmp/ha-config-$$.json"
if [ "$EMULATOR" = 1 ]; then
  "$ADB" push "$ARG" "$TMP" >/dev/null
  "$ADB" shell "content write --uri $URI < $TMP; rm -f $TMP; am force-stop $PKG; am start -n $PKG/.MainActivity" >/dev/null
else
  "$PY" -I "$TOOLS/b64push.py" "$ARG" "$TMP"
  "$PY" -I "$TOOLS/tv.py" "content write --uri $URI < $TMP; rm -f $TMP"
  "$PY" -I "$TOOLS/theme_restart.py"
fi
echo "Home Assistant config pushed from $ARG."
