# Mac helper scripts

These scripts are for people who'd rather run one command than type ADB lines. Each one connects to the TV over Wi-Fi ADB at `TV=10.0.0.78:5555`; to use a different address, put it in front of the command, like `TV=192.168.1.50:5555 bash install-on-tv.command`.

Setup: copy these scripts, `tools/device.sh` and the APK into one folder. The APK is `app-debug.apk`; `check-home-button.command` can also use `app-profile.apk`. Then run them from Terminal, for example `bash install-on-tv.command`. Before the first run, turn on **Developer options → USB debugging** on the TV. Also turn on **Network debugging** if the TV has that option.

| Script | What it does |
|---|---|
| `install-on-tv.command` | Downloads `adb` if it's missing and connects to the TV. Then it installs NorthEast, makes it the home screen (level 2, no stock app disabled), measures start-up and frame times, and asks you to press Home to test it. It writes a log to `tv-install-log.txt`. |
| `check-home-button.command` | Records what the remote's Home button sends (`getevent`), what the Home-button service received, and how the system handled the key. It also times the optimized `profile` build. It writes a log to `tv-home-check-log.txt`. |
| `undo-on-tv.command` | Runs `device.sh restore --uninstall`, which puts the stock home screen back and removes NorthEast. |

They only use `adb` and `device.sh`, and they don't need root. Everything they change can be reversed with `undo-on-tv.command`.
