"""Save the TV's state to backup/ before any change. Run from the repo root with TV_HOST set."""
import pathlib
import subprocess
import sys

COMMANDS = {
    "packages-all.txt": "pm list packages -f",
    "packages-disabled.txt": "pm list packages -d",
    "packages-system.txt": "pm list packages -s",
    "packages-third-party.txt": "pm list packages -3",
    "getprop.txt": "getprop",
    "settings-global.txt": "settings list global",
    "settings-secure.txt": "settings list secure",
    "settings-system.txt": "settings list system",
    "display.txt": "wm size; wm density; settings get secure display_density_forced",
    "home.txt": "cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME",
    "wifi-owner.txt": "dumpsys wifi | grep -o 'cname=[^ ]*' | sort | uniq -c",
}

out = pathlib.Path("backup")
out.mkdir(exist_ok=True)
for name, command in COMMANDS.items():
    result = subprocess.run([sys.executable, "-I", "tools/tv.py", command],
                            capture_output=True, text=True, check=True)
    (out / name).write_text(result.stdout)
    print(f"{name}: {len(result.stdout.splitlines())} lines")
