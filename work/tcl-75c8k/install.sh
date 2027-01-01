#!/usr/bin/env bash
# Apply the whole TCL 75C8K setup again, e.g. after a factory reset or a firmware update that undid it:
# the debloat batches, the clean launcher with the remote-key helper and its theme (work/tcl-75c8k/theme:
# Glass wallpaper, one sideways row). Google's Ambient mode screensaver stays on. Needs JDK 17 and Android SDK 34 (Homebrew openjdk@17
# and android-commandlinetools); launcher/build-and-install.sh finds both.
#
# Usage, from the repo root:  TV_HOST=192.168.50.115 work/tcl-75c8k/install.sh
#
# After a factory reset, forget and re-join the Wi-Fi in Settings first: the network saved during setup
# belongs to setupwraith, and disable.sh skips setupwraith until it doesn't.
set -euo pipefail
cd "$(dirname "$0")/../.."
: "${TV_HOST:?set TV_HOST to the TV IP address, e.g. TV_HOST=192.168.50.115 $0}"
export TV_HOST
DIR=work/tcl-75c8k
TV="tools/venv/bin/python -I tools/tv.py"

for list in 1-tracking 2-content 3-preloaded 4-by-choice 5-setupwraith 7-google-tv-app 8-smartlink 9-ginga; do
  echo "== $list"
  tools/disable.sh "$DIR/$list.txt"
done

# Builds from launcher/ (dock, columns and remote keys are in launcher/app/src/main/res/values/config.xml),
# makes it Home, disables launcherx and switches on HomeKeyService for the Settings, Netflix and YouTube buttons.
HOME_KEY_SERVICE=1 launcher/build-and-install.sh
tools/theme.sh "$DIR/theme"

$TV "input keyevent HOME; sleep 3; dumpsys activity activities | grep mFocusedApp"
echo "Done. mFocusedApp above should be com.gathin.tvhome. Press the Settings, Netflix and YouTube buttons on the real remote to check them."
