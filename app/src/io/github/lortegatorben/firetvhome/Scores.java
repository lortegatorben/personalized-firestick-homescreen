package io.github.lortegatorben.firetvhome;

import android.graphics.Color;
import android.os.SystemClock;
import android.util.JsonReader;
import android.util.JsonToken;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;

/** Scores from ESPN for the leagues that are playing, arranged into pages. */
final class Scores {
    static final int COLUMNS = 4;

    private static final String TAG = "FireTvHome";
    private static final String BASE = "https://site.api.espn.com/apis/site/v2/sports/";
    private static final String AGENT = "FireTvHome/1.0 (https://github.com/lortegatorben/personalized-firestick-homescreen)";
    private static final long SOON_MS = 15 * 60 * 1000L;
    private static final long DAY_MS = 24 * 60 * 60 * 1000L;

    // Days around today, nearest first, so the most useful ones appear first.
    private static final int[] SOCCER_DAYS = {0, -1, 1, -2, 2};
    private static final int[] US_DAYS = {0, -1};
    private static final long LIVE_MS = 55 * 1000L;
    // Results stay up until early the next afternoon.
    private static final long LAST_NIGHT_MS = 18 * 60 * 60 * 1000L;
    private static final int MOST_ROWS = 4;
    private static final int PER_LEAGUE = 8;
    private static final int PER_AMERICAN_LEAGUE = COLUMNS * MOST_ROWS;
    private static final int SOCCER_PAGES = 3;
    private static final int SHELVES = 2;

    // The NBA and MLB feeds also list every local channel, which wouldn't help or fit.
    private static final Set<String> NATIONAL = new HashSet<>(Arrays.asList("ABC", "ESPN", "ESPN2", "NBC", "NBCSN",
            "Peacock", "Prime Video", "TNT", "NBA TV", "FOX", "FS1", "TBS", "truTV", "Apple TV", "MLB Network", "Netflix"));

    // The feed covers the whole world; these are shown, most important first.
    private static final League[] LEAGUES = {
            new League(775, "uefa.champions", "CHAMPIONS LEAGUE", Color.rgb(110, 150, 255)),
            new League(776, "uefa.europa", "EUROPA LEAGUE", Color.rgb(255, 140, 50)),
            new League(20296, "uefa.europa.conf", "CONFERENCE LEAGUE", Color.rgb(80, 215, 120)),
            new League(5462, "uefa.super_cup", "UEFA SUPER CUP", Color.rgb(110, 150, 255)),
            new League(781, "uefa.euro", "EUROPEAN CHAMPIONSHIP", Color.rgb(90, 180, 255)),
            new League(2395, "uefa.nations", "NATIONS LEAGUE", Color.rgb(90, 200, 230)),
            new League(3947, "uefa.euroq", "EURO QUALIFYING", Color.rgb(90, 180, 255)),
            new League(786, "fifa.worldq.uefa", "WORLD CUP QUALIFYING", Color.rgb(240, 200, 90)),
            new League(700, "eng.1", "PREMIER LEAGUE", Color.rgb(214, 110, 255)),
            new League(740, "esp.1", "LALIGA", Color.rgb(255, 98, 88)),
            new League(730, "ita.1", "SERIE A", Color.rgb(70, 170, 255)),
            new League(720, "ger.1", "BUNDESLIGA", Color.rgb(255, 84, 100)),
            new League(710, "fra.1", "LIGUE 1", Color.rgb(200, 235, 70)),
            new League(3918, "eng.fa", "FA CUP", Color.rgb(255, 120, 130)),
            new League(3920, "eng.league_cup", "CARABAO CUP", Color.rgb(100, 220, 140)),
            new League(3951, "esp.copa_del_rey", "COPA DEL REY", Color.rgb(255, 190, 80)),
            new League(8102, "esp.super_cup", "SPANISH SUPER CUP", Color.rgb(255, 190, 80)),
            new League(3956, "ita.coppa_italia", "COPPA ITALIA", Color.rgb(100, 210, 150)),
            new League(8103, "ita.super_cup", "ITALIAN SUPER CUP", Color.rgb(100, 210, 150)),
            new League(3954, "ger.dfb_pokal", "GERMAN CUP", Color.rgb(240, 205, 90)),
            new League(3952, "fra.coupe_de_france", "COUPE DE FRANCE", Color.rgb(120, 165, 255)),
            new League(715, "por.1", "PRIMEIRA LIGA", Color.rgb(90, 215, 130)),
            new League(725, "ned.1", "EREDIVISIE", Color.rgb(255, 150, 70)),
            new League(770, "usa.1", "MLS", Color.rgb(90, 170, 255), true),
            new League(760, "mex.1", "LIGA MX", Color.rgb(80, 220, 130), true)};

