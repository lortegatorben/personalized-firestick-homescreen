# Widgets

There are two views. The **top row** is always on your home screen. The **info screen** covers your apps after about 30 seconds without a button press, and any button except volume clears it.

Everything disappears while you're using an app.

![The whole info screen](images/info-screen.png)

On the info screen, scores fill the middle. "On this day", the world clocks and internet status sit along the bottom.

| Widget | Where | Updates | Source |
|---|---|---|---|
| [News](#news) | Top row | Every hour | BBC News, or any RSS feed |
| [Stocks](#stocks) | Top row | Live, up to once a second | Yahoo Finance |
| [Weather](#weather) | Top row | Every 15 minutes | Open-Meteo |
| [Sports scores](#sports-scores) | Info screen | About every minute during games | ESPN |
| [On this day](#on-this-day) | Info screen | Daily | Wikipedia |
| [World clocks](#world-clocks) | Info screen | Always current | The Fire TV's clock |
| [Internet status](#internet-status) | Info screen | Every 15 seconds | Cloudflare or Google |

Widgets only update while they're showing. If one can't update, it hides or shows a dash rather than old information.

## News

![A headline with a colored bar beside it](images/headlines.png)

The top 10 headlines, one at a time for 10 seconds each. The colored bar changes with every story.

**Change it:** `news` in `config.json` takes any RSS feed.

## Stocks

![Two stocks with their price and change](images/stocks.png)

The price and the change since the previous close. The bigger the move, the stronger the green or red. While the US market is open, prices arrive live and flash when they change. After hours you see the closing price.

**Change it:** `stocks` in `config.json`, 1 to 3 symbols.

## Weather

![A moon behind a cloud, and the temperature](images/weather.png)

The current conditions and temperature. The temperature's color runs from icy blue through teal and gold to orange.

**Change it:** `city` and `temperatureUnit` in `config.json`.

## Sports scores

![NFL scores in team colors](images/nfl.png)

Only leagues that are playing appear: those with a live game, a game today or a result from last night. Pages change every 15 seconds, with live leagues first.

- **Winners** are in their team's color with a glow, and losers are gray.
- **Ties, live games and upcoming games** show both teams in color.
- **Live games** have a pulsing gold dot and come first.

![NBA scores with a live game](images/nba.png)

| Page | Leagues |
|---|---|
| NFL | The current week |
| NBA, MLB | Today and last night |
| European soccer | Champions League, Europa League, Conference League, the top English, Spanish, Italian, German, French, Portuguese and Dutch leagues, national cups and national teams |
| North American soccer | MLS and Liga MX |

![European soccer grouped by league](images/soccer.png)

Soccer is grouped by competition, from two days ago to two days ahead.

**Change it:** the leagues are in the `LEAGUES` list in [`Scores.java`](../app/src/io/github/lortegatorben/firetvhome/Scores.java).

## On this day

![A year and an event from history](images/on-this-day.png)

Events from today's date in history, 20 seconds each. The year's color depends on its era. Most grim events, such as disasters and attacks, are filtered out.

## World clocks

![Seattle, London and Mumbai](images/world-clocks.png)

Gold means it's daytime there, and blue means night. The day appears when it's different from yours.

**Change it:** `clocks` in `config.json`, 1 to 3 cities.

## Internet status

![Good, with the response time and a graph of recent checks](images/internet.png)

How quickly your connection responds, which matters for video calls and games. It isn't a download speed test. The graph covers the last 10 minutes, and gray dots are checks still to come.

| Color | Meaning |
|---|---|
| Green | Good, under 60 ms |
| Gold | Fair, under 150 ms |
| Orange | Slow |
| Red | Offline |
