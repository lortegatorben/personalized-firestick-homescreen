# Troubleshooting

Start with the checker. It tells you which part isn't working:

```powershell
powershell -ExecutionPolicy Bypass -File scripts\check.ps1
```

## Setup

| Problem | Try this |
|---|---|
| **"running scripts is disabled on this system"** | Use the full command from the guide, starting with `powershell -ExecutionPolicy Bypass -File` |
| **"Couldn't connect"** | Check that the IP address still matches **About > Network**, ADB Debugging is on, and both devices are on the same network. Disconnect any VPN |
| **The TV never asks to allow debugging** | Turn ADB Debugging off and on again, then restart the Fire TV |
| **"config.json isn't valid JSON"** | Look for a missing comma or quote. Compare it with `config.example.json` |
| **"I couldn't find" your city** | Try the city alone, or write the state or country in full |
| **"signed with a different key"** | Run `scripts\uninstall.ps1 -KeepLauncher`, then run setup again |

## On the TV

| Problem | Try this |
|---|---|
| **No widgets** | Run `scripts\install.ps1`. Fire OS updates can switch them off |
| **The info screen appears over your apps before they hide** | Set Projectivy's idle timeout to `0.50`, as in [step 5](setup.md#5-finish-on-the-tv) |
| **A stock shows a dash** | Check the symbol on Yahoo Finance, and your internet connection |
| **Stock prices don't move** | They only change while the market is open |
| **A league is missing** | It only appears when it has a game today, a live game or a result from last night |
| **Widgets take a moment after a restart** | That's normal while Wi-Fi connects |
| **Home shows Amazon's screen first** | See [a faster Home button](setup.md#optional-a-faster-home-button) |
| **The faster Home button stopped after a restart** | Check that ADB Debugging is still on |
| **"Unable to Detect Your Remote"** | Press any button and wait 10 seconds. If that doesn't work, hold Home for 10 seconds near the Fire TV |
| **The Fire TV keeps restarting** | Use its original wall adapter, not a USB port on a TV or PC |

## Undo everything

```powershell
powershell -ExecutionPolicy Bypass -File scripts\uninstall.ps1
```

This removes the widgets, Projectivy and Home Redirect, turns Amazon's extras back on, and restores your screensaver and sleep settings. Restart the Fire TV afterward. It needs the `backup` folder that setup created on your PC.

To remove only the widgets and keep Projectivy, add `-KeepLauncher`.

## Still stuck?

[Open an issue](https://github.com/lortegatorben/personalized-firestick-homescreen/issues) with your Fire TV model, your Fire OS version and what the checker printed. Leave out your IP address and `config.json`.