    // Everything else in the feeds is skipped while reading, as a busy day is over a megabyte.
    private static final Set<String> KEPT = new HashSet<>(Arrays.asList("events", "uid", "date", "season", "week",
            "number", "status", "type", "state", "name", "shortDetail", "displayClock", "competitions", "timeValid",
            "competitors", "homeAway", "score", "winner", "team", "abbreviation", "shortDisplayName", "color",
            "alternateColor", "broadcasts", "names"));

    static final class Side {
        String name = "";
        String score = "";
        boolean won;
        int color;
    }

    static final class Game {
        Side top = new Side();
        Side bottom = new Side();
        String state = "";
        String channels = "";
        long start;
        boolean soccer;
        boolean scheduled;
        boolean timeKnown;
        boolean datedResult;
        private String feedStatus = "";
        int league;

        boolean live() {
            return state.equals("in");
        }

        boolean over() {
            return state.equals("post");
        }

        String status() {
            return !scheduled ? feedStatus : soccer ? dayName(start) : dayName(start) + " " + startTime();
        }

        /** The smaller second line, or nothing. */
        String detail() {
            if (over()) {
                String day = dayName(start);
                return soccer || datedResult && !day.equals("Today") ? day : "";
            }
            return !soccer ? channels : scheduled ? startTime() : "";
        }

        private String startTime() {
            return timeKnown ? time(start) : "TBD";
        }

        boolean liveOrSoon() {
            // One that's hours late has been called off without the feed saying so.
            return live() || state.equals("pre") && start < now() + SOON_MS && start > now() - 6 * 60 * 60 * 1000L;
        }

        /** On now, some time today, or last night. */
        boolean current() {
            return live() || dayName(start).equals("Today")
                    || over() && start <= now() && start > now() - LAST_NIGHT_MS;
        }
    }

    static final class Section {
        String title = "";
        int color;
        List<Game> games = new ArrayList<>();

        int columns() {
            return Math.min(COLUMNS, games.size());
        }

        int rows() {
            return (games.size() + COLUMNS - 1) / COLUMNS;
        }
    }

    static final class Page {
        final String title;
        final boolean soccer;
        String key = "";
        /** Sections side by side share a shelf. */
        final List<List<Section>> shelves = new ArrayList<>();

        Page(String title, boolean soccer) {
            this.title = title;
            this.soccer = soccer;
        }

        boolean live() {
            for (List<Section> shelf : shelves) {
                for (Section section : shelf) {
                    for (Game game : section.games) {
                        if (game.live()) {
                            return true;
                        }
                    }
                }
            }
            return false;
        }
    }

    static final class Nfl {
        String title = "NFL";
        List<Game> games = new ArrayList<>();
    }

    private static final class League {
        final int id;
        final String slug;
        final String title;
        final int color;
        final boolean american;

        League(int id, String slug, String title, int color) {
            this(id, slug, title, color, false);
        }

        League(int id, String slug, String title, int color, boolean american) {
            this.id = id;
            this.slug = slug;
            this.american = american;
            this.title = title;
            this.color = color;
        }
    }

