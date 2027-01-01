#!/usr/bin/env bash
# Put the TCL 75C8K back the way it was before the cleanup: re-enable every package the six batch lists
# disabled (dreamx is already back on), give Home back to Google TV (launcherx), switch the key helper off and restore Google's screensaver.
# The clean launcher (com.gathin.tvhome) stays installed but is no longer Home.
#
# Usage, from the repo root:  TV_HOST=192.168.50.115 work/tcl-75c8k/restore.sh
set -euo pipefail
cd "$(dirname "$0")/../.."
: "${TV_HOST:?set TV_HOST to the TV IP address, e.g. TV_HOST=192.168.50.115 $0}"
export TV_HOST
STOCK=com.google.android.apps.tv.launcherx
DIR=work/tcl-75c8k

# Newest batch first. Each record in ~/.cleanyourtv/ remembers the state before its batch; the batch 1 record
# is the one taken while Google TV still owned Home, so it hands Home back to launcherx.
for list in 7-google-tv-app 6-dreamx 5-setupwraith 4-by-choice 3-preloaded 2-content 1-tracking; do
  echo "== restoring $list"
  tools/restore.sh "$DIR/$list.txt" "$STOCK"
done

tools/venv/bin/python -I tools/tv.py "settings put secure enabled_accessibility_services ''; \
settings put secure accessibility_enabled 0; \
settings put secure screensaver_components com.google.android.apps.tv.dreamx/.service.Backdrop; \
settings put secure screensaver_default_component com.google.android.apps.tv.dreamx/.service.Backdrop; \
input keyevent HOME; sleep 3; dumpsys activity activities | grep mFocusedApp"

echo "Done. Home above should be launcherx. To remove the clean launcher too:"
echo "  tools/venv/bin/python -I tools/tv.py 'pm uninstall com.gathin.tvhome'"
