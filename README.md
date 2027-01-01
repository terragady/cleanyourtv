# TV Launcher (TCL 75C8K)

Personal Android TV home launcher and cleanup scripts for my TCL 75C8K (Google TV 14).

Based on [Gathin23/cleanyourtv](https://github.com/Gathin23/cleanyourtv) (MIT License, Outfit font under SIL OFL 1.1 in `launcher/FONT-LICENSE-OFL.txt`):
- Upstream version: Launcher `3.8`
- Upstream commit: `bd19f087e7cad689bceea9c2f1d95c7c92c11d82` (2026-12-29)

## Structure

- `launcher/`: Custom Android TV launcher (Java).
- `work/tcl-75c8k/`: Debloat package lists, `install.sh`, `restore.sh`, theme (`theme/config.json`, `theme/wallpaper.jpg`), and TV notes.
- `tools/`: ADB helper scripts (`tv.py`, `b64push.py`, `theme.sh`, `disable.sh`, `restore.sh`, `recovery.py`, `check.py`, `docker-build.sh`).
- `backup/` (git-ignored): Original TV dumps before debloating.

## Common commands

Turn on **Settings -> System -> Developer options -> USB debugging** on the TV before running ADB commands, and turn it off again afterwards.

```sh
# Build and install launcher onto the TV
HOME_KEY_SERVICE=1 TV_HOST=192.168.50.115 launcher/build-and-install.sh

# Push theme without rebuilding
TV_HOST=192.168.50.115 tools/theme.sh work/tcl-75c8k/theme

# Push Home Assistant panel config without rebuilding (copy work/tcl-75c8k/ha-config.example.json to ha-config.json)
TV_HOST=192.168.50.115 tools/ha-config.sh ha-config.json

# Push Home Assistant panel config to the local Android TV emulator
tools/ha-config.sh --emulator ha-config.json

# Re-apply full TV setup (e.g. after a firmware update)
TV_HOST=192.168.50.115 work/tcl-75c8k/install.sh

# Restore stock Google TV launcher and packages
TV_HOST=192.168.50.115 work/tcl-75c8k/restore.sh

# Take a screenshot from the TV
TV_HOST=192.168.50.115 tools/venv/bin/python -I tools/tv.py --screenshot shot.png
```

## Checking upstream for bugfixes

```sh
git remote add upstream https://github.com/Gathin23/cleanyourtv.git
git fetch upstream
git log bd19f087..upstream/main --oneline -- launcher/
```