    private static final class Day {
        List<Game> games = new ArrayList<>();
        long loadedAt;
        final Map<Integer, Long> leaguesAt = new HashMap<>();
    }

    /** Remembers each day's games, so finished days are only loaded once. Used on one thread only. */
    static final class Daily {
        private final Map<String, Day> days = new HashMap<>();
        private final String sport;
        private final boolean soccer;
        private final int[] offsets;

        private Daily(String sport, int[] offsets) {
            this.sport = sport;
            soccer = sport.equals("soccer");
            this.offsets = offsets;
        }

        static Daily soccer() {
            return new Daily("soccer", SOCCER_DAYS);
        }

        static Daily nba() {
            return new Daily("basketball/nba", US_DAYS);
        }

        static Daily mlb() {
            return new Daily("baseball/mlb", US_DAYS);
        }

        /** Loads the next thing that needs it. Returns false when everything is up to date. */
        boolean loadNext() throws IOException, JSONException, ParseException {
            SimpleDateFormat name = new SimpleDateFormat("yyyyMMdd", Locale.US);
            Set<String> wanted = new HashSet<>();
            for (int offset : offsets) {
                wanted.add(name.format(day(offset)));
            }
            days.keySet().retainAll(wanted);
            for (int offset : offsets) {
                String key = name.format(day(offset));
                Day known = days.get(key);
                if (known == null || SystemClock.elapsedRealtime() - known.loadedAt > lasts(known, offset)) {
                    Day fresh = new Day();
                    fresh.games = soccer ? soccerGames(fetch(BASE + "soccer/all/scoreboard?limit=900&dates=" + key))
                            : usGames(fetch(BASE + sport + "/scoreboard?dates=" + key));
                    fresh.loadedAt = SystemClock.elapsedRealtime();
                    days.put(key, fresh);
                    return true;
                }
                if (soccer && refreshLeague(known, key)) {
                    return true;
                }
            }
            return false;
        }

        /** A busy day of world soccer is over 3 MB, so while games are on, only their own league is loaded. */
        private static boolean refreshLeague(Day day, String key) throws IOException, JSONException, ParseException {
            for (Game game : day.games) {
                Long loaded = day.leaguesAt.get(game.league);
                long at = loaded == null ? day.loadedAt : loaded;
                if (!game.liveOrSoon() || SystemClock.elapsedRealtime() - at < LIVE_MS) {
                    continue;
                }
                int league = game.league;
                day.leaguesAt.put(league, SystemClock.elapsedRealtime());
                List<Game> fresh = soccerGames(fetch(BASE + "soccer/" + LEAGUES[league].slug + "/scoreboard?dates=" + key));
                if (!fresh.isEmpty()) {
                    List<Game> games = new ArrayList<>();
                    for (Game old : day.games) {
                        if (old.league != league) {
                            games.add(old);
                        }
                    }
                    games.addAll(fresh);
                    day.games = games;
                }
                return true;
            }
            return false;
        }

        private static Date day(int offset) {
            Calendar calendar = Calendar.getInstance();
            calendar.setTimeInMillis(now());
            calendar.add(Calendar.DAY_OF_YEAR, offset);
            return calendar.getTime();
        }

        private long lasts(Day day, int offset) {
            boolean finished = true;
            for (Game game : day.games) {
                if (!soccer && game.liveOrSoon()) {
                    return LIVE_MS;
                }
                finished &= game.over();
            }
            return offset < 0 && finished ? 2 * DAY_MS : offset > 0 ? 3 * 60 * 60 * 1000L
                    : soccer ? 60 * 60 * 1000L : SOON_MS;
        }

        List<Game> games() {
            List<Game> all = new ArrayList<>();
            for (Day day : days.values()) {
                all.addAll(day.games);
            }
            return all;
        }
    }

    private Scores() {
    }

    static long now() {
        return System.currentTimeMillis();
    }

