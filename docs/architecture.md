# Architecture

The project has two parts: **PowerShell scripts** that run once on your PC, and a small **Android app** that runs on the Fire TV. There's no server.

For the overall picture, see the [diagram in the README](../README.md#how-it-works).

## From your settings to the TV

```mermaid
sequenceDiagram
    actor You
    participant PC as setup.ps1
    participant Web as Official downloads
    participant TV as Fire TV

    You->>PC: Run setup
    PC->>Web: Get ADB, Java and Android build tools
    PC->>TV: Connect over Wi-Fi
    TV-->>You: Allow USB debugging?
    You-->>TV: OK
    PC->>PC: Turn config.json into app resources and build
    PC->>TV: Install Projectivy, if missing
    PC->>TV: Save the original settings, then change them
    PC->>TV: Install the widgets and switch them on
```

## When things show

```mermaid
stateDiagram-v2
    [*] --> Hidden
    Hidden --> TopRow: Home screen opens
    TopRow --> InfoScreen: 30 quiet seconds
    InfoScreen --> TopRow: Any button except volume
    TopRow --> Hidden: An app opens
    InfoScreen --> Hidden: An app opens or the screen turns off
```

The info screen keeps the top row visible above it.

## The app

It's plain Java with no libraries, about 60 KB in size. The code is in [`app/src`](../app/src/io/github/lortegatorben/firetvhome).

| File | What it does |
|---|---|
| `OverlayService` | The accessibility service. Decides what shows and when, loads the weather, and recovers if the Home button gets stuck on Amazon's screen |
| `WeatherView` | Draws the weather |
| `StockPrices`, `StockStream` | Draw the stocks, check prices every minute, and receive live prices |
| `Headlines` | Loads and rotates the news |
| `InfoScreen` | Draws the info screen and loads "On this day" |
| `Scores` | Loads scores and arranges active leagues into pages |
| `Connection` | Measures response time |
| `Palette` | Every color that carries a meaning |

### Design decisions

- **Overlays instead of a launcher.** Projectivy already does the home screen well, so the app only draws on top of it.
- **An accessibility service** is what lets an app on Fire OS know which window is open and draw over it.
- **Built without Gradle or Android Studio.** `build.ps1` calls the Android tools directly, which keeps the download small.
- **Live stock prices** come over a WebSocket, only while the market is open and the prices are showing. Checking every second would be wasteful.
- **Soccer** loads one worldwide list per day, then refreshes only leagues with a live game, because a busy day is over 3 MB.
- **Retries** start at every 3 seconds, as Wi-Fi is often still connecting after a restart, then slow down.
- **Ages are measured from startup, not the clock,** which can be wrong just after a restart.

### Permissions and privacy

| Permission | Why |
|---|---|
| Internet | To load the data |
| Accessibility | To know when the home screen opens, and to draw on it |

The accessibility service is set up so that Android **doesn't let it read screen content**. It hears about selection moves only on the home screen, and button presses only while the info screen is showing, so it can clear it. None of that is stored or sent.

The app stores only the last weather reading. It contacts Open-Meteo, Yahoo Finance, your news feed, ESPN, Wikipedia, and Cloudflare or Google for the response time. They see your internet address, and Open-Meteo gets your city's coordinates.

## The scripts

| Script | What it does |
|---|---|
| `setup.ps1` | Everything, from downloads to a working screen |
| `get-tools.ps1` | Downloads the tools into `.tools` and verifies them |
| `build.ps1` | Turns `config.json` into resources and builds the app |
| `install.ps1` | Installs or updates the app and switches it on |
| `check.ps1` | Tests that everything works on the TV |
| `debloat.ps1` | Optional: turns off Amazon extras |
| `build-home-redirect.ps1` | Optional: the faster Home button |
| `uninstall.ps1` | Removes everything and restores your settings |
| `common.ps1` | Shared helpers |

## Add your own widget

1. Create a class with `show()`, `hide()` and `close()`, using [`Headlines.java`](../app/src/io/github/lortegatorben/firetvhome/Headlines.java) as a model.
2. Load data on a background thread, and only while the widget is showing.
3. Create it in `OverlayService.onServiceConnected()`, then call its methods from `show()`, `hide()` and `onDestroy()`.
4. Positions are in pixels on a 1920 × 1080 screen.
5. Run `build.ps1`, `install.ps1` and `check.ps1`.
