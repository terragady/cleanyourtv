# TCL 75C8K cleanup

TCL 75C8K, model "Smart TV Pro", board G08 (MediaTek tcl9618), Google TV 14, firmware
`UTT2.250416.001 AU02`. Cleaned up on 1 November 2026, starting from the TCL C7K list in
`examples/tcl-55c7k-uk/` (same board and firmware).

- **37 packages disabled, none uninstalled:** listed with a reason for each in the batch files here
  (`1-tracking.txt` to `7-google-tv-app.txt`), plus Google TV's home (`launcherx`). `6-dreamx.txt` was undone
  later: Google's screensaver is back on. Prime Video was already disabled before the cleanup.
- **New home screen:** the clean launcher from `launcher/` with its own theme in `theme/` here: the Glass
  wallpaper, every app in one row that scrolls sideways (Netflix, HBO Max, SmartTube, TVP VOD and Plex first),
  names under the tiles, no greeting, and round icons for Inputs, Wi-Fi and Settings in the top right.
- **Screensaver:** Google's Ambient mode photos, after 10 minutes (the TV's original setting).
- **Remote buttons:** Settings, Netflix and YouTube (which opens SmartTube) work through the launcher's key
  helper. The cost on this board: holding volume moves one step per press instead of ramping.
- **Kept on purpose:** Google Assistant, Chromecast, Netflix, YouTube Music, T-Solo, the
  Live TV/HDMI app, the Input button panel, Play Store and Play Services.
- **Firmware updates are off**, because `com.tcl.ttvs` is both the updater and the Samba TV viewing tracker.
  See "Checking for a firmware update" below.

Checked after a reboot: every package stayed disabled, the TV starts on the new home screen, the Inputs menu
lists HDMI 1–4 and Live TV, Live TV opens, and the real remote's Settings, Netflix, YouTube, Input and mic
buttons all work.

`backup/` in the repo root holds what the TV looked like before: package lists, getprop and all settings.

## Before running anything here

Every command needs debugging on: **Settings → System → Developer options → USB debugging** on (on this
TV that alone opens network ADB on port 5555). Run the commands from the repo folder
(`~/code/cleanyourtv`). Switch debugging off again afterwards.

## Re-enable one app

```sh
TV_HOST=192.168.50.115 tools/venv/bin/python -I tools/tv.py 'pm enable com.tcl.airplay2'
```

Swap in any package name from the batch files. Some features are made of several packages, so enable all of
them:

- **AirPlay:** `com.tcl.airplay2`, `com.mediatek.AirplayAPK` and `com.mediatek.airplaydaemon`.
- **USB media:** `com.tcl.ui_mediaCenter` and `com.tcl.gallery`.

To turn an app off again: `pm disable-user --user 0 <package>`.

## Undo everything

```sh
TV_HOST=192.168.50.115 work/tcl-75c8k/restore.sh
```

This re-enables everything, gives Home back to Google TV, switches the key helper off and brings Google's
screensaver back. It uses the records in `~/.cleanyourtv/`, so keep that folder.

## Change the dock, the columns or the remote buttons

They are set in `launcher/app/src/main/res/values/config.xml`:

- **`dock_apps`:** the package names, left to right.
- **`columns`:** how many dock slots and grid columns.
- **`app_keys`:** what the remote's app buttons open, e.g. `190:org.smarttube.stable`.

After editing, rebuild and install:

```sh
HOME_KEY_SERVICE=1 TV_HOST=192.168.50.115 launcher/build-and-install.sh
```

To list the package names on the TV:
`tools/venv/bin/python -I tools/tv.py 'pm list packages -3'`.

## Change the wallpaper or the look

Your look is `work/tcl-75c8k/theme/`: `config.json` (the switches, all listed in `themes/README.md`) and
`wallpaper.jpg`. Change either, then push it:

```sh
TV_HOST=192.168.50.115 tools/theme.sh work/tcl-75c8k/theme
```

- **Another wallpaper:** replace `wallpaper.jpg` with a dark 1920×1080 picture under about 300 KB, or copy one
  from another theme (`themes/<name>/`, pictures in each `screenshot.jpg`).
- **A built-in theme instead:** `tools/theme.sh themes/<name>`.
- **No theme at all:** `tools/theme.sh --reset` goes back to the plain launcher look.

`config.json` can also set `dock_apps` and `columns`, which avoids a rebuild. On the TV, hold OK on a tile for
Move, Remove from Home and App info; removed apps stay in the App library at the end of the row.

## Get held volume back (lose the three buttons)

```sh
TV_HOST=192.168.50.115 tools/venv/bin/python -I tools/tv.py "settings put secure enabled_accessibility_services ''; settings put secure accessibility_enabled 0"
```

To turn the helper back on, run `HOME_KEY_SERVICE=1 launcher/build-and-install.sh` again.

## Checking for a firmware update

```sh
TV_HOST=192.168.50.115 tools/venv/bin/python -I tools/tv.py 'pm enable com.tcl.ttvs'
```

Then check for updates in Settings (the System update page under About). Once it has updated (or found
nothing), turn it off again:

```sh
TV_HOST=192.168.50.115 tools/venv/bin/python -I tools/tv.py 'pm disable-user --user 0 com.tcl.ttvs'
```

A firmware update can turn packages back on. Compare `pm list packages -d` with the batch files, or run
`work/tcl-75c8k/install.sh`, which applies everything again.

## Set it all up again

After a factory reset or an update that undid things:

```sh
TV_HOST=192.168.50.115 work/tcl-75c8k/install.sh
```

After a factory reset, forget and re-join the Wi-Fi in Settings first, so the network no longer belongs to the
setup wizard.

## Notes on this TV

- **Network ADB:** port 5555 opens when USB debugging is on, and closed at every reboot here. Re-enabling USB
  debugging brought it back.
- **Prime Video, TCL Channel, the round button under Home, Settings and Input** all reach Android as the same
  unknown key (scancode 240): the remote's key map in the firmware has no entry for their HID codes. Mapping
  `scan:240` in `app_keys` sends all of them to one app, so leave it unmapped. Netflix (4062) and YouTube (190)
  have their own codes and are mapped in `config.xml`.
- **Held volume:** `consume_volume_keys` was tried and didn't bring the repeat back. Only switching the key
  helper off does, at the cost of the Settings, Netflix and YouTube buttons.
- **Back on Home** can't start Google's screensaver: the launcher's route (SystemUI's Somnambulator) closes
  without starting it on this firmware. It starts after the 10-minute timeout as usual.
- **Wallpaper banding:** `wallpaper_true_color` is on in the theme (the TV has 2.4 GB of memory); without it the
  dark Glass gradient shows blotchy bands.
- **Display:** `wm size` shows a 1920×1080 override on the 3840×2160 panel at density 320. That is the
  factory setting on this board, not something left over. Leave it.
- **Ad-blocking Private DNS** was offered and skipped. To set it later:
  `settings put global private_dns_specifier dns.adguard-dns.com` then
  `settings put global private_dns_mode hostname`. Undo with `settings put global private_dns_mode opportunistic`.
  It doesn't block YouTube ads, and AdGuard then sees every name the TV looks up.