    static Nfl nfl() throws IOException, JSONException, ParseException {
        JSONObject json = fetch(BASE + "football/nfl/scoreboard");
        Nfl nfl = new Nfl();
        JSONObject season = json.optJSONObject("season");
        JSONObject week = json.optJSONObject("week");
        int type = season == null ? 0 : season.optInt("type");
        int number = week == null ? 0 : week.optInt("number");
        nfl.title = type == 3 ? "NFL PLAYOFFS" : number == 0 ? "NFL"
                : (type == 1 ? "NFL PRESEASON  \u00B7  WEEK " : "NFL  \u00B7  WEEK ") + number;
        JSONArray events = json.getJSONArray("events");
        for (int i = 0; i < events.length(); i++) {
            JSONObject event = events.getJSONObject(i);
            JSONObject match = event.getJSONArray("competitions").getJSONObject(0);
            Game game = game(event, match, false);
            if (!game.over()) {
                JSONArray broadcasts = match.optJSONArray("broadcasts");
                JSONArray names = broadcasts == null || broadcasts.length() == 0 ? null
                        : broadcasts.getJSONObject(0).optJSONArray("names");
                for (int k = 0; names != null && k < names.length(); k++) {
                    game.channels += (k == 0 ? "" : " / ") + names.getString(k);
                }
            }
            nfl.games.add(game);
        }
        Collections.sort(nfl.games, ORDER);
        return nfl;
    }

    private static List<Game> usGames(JSONObject json) throws JSONException, ParseException {
        List<Game> list = new ArrayList<>();
        JSONArray events = json.optJSONArray("events");
        for (int i = 0; events != null && i < events.length(); i++) {
            JSONObject event = events.getJSONObject(i);
            JSONObject match = event.getJSONArray("competitions").getJSONObject(0);
            Game game = game(event, match, false);
            game.datedResult = true;
            if (!game.over()) {
                JSONArray broadcasts = match.optJSONArray("broadcasts");
                for (int k = 0; broadcasts != null && k < broadcasts.length(); k++) {
                    JSONArray names = broadcasts.getJSONObject(k).optJSONArray("names");
                    for (int n = 0; names != null && n < names.length(); n++) {
                        if (NATIONAL.contains(names.getString(n))) {
                            game.channels += (game.channels.isEmpty() ? "" : " / ") + names.getString(n);
                        }
                    }
                }
            }
            list.add(game);
        }
        return list;
    }

    private static List<Game> soccerGames(JSONObject json) throws JSONException, ParseException {
        List<Game> list = new ArrayList<>();
        JSONArray events = json.optJSONArray("events");
        for (int i = 0; events != null && i < events.length(); i++) {
            JSONObject event = events.getJSONObject(i);
            int league = league(event.optString("uid"));
            if (league < 0) {
                continue;
            }
            JSONObject match = event.getJSONArray("competitions").getJSONObject(0);
            Game game = game(event, match, true);
            game.league = league;
            list.add(game);
        }
        return list;
    }

    private static int league(String uid) {
        for (int i = 0; i < LEAGUES.length; i++) {
            if (uid.contains("~l:" + LEAGUES[i].id + "~")) {
                return i;
            }
        }
        return -1;
    }

    /** The home team goes on top in soccer and at the bottom in the NFL. */
    private static Game game(JSONObject event, JSONObject match, boolean soccer) throws JSONException, ParseException {
        SimpleDateFormat utc = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm'Z'", Locale.US);
        utc.setTimeZone(TimeZone.getTimeZone("UTC"));
        JSONObject type = event.getJSONObject("status").getJSONObject("type");
        Game game = new Game();
        game.start = utc.parse(event.getString("date")).getTime();
        game.state = type.optString("state");
        game.feedStatus = type.optString("shortDetail");
        game.soccer = soccer;
        game.scheduled = type.optString("name").equals("STATUS_SCHEDULED");
        game.timeKnown = match.optBoolean("timeValid", true);
        JSONArray teams = match.getJSONArray("competitors");
        for (int i = 0; i < teams.length(); i++) {
            JSONObject entry = teams.getJSONObject(i);
            JSONObject team = entry.getJSONObject("team");
            Side side = entry.optString("homeAway").equals("home") == soccer ? game.top : game.bottom;
            side.name = team.optString(soccer ? "shortDisplayName" : "abbreviation", team.optString("abbreviation"));
            side.score = game.state.equals("pre") ? "" : entry.optString("score");
            side.won = entry.optBoolean("winner");
            side.color = Palette.team(team.optString("color"), team.optString("alternateColor"));
        }
        return game;
    }

