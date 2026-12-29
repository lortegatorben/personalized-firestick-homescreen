# Personalized Fire TV Stick home screen

Turn a Fire TV Stick into a clean, ad-free home screen that becomes a live info display when you're not using it.

![The info screen: headlines, stocks, weather, NFL scores, world clocks, On this day and internet status](docs/images/info-screen.png)

<p>
  <img alt="License: MIT" src="https://img.shields.io/badge/license-MIT-blue">
  <img alt="Fire OS 7 or later" src="https://img.shields.io/badge/Fire%20OS-7%2B-orange">
  <img alt="Setup from Windows" src="https://img.shields.io/badge/setup-Windows-informational">
</p>

## What you get

- **A clean home screen** with only your apps, using [Projectivy Launcher](https://projectivylauncher.com/).
- **Widgets along the top:** world news, live stock prices and local weather.
- **An info screen after 30 quiet seconds:** live sports scores, world clocks, internet response time and "On this day". Any button except volume brings your apps back.
- **No accounts, no API keys, no tracking.**
- **One script to install, one to undo.**

See [every widget with pictures](docs/widgets.md).

<img alt="The normal home screen with three apps and the widgets along the top" src="docs/images/home-screen.png" width="640">

## Quick start

You need a Fire TV with **Fire OS 7 or later**, and a **Windows 10 or 11 PC** on the same network. No programming needed.

**1. Turn on ADB Debugging on the Fire TV.** Go to **Settings > My Fire TV > About**, select the device name 7 times, press Back, then open **Developer Options** and turn on **ADB Debugging**. Your IP address is under **About > Network**.

**2. Get this project.** Select **Code > Download ZIP** above and extract it to a short path such as `C:\firetv`.

**3. Add your settings.** Copy `config.example.json`, name the copy `config.json`, and open it in Notepad. Fill in your Fire TV's IP address, your city, your stocks and your clocks.

**4. Run setup.** Open PowerShell in the project folder and run:

```powershell
powershell -ExecutionPolicy Bypass -File scripts\setup.ps1
```

Your TV asks **Allow USB debugging?** Tick **Always allow from this computer** and select **OK**.

**5. Finish on the TV.** Projectivy needs a few settings chosen with the remote.

The [step-by-step guide](docs/setup.md) covers each step in detail, including step 5.

## How it works

```mermaid
flowchart LR
    subgraph PC["Your Windows PC"]
        config["config.json<br/>your city, stocks, clocks"]
        scripts["scripts/setup.ps1<br/>download, build, install"]
        config --> scripts
    end

    subgraph TV["Fire TV Stick"]
        launcher["Projectivy Launcher<br/>home screen and apps"]
        redirect["Home Redirect (optional)<br/>faster Home button"]
        subgraph app["Fire TV Home Widgets (this project)"]
            service["OverlayService<br/>knows when the home screen is open"]
            top["Top row<br/>news, stocks, weather"]
            info["Info screen<br/>scores, clocks, history, internet"]
            service --> top
            service -->|"30 quiet seconds"| info
        end
        launcher -->|"window opened, selection moved"| service
        redirect -->|"opens"| launcher
    end

    subgraph web["Free public data, no accounts"]
        bbc["BBC News"]
        yahoo["Yahoo Finance"]
        meteo["Open-Meteo"]
        espn["ESPN"]
        wiki["Wikipedia"]
        ping["Cloudflare, Google<br/>response time only"]
    end

    scripts -->|"ADB over Wi-Fi"| app
    scripts -->|"ADB over Wi-Fi"| launcher
    bbc --> top
    yahoo --> top
    meteo --> top
    espn --> info
    wiki --> info
    ping --> info
```

The Fire TV fetches everything itself, so your PC can be off after setup. Read more in [Architecture](docs/architecture.md).

## Guides

| Guide | What's in it |
|---|---|
| [Setup](docs/setup.md) | Every step, from a new Fire TV to a finished screen |
| [Widgets](docs/widgets.md) | What each widget shows, with pictures and settings |
| [Architecture](docs/architecture.md) | How the code fits together, and how to add a widget |
| [Troubleshooting](docs/troubleshooting.md) | Fixes for common problems, and how to undo everything |

## Good to know

- **Tested on one device:** a Fire TV Stick (3rd gen, AFTSSS) with Fire OS 7.7.1.8. Other Fire OS 7 and 8 devices may work. Newer sticks that run Vega OS, such as the Fire TV Stick 4K Select, can't run it.
- **The data feeds can change.** Yahoo Finance and ESPN don't offer these as official services, so a widget could stop working one day.
- **Don't trade on the stock prices.** They can be late or wrong.
- **Fire OS updates** can change how the home screen behaves.
- This project isn't affiliated with Amazon, Projectivy, Home Redirect, the sports leagues or any data provider. Their names and logos belong to them.

## Privacy

The widgets have no ads or analytics, and keep only the last weather reading. They use Android's accessibility permission to know when your home screen is open. They **can't read what's on your screen**, and they notice button presses only while the info screen is showing. The data services see your internet address, as with any website, and Open-Meteo receives your city's coordinates. [More details](docs/architecture.md#permissions-and-privacy).

## Credits

- [Projectivy Launcher](https://github.com/spocky/miproja1) by spocky
- [Home Redirect](https://github.com/Home-Redirect/firetv-home-redirect), MIT license
- Weather by [Open-Meteo](https://open-meteo.com/), history from [Wikipedia](https://www.wikipedia.org/) (CC BY-SA), headlines from [BBC News](https://www.bbc.com/news)

Built in a day by [@lortegatorben](https://github.com/lortegatorben) with an AI coding assistant.

## License

[MIT](LICENSE). It covers the code in this repository, not the separate apps and services it works with.
