# Setup guide

This takes you from a normal Fire TV to the finished home screen. No programming needed.

1. [Prepare the Fire TV](#1-prepare-the-fire-tv)
2. [Get the project](#2-get-the-project)
3. [Add your settings](#3-add-your-settings)
4. [Run setup](#4-run-setup)
5. [Finish on the TV](#5-finish-on-the-tv)
6. [Check that it works](#6-check-that-it-works)

Then, if you like:

- [Optional: turn off Amazon extras](#optional-turn-off-amazon-extras)
- [Optional: a faster Home button](#optional-a-faster-home-button)
- [Change something later](#change-something-later)

## What you need

- A Fire TV with **Fire OS 7 or later**, powered by its own wall adapter. A TV's USB port can be too weak.
- A **Windows 10 or 11 PC** on the same network. A VPN, guest Wi-Fi or company network can block the connection.
- About 700 MB of free space on the PC.

## 1. Prepare the Fire TV

1. Go to **Settings > My Fire TV > About**.
2. Highlight the device name at the top and press select **7 times**, until it says you're a developer.
3. Press **Back** once and open **Developer Options**.
4. Turn on **ADB Debugging**. This lets your PC install apps on the Fire TV.
5. Go back to **About > Network** and note the **IP address**, for example `192.168.1.100`.

> **Tip:** Your router can give the Fire TV a new address later. If its settings have an option such as "DHCP reservation", use it to keep the address the same.

## 2. Get the project

1. On the [project page](https://github.com/lortegatorben/personalized-firestick-homescreen), select **Code > Download ZIP**.
2. Extract it to a short path without spaces, such as `C:\firetv`.

If you use Git, clone it instead:

```powershell
git clone https://github.com/lortegatorben/personalized-firestick-homescreen C:\firetv
```

## 3. Add your settings

1. Copy `config.example.json` and name the copy `config.json`.
2. Open `config.json` in Notepad and change what you like:

| Setting | What to enter |
|---|---|
| `fireTvIp` | The IP address from step 1 |
| `city` | `City`, `City, State` or `City, Country`, with the state or country in full |
| `temperatureUnit` | `fahrenheit` or `celsius` |
| `stocks` | 1 to 3 symbols, as they appear on [Yahoo Finance](https://finance.yahoo.com/). Short ones fit best |
| `clocks` | 1 to 3 cities. Each needs a [time zone name](https://en.wikipedia.org/wiki/List_of_tz_database_time_zones) such as `Europe/Madrid`. A misspelled one shows London winter time |
| `news` | A short label, and the address of any RSS news feed that starts with `https://` |
| `sleepAfterHours` | How long the Fire TV stays on after your last button press, up to 24 |

Your `config.json` stays on your PC. Git ignores it.

> **Leaving it on for hours?** The top row stays in the same place, which can leave faint marks on some screens, especially OLED. A shorter `sleepAfterHours` avoids that.

## 4. Run setup

1. Open the project folder in File Explorer, type `powershell` in the address bar and press Enter.
2. Run:

   ```powershell
   powershell -ExecutionPolicy Bypass -File scripts\setup.ps1
   ```

3. Accept Google's license terms for the Android build tools when asked.
4. Look at your TV. When it asks **Allow USB debugging?**, tick **Always allow from this computer** and select **OK**.

The script downloads the official tools into the project folder, builds the widgets with your settings, and installs them together with Projectivy. It also turns off Amazon's screensaver, which would cover the info screen, and sets the sleep timer. Your original settings are saved first, so you can undo this later.

It's safe to run again if something interrupts it.

## 5. Finish on the TV

**The first time Projectivy opens,** go through its welcome pages. The widgets don't need any of the extra permissions it asks for, so you can say no to TV listings, notifications and usage reports.

**Then set it up with the remote.** Press **Menu (☰)** on the home screen to open its settings:

| Go to | Do this | Why |
|---|---|---|
| **Projectivy settings > Appearance > Launcher Idle Mode** | Set **Timeout before idle** to `0.50`. Leave **Keep clock** on | Hides your apps just before the info screen appears. **Don't skip this one** |
| **Projectivy settings > Appearance > Wallpaper** | Set **Launcher wallpaper** to **None** | The widgets are designed for a black background |
| **Edit categories** | Open each row except **TV Apps** and turn off **Visible** | Leaves only your apps |
| **Edit categories > TV Apps > Manage apps** | Turn off the apps you don't want to see | They stay installed |
| **Edit categories > TV Apps** | Set **Size** to **M** | Matches the pictures |

These are a matter of taste:

- **No glow around the selected app:** Projectivy settings > Appearance > Cards > Focused card > **Focused card effect > None**.
- **No Watch Next row:** Projectivy settings > General > **Enable channels > Off**.

## 6. Check that it works

Don't touch the remote for a minute, and run:

```powershell
powershell -ExecutionPolicy Bypass -File scripts\check.ps1
```

Every line should say **OK**. If one doesn't, it tells you what to try. See also [Troubleshooting](troubleshooting.md).

**Using the Home button:** Amazon's home screen appears for about 5 seconds before yours. That's a Fire OS limit. To avoid it, see [a faster Home button](#optional-a-faster-home-button).

You can turn **ADB Debugging** off now, unless you want the faster Home button. Turn it on again when you want to change something.

## Optional: turn off Amazon extras

This turns off Amazon's shopping, music, games, Kids, Silk browser, miniTV and content recognition, and speeds up animations. Nothing is deleted.

```powershell
powershell -ExecutionPolicy Bypass -File scripts\debloat.ps1
```

To turn everything back on, add `-Undo` to the end.

## Optional: a faster Home button

[Home Redirect](https://github.com/Home-Redirect/firetv-home-redirect) is a separate open-source app that catches the Home button before Amazon does. In our tests, it cut the wait from about 5 seconds to between half a second and 2 seconds.

**Read this before you install it:**

- **ADB Debugging has to stay on**, because the app uses it after every restart.
- **You're trusting it a lot.** With that access, an app could change almost anything on the Fire TV. We read the parts of its code that handle the remote, permissions and connections, and found nothing alarming, but that isn't a security audit.
- **It's a young project** from an independent developer.

You can install [the original](https://github.com/Home-Redirect/firetv-home-redirect#quick-setup) with its own instructions. Or use our script, which builds version 2.3.4 from its source with two small changes: holding Home for up to a second still counts as a tap, and it works without permission to read the system log or change system settings. It downloads about 2 GB more and needs [Git](https://git-scm.com/download/win):

```powershell
powershell -ExecutionPolicy Bypass -File scripts\build-home-redirect.ps1
```

Then finish on the TV, where Home Redirect is open:

1. Select **Instant Home**, which says **Set up**. Don't choose anything else.
2. Select **Set up** again.
3. **Connection request:** press Down, then select **OK**. It's a brief connection from the Fire TV to itself.
4. **Allow USB debugging?** Tick **Always allow from this computer**, then select **OK**.

If the remote ever acts up, hold **Back for 10 seconds** to turn it off.

## Change something later

Edit `config.json`, turn on ADB Debugging, and run `scripts\setup.ps1` again.

**Keep the file `signing.keystore`** in the project folder. Android only accepts updates signed with the same key. If you lose it, remove the widgets with `scripts\uninstall.ps1 -KeepLauncher`, then run setup again.

To remove everything, see [Undo everything](troubleshooting.md#undo-everything).