    private static String time(long start) {
        return new SimpleDateFormat("h:mm a", Locale.US).format(new Date(start));
    }

    private static String dayName(long start) {
        SimpleDateFormat day = new SimpleDateFormat("yyyyMMdd", Locale.US);
        return day.format(new Date(start)).equals(day.format(new Date(now()))) ? "Today"
                : new SimpleDateFormat("EEE", Locale.US).format(new Date(start));
    }

    /** Live games first, then the next ones, then the latest results. */
    private static final Comparator<Game> ORDER = new Comparator<Game>() {
        private int rank(Game game) {
            return game.live() ? 0 : game.over() ? 2 : 1;
        }

        @Override
        public int compare(Game a, Game b) {
            if (rank(a) != rank(b)) {
                return Integer.compare(rank(a), rank(b));
            }
            return a.over() ? Long.compare(b.start, a.start) : Long.compare(a.start, b.start);
        }
    };

    private static final Comparator<Game> NEAREST = new Comparator<Game>() {
        private long distance(Game game) {
            return game.live() ? -1 : Math.abs(game.start - now());
        }

        @Override
        public int compare(Game a, Game b) {
            return Long.compare(distance(a), distance(b));
        }
    };

    /** Leagues with a live game, a game today or a result from last night. Live ones first, then the next to start. */
    static List<Page> pages(Nfl nfl, List<Game> nba, List<Game> mlb, List<Game> soccer) {
        List<List<Page>> groups = new ArrayList<>();
        if (nfl != null && active(nfl.games)) {
            groups.add(Collections.singletonList(grid(nfl.title, nfl.games)));
        }
        if (active(nba)) {
            groups.add(Collections.singletonList(grid("NBA", nba)));
        }
        if (active(mlb)) {
            groups.add(Collections.singletonList(grid("MLB", mlb)));
        }
        groups.add(soccerPages("EUROPEAN SOCCER", sections(soccer, false, PER_LEAGUE)));
        groups.add(soccerPages("NORTH AMERICAN SOCCER", sections(soccer, true, PER_AMERICAN_LEAGUE)));
        Collections.sort(groups, new Comparator<List<Page>>() {
            @Override
            public int compare(List<Page> a, List<Page> b) {
                return Long.compare(urgency(a), urgency(b));
            }
        });
        List<Page> pages = new ArrayList<>();
        for (List<Page> group : groups) {
            for (int i = 0; i < group.size(); i++) {
                group.get(i).key = group.get(i).title + i;
                pages.add(group.get(i));
            }
        }
        return pages;
    }

    private static boolean active(List<Game> games) {
        for (Game game : games) {
            if (game.current()) {
                return true;
            }
        }
        return false;
    }

    private static long urgency(List<Page> pages) {
        long next = Long.MAX_VALUE;
        for (Page page : pages) {
            for (List<Section> shelf : page.shelves) {
                for (Section section : shelf) {
                    next = Math.min(next, urgency(section));
                }
            }
        }
        return next;
    }

    private static long urgency(Section section) {
        long next = Long.MAX_VALUE;
        for (Game game : section.games) {
            if (game.live()) {
                return 0;
            } else if (!game.over() && game.current()) {
                next = Math.min(next, game.start);
            }
        }
        return next;
    }

    private static Page grid(String title, List<Game> games) {
        List<Game> sorted = new ArrayList<>(games);
        Collections.sort(sorted, ORDER);
        Section section = new Section();
        section.games = new ArrayList<>(sorted.subList(0, Math.min(sorted.size(), COLUMNS * MOST_ROWS)));
        Page page = new Page(title, false);
        page.shelves.add(new ArrayList<>(Collections.singletonList(section)));
        return page;
    }

    private static List<Section> sections(List<Game> games, boolean american, int most) {
        List<Section> live = new ArrayList<>();
        List<Section> rest = new ArrayList<>();
        for (int i = 0; i < LEAGUES.length; i++) {
            if (LEAGUES[i].american != american) {
                continue;
            }
            Section section = new Section();
            section.title = LEAGUES[i].title;
            section.color = LEAGUES[i].color;
            for (Game game : games) {
                if (game.league == i) {
                    section.games.add(game);
                }
            }
            if (!active(section.games)) {
                continue;
            }
            Collections.sort(section.games, NEAREST);
            section.games = new ArrayList<>(section.games.subList(0, Math.min(most, section.games.size())));
            Collections.sort(section.games, ORDER);
            (section.games.get(0).live() ? live : rest).add(section);
        }
        live.addAll(rest);
        return live;
    }

    /** Up to two shelves and four rows to a page. Competitions with few games share a shelf. */
    private static List<Page> soccerPages(String title, List<Section> sections) {
        List<Page> pages = new ArrayList<>();
        for (Section section : sections) {
            if (section.rows() == 1 && addToShelf(pages, section)) {
                continue;
            }
            Page last = pages.isEmpty() ? null : pages.get(pages.size() - 1);
            if (last == null || last.shelves.size() == SHELVES
                    || last.shelves.get(0).get(0).rows() + section.rows() > MOST_ROWS) {
                if (pages.size() == SOCCER_PAGES) {
                    continue;
                }
                last = new Page(title, true);
                pages.add(last);
            }
            last.shelves.add(new ArrayList<>(Collections.singletonList(section)));
        }
        return pages;
    }

    private static boolean addToShelf(List<Page> pages, Section section) {
        for (Page page : pages) {
            for (List<Section> shelf : page.shelves) {
                int used = section.columns();
                boolean single = true;
                for (Section other : shelf) {
                    used += other.columns();
                    single &= other.rows() == 1;
                }
                if (single && used <= COLUMNS) {
                    shelf.add(section);
                    return true;
                }
            }
        }
        return false;
    }

    private static JSONObject fetch(String address) throws IOException, JSONException {
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        connection.setConnectTimeout(8000);
        connection.setReadTimeout(15000);
        connection.setRequestProperty("User-Agent", AGENT);
        try (JsonReader reader = new JsonReader(new InputStreamReader(
                new BufferedInputStream(connection.getInputStream(), 16 * 1024), StandardCharsets.UTF_8))) {
            return (JSONObject) read(reader);
        } catch (ClassCastException e) {
            Log.w(TAG, "Unexpected answer from " + address);
            throw new IOException(e);
        } finally {
            connection.disconnect();
        }
    }

    private static Object read(JsonReader reader) throws IOException, JSONException {
        JsonToken token = reader.peek();
        if (token == JsonToken.BEGIN_OBJECT) {
            JSONObject object = new JSONObject();
            reader.beginObject();
            while (reader.hasNext()) {
                String name = reader.nextName();
                if (KEPT.contains(name)) {
                    object.put(name, read(reader));
                } else {
                    reader.skipValue();
                }
            }
            reader.endObject();
            return object;
        } else if (token == JsonToken.BEGIN_ARRAY) {
            JSONArray array = new JSONArray();
            reader.beginArray();
            while (reader.hasNext()) {
                array.put(read(reader));
            }
            reader.endArray();
            return array;
        } else if (token == JsonToken.BOOLEAN) {
            return reader.nextBoolean();
        } else if (token == JsonToken.NULL) {
            reader.nextNull();
            return null;
        }
        return reader.nextString();
    }
}
