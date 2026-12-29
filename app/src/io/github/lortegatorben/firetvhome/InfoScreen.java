package io.github.lortegatorben.firetvhome;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.SystemClock;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

/** Covers the apps with sports scores and "On this day" when the home screen is left alone. */
final class InfoScreen {
    private static final String TAG = "FireTvHome";
    private static final String AGENT = "FireTvHome/1.0 (https://github.com/lortegatorben/personalized-firestick-homescreen)";
    // Just after Projectivy hides its apps, which is set to 30 seconds (Launcher Idle Mode).
    private static final long IDLE_MS = 31 * 1000L;
    private static final long APPEAR_MS = 700;
    private static final long FADE_MS = 900;
    private static final long PAGE_MS = 15 * 1000L;
    private static final long FACT_MS = 20 * 1000L;
    private static final long LIVE_REFRESH_MS = 60 * 1000L;
    private static final long REFRESH_MS = 15 * 60 * 1000L;
    private static final long RETRY_MS = 5 * 60 * 1000L;
    // Everything moves a little now and then, so nothing sits on the same pixels for long.
    private static final long SHIFT_MS = 3 * 60 * 1000L;
    private static final int[][] SHIFTS = {{0, 0}, {14, 8}, {-14, 8}, {-14, -8}, {14, -8}};

    // Below the row with the headlines, stocks, weather and clock.
    private static final int TOP = 170;
    private static final int WIDTH = 1920;
    private static final int HEIGHT = 1080 - TOP;

    private static final Pattern GRIM = Pattern.compile("\\b(kill\\w*|dead|deaths?|die[ds]?|dying|crash\\w*|"
            + "attack\\w*|bomb\\w*|massacre\\w*|murder\\w*|assassinat\\w*|execut\\w*|terroris\\w*|shoot\\w*|shot|"
            + "casualt\\w*|injur\\w*|genocide|suicide|earthquake|disaster|hijack\\w*|slaughter\\w*|victims?|"
            + "imprison\\w*|raid\\w*|invade\\w*|invasion|war|bod(?:y|ies)|corpses?|remains|missing|kidnap\\w*|abduct\\w*|hostages?|rape\\w*|abus\\w*|"
            + "fire|burn\\w*|sank|sink\\w*|sunk|collaps\\w*|explo\\w*|wound\\w*|fatal\\w*|lynch\\w*|riots?|famine|"
            + "epidemic|pandemic|flood\\w*|tsunami|hurricane|cyclone|coup|convict\\w*|sentenced)\\b", Pattern.CASE_INSENSITIVE);

    interface Listener {
        void onInfoShown(boolean shown);
    }

    private static final class Fact {
        final int year;
        final String text;

        Fact(int year, String text) {
            this.year = year;
            this.text = text;
        }
    }

    /** Fades something out, swaps it, and fades it back in. */
    private final class Fader {
        float alpha = 1;
        private ValueAnimator animator;

        void swap(final Runnable change) {
            cancel();
            animator = ValueAnimator.ofFloat(1, -1);
            animator.setDuration(FADE_MS);
            animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                private boolean changed;

                @Override
                public void onAnimationUpdate(ValueAnimator a) {
                    float value = (float) a.getAnimatedValue();
                    if (value <= 0 && !changed) {
                        changed = true;
                        change.run();
                    }
                    alpha = Math.abs(value);
                    redraw();
                }
            });
            animator.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator a) {
                    alpha = 1;
                    redraw();
                }
            });
            animator.start();
        }

        void cancel() {
            if (animator != null) {
                animator.removeAllListeners();
                animator.removeAllUpdateListeners();
                animator.cancel();
                animator = null;
            }
            alpha = 1;
        }
    }

    private final Context context;
    private final Listener listener;
    private final WindowManager windows;
    private final Handler main;
    private final ExecutorService network = Executors.newSingleThreadExecutor();
    private final ExecutorService dailyNetwork = Executors.newSingleThreadExecutor();
    private final DailyLoader soccer = new DailyLoader(Scores.Daily.soccer());
    private final DailyLoader nba = new DailyLoader(Scores.Daily.nba());
    private final DailyLoader mlb = new DailyLoader(Scores.Daily.mlb());
    private final Fader pageFader = new Fader();
    private final Fader factFader = new Fader();
    private final Runnable idle = new Runnable() {
        @Override
        public void run() {
            wanted = true;
            loadNfl();
            nba.load();
            mlb.load();
            soccer.load();
            loadFacts();
            showIfReady();
        }
    };
    private final Runnable nflRefresh = new Runnable() {
        @Override
        public void run() {
            loadNfl();
        }
    };
    private final Runnable factsRefresh = new Runnable() {
        @Override
        public void run() {
            loadFacts();
        }
    };
    private final Runnable nextPage = new Runnable() {
        @Override
        public void run() {
            main.postDelayed(nextPage, PAGE_MS);
            if (pages.size() > 1) {
                pageFader.swap(new Runnable() {
                    @Override
                    public void run() {
                        page++;
                    }
                });
            }
        }
    };
    private final Runnable nextFact = new Runnable() {
        @Override
        public void run() {
            main.postDelayed(nextFact, FACT_MS);
            if (facts.size() > 1) {
                factFader.swap(new Runnable() {
                    @Override
                    public void run() {
                        fact++;
                    }
                });
            }
        }
    };
    private final Runnable shift = new Runnable() {
        @Override
        public void run() {
            shifts++;
            redraw();
            main.postDelayed(shift, SHIFT_MS);
        }
    };
    /** Keeps the glow drifting, and the dot beside live games pulsing. */
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            redraw();
            Scores.Page shown = page();
            main.postDelayed(tick, shown != null && shown.live() ? 125 : 1000);
        }
    };

    private final Connection connection;
    private Scores.Nfl nfl;
    private long nflAt;
    private boolean nflLoading;
    private int nflFailures;
    private List<Scores.Page> pages = Collections.emptyList();
    private int page;
    private List<Fact> facts = Collections.emptyList();
    private String factsDay = "";
    private boolean factsLoading;
    private int factsFailures;
    private int fact;
    private int shifts;
    private boolean wanted;
    private InfoView view;

    InfoScreen(Context context, Listener listener, WindowManager windows, Handler main) {
        this.context = context;
        this.listener = listener;
        this.windows = windows;
        this.main = main;
        connection = new Connection(main, context.getResources().getStringArray(R.array.latency_hosts), new Runnable() {
            @Override
            public void run() {
                redraw();
            }
        });
    }

    /** The home screen appeared or the remote was used: show the apps and start waiting again. */
    void restart() {
        stop();
        main.postDelayed(idle, IDLE_MS);
    }

    void stop() {
        wanted = false;
        for (Runnable task : new Runnable[] {idle, nflRefresh, soccer, nba, mlb, factsRefresh, nextPage, nextFact, shift, tick}) {
            main.removeCallbacks(task);
        }
        pageFader.cancel();
        factFader.cancel();
        connection.stop();
        if (view != null) {
            view.animate().cancel();
            windows.removeViewImmediate(view);
            view = null;
            listener.onInfoShown(false);
        }
    }

    void close() {
        stop();
        network.shutdownNow();
        dailyNetwork.shutdownNow();
        connection.close();
    }

    private void redraw() {
        if (view != null) {
            view.invalidate();
        }
    }

    private Scores.Page page() {
        return pages.isEmpty() ? null : pages.get(page % pages.size());
    }

    /** Only covers the apps once there's something to show. */
    private void showIfReady() {
        if (!wanted) {
            return;
        }
        if (view != null) {
            redraw();
            return;
        }
        if (pages.isEmpty() && !factsCurrent()) {
            return;
        }
        page = 0;
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(WIDTH, HEIGHT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.LEFT;
        params.x = 0;
        params.y = TOP;
        params.setTitle("InfoScreen");
        view = new InfoView(context);
        view.setAlpha(0f);
        windows.addView(view, params);
        view.animate().alpha(1f).setDuration(APPEAR_MS);
        main.postDelayed(nextPage, PAGE_MS);
        main.postDelayed(nextFact, FACT_MS);
        main.postDelayed(shift, SHIFT_MS);
        main.post(tick);
        connection.start();
        listener.onInfoShown(true);
    }

    private void updatePages() {
        Scores.Page shown = page();
        pages = Scores.pages(nfl, nba.games, mlb.games, soccer.games);
        // The order can change as games start and finish, but the page being read stays put.
        for (int i = 0; shown != null && i < pages.size(); i++) {
            if (pages.get(i).key.equals(shown.key)) {
                page = i;
            }
        }
    }

    private long nflEvery() {
        for (Scores.Game game : nfl == null ? Collections.<Scores.Game>emptyList() : nfl.games) {
            if (game.liveOrSoon()) {
                return LIVE_REFRESH_MS;
            }
        }
        return REFRESH_MS;
    }

    private void loadNfl() {
        main.removeCallbacks(nflRefresh);
        if (!wanted || nflLoading) {
            return;
        }
        long age = SystemClock.elapsedRealtime() - nflAt;
        if (nflAt > 0 && age < nflEvery()) {
            main.postDelayed(nflRefresh, nflEvery() - age);
            return;
        }
        nflLoading = true;
        network.execute(new Runnable() {
            @Override
            public void run() {
                Scores.Nfl loaded = null;
                try {
                    loaded = Scores.nfl();
                } catch (Exception e) {
                    Log.w(TAG, "No NFL scores", e);
                }
                final Scores.Nfl result = loaded;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        nflLoading = false;
                        nflFailures = result != null ? 0 : nflFailures + 1;
                        if (result != null) {
                            nfl = result;
                            nflAt = SystemClock.elapsedRealtime();
                            updatePages();
                        }
                        if (wanted) {
                            showIfReady();
                            main.removeCallbacks(nflRefresh);
                            main.postDelayed(nflRefresh, result != null ? nflEvery()
                                    : StockPrices.retryDelay(nflFailures, RETRY_MS));
                        }
                    }
                });
            }
        });
    }

    /** Loads one day at a time, so the first games appear without waiting for the rest. */
    private final class DailyLoader implements Runnable {
        private final Scores.Daily feed;
        List<Scores.Game> games = Collections.emptyList();
        private boolean loading;
        private int failures;

        DailyLoader(Scores.Daily feed) {
            this.feed = feed;
        }

        @Override
        public void run() {
            load();
        }

        void load() {
            main.removeCallbacks(this);
            if (!wanted || loading) {
                return;
            }
            loading = true;
            dailyNetwork.execute(new Runnable() {
                @Override
                public void run() {
                    boolean loaded = false;
                    boolean failed = false;
                    try {
                        loaded = feed.loadNext();
                    } catch (Exception e) {
                        failed = true;
                        Log.w(TAG, "No scores", e);
                    }
                    final List<Scores.Game> result = loaded ? feed.games() : null;
                    final boolean problem = failed;
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            finished(result, problem);
                        }
                    });
                }
            });
        }

        private void finished(List<Scores.Game> result, boolean problem) {
            loading = false;
            failures = problem ? failures + 1 : 0;
            if (result != null) {
                games = result;
                updatePages();
            }
            if (wanted) {
                showIfReady();
                main.removeCallbacks(this);
                main.postDelayed(this, problem ? StockPrices.retryDelay(failures, RETRY_MS)
                        : result != null ? 200 : LIVE_REFRESH_MS);
            }
        }
    }

    private static String today() {
        return new SimpleDateFormat("MM/dd", Locale.US).format(new Date());
    }

    private boolean factsCurrent() {
        return !facts.isEmpty() && factsDay.equals(today());
    }

    private void loadFacts() {
        main.removeCallbacks(factsRefresh);
        if (!wanted || factsLoading) {
            return;
        }
        if (factsCurrent()) {
            main.postDelayed(factsRefresh, REFRESH_MS);
            return;
        }
        factsLoading = true;
        final String day = today();
        network.execute(new Runnable() {
            @Override
            public void run() {
                List<Fact> loaded = null;
                try {
                    loaded = parseFacts(new JSONObject(get(context.getString(R.string.on_this_day_feed) + day))
                            .getJSONArray("selected"));
                } catch (Exception e) {
                    Log.w(TAG, "No events for " + day, e);
                }
                final List<Fact> result = loaded;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        factsLoading = false;
                        factsFailures = result != null ? 0 : factsFailures + 1;
                        if (result != null) {
                            facts = result;
                            factsDay = day;
                            fact = 0;
                        }
                        if (wanted) {
                            showIfReady();
                            main.removeCallbacks(factsRefresh);
                            main.postDelayed(factsRefresh, result == null
                                    ? StockPrices.retryDelay(factsFailures, RETRY_MS) : REFRESH_MS);
                        }
                    }
                });
            }
        });
    }

    /** Prefers lighter events, unless that would leave hardly any. */
    private static List<Fact> parseFacts(JSONArray events) throws Exception {
        List<Fact> all = new ArrayList<>();
        List<Fact> light = new ArrayList<>();
        for (int i = 0; i < events.length(); i++) {
            JSONObject event = events.getJSONObject(i);
            String text = event.getString("text").replaceAll("\\s*\\((?:[^()]*\\s)?(?:pictured|depicted|shown)[^()]*\\)", "")
                    .replaceAll("\\s+", " ").trim();
            Fact item = new Fact(event.getInt("year"), text);
            all.add(item);
            if (!GRIM.matcher(text).find()) {
                light.add(item);
            }
        }
        List<Fact> chosen = light.size() >= 4 ? light : all;
        Collections.shuffle(chosen);
        return chosen;
    }

    private static String get(String address) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        connection.setConnectTimeout(8000);
        connection.setReadTimeout(12000);
        connection.setRequestProperty("User-Agent", AGENT);
        try (InputStream in = connection.getInputStream()) {
            ByteArrayOutputStream body = new ByteArrayOutputStream(256 * 1024);
            byte[] buffer = new byte[16 * 1024];
            int n;
            while ((n = in.read(buffer)) > 0) {
                body.write(buffer, 0, n);
            }
            return body.toString("UTF-8");
        } finally {
            connection.disconnect();
        }
    }

    /** Sizes for a game: the NFL uses short team codes, soccer uses names. */
    private static final class Style {
        final int width;
        final int gapX;
        final int height;
        final int gapY;
        final float text;
        final int nameWidth;
        final int scoreRight;
        final int statusLeft;
        final int statusWidth;

        Style(int width, int gapX, int height, int gapY, float text, int nameWidth, int scoreRight, int statusLeft, int statusWidth) {
            this.width = width;
            this.gapX = gapX;
            this.height = height;
            this.gapY = gapY;
            this.text = text;
            this.nameWidth = nameWidth;
            this.scoreRight = scoreRight;
            this.statusLeft = statusLeft;
            this.statusWidth = statusWidth;
        }

        float across(int columns) {
            return columns * width + (columns - 1) * gapX;
        }

        float down(int rows) {
            return rows * height + (rows - 1) * gapY;
        }
    }

    private static final Style NFL = new Style(290, 120, 84, 32, 32, 100, 148, 178, 210);
    private static final Style SOCCER = new Style(362, 52, 72, 18, 27, 192, 236, 258, 112);

    private final class InfoView extends View {
        private static final int TITLE = 64;
        private static final int GAMES = 432;
        private static final int LEAGUE = 38;
        private static final int SHELF_GAP = 34;
        private static final int BETWEEN = 80;
        private static final int FACT_WIDTH = 1200;
        // Room for three lines, so the scores don't jump when the event's length changes.
        private static final int FACT = TITLE + 60 + 3 * 46;

        // The corners beside "On this day", level with its title.
        private static final int CORNER_TOP = 602;
        private static final int LEFT_CORNER = 112;
        private static final int RIGHT_CORNER = 1808;
        private static final int CORNER_WIDTH = 210;

        private final String[] clocks = getResources().getStringArray(R.array.clocks);
        private final int bright = Color.rgb(235, 235, 235);
        private final int normal = Color.rgb(180, 180, 180);
        private final int dim = Color.rgb(125, 125, 125);
        private final int live = Color.rgb(255, 193, 7);
        private final Typeface regular = Typeface.create("sans-serif", Typeface.NORMAL);
        private final Typeface medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
        private final Typeface light = Typeface.create("sans-serif-light", Typeface.NORMAL);
        private final TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final Paint shapes = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        private Fact laidOut;
        private StaticLayout factLayout;

        InfoView(Context context) {
            super(context);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            canvas.drawColor(Color.BLACK);
            drawGlow(canvas);
            int[] move = SHIFTS[shifts % SHIFTS.length];
            canvas.translate(move[0], move[1]);

            drawClocks(canvas);
            drawConnection(canvas);
            Scores.Page shown = page();
            Fact event = factsCurrent() ? facts.get(fact % facts.size()) : null;
            int scores = shown == null ? 0 : TITLE + GAMES;
            int total = scores + (event == null ? 0 : FACT) + (shown != null && event != null ? BETWEEN : 0);
            float y = (HEIGHT - total) / 2f - 10;
            if (shown != null) {
                int saved = layer(canvas, y - 20, y + scores + 20, pageFader.alpha);
                drawPage(canvas, shown, y);
                canvas.restoreToCount(saved);
                drawDots(canvas, y + scores + 38);
                y += scores + BETWEEN;
            }
            if (event != null) {
                String day = new SimpleDateFormat("MMMM d", Locale.US).format(new Date()).toUpperCase(Locale.US);
                center(canvas, "ON THIS DAY  \u00B7  " + day + "  \u00B7  WIKIPEDIA", WIDTH / 2f, y, 24, medium, dim, 0.12f);
                int saved = layer(canvas, y + 40, y + FACT + 40, factFader.alpha);
                drawFact(canvas, event, y + TITLE - 14);
                canvas.restoreToCount(saved);
            }
        }

        private int layer(Canvas canvas, float top, float bottom, float alpha) {
            return alpha >= 1 ? canvas.save() : canvas.saveLayerAlpha(0, top, WIDTH, bottom, Math.round(alpha * 255));
        }

        /** Fades out well before the top edge, where the row of headlines and prices sits on plain black. */
        private void drawGlow(Canvas canvas) {
            Calendar now = Calendar.getInstance();
            int color = Palette.glow(now.get(Calendar.HOUR_OF_DAY) + now.get(Calendar.MINUTE) / 60f);
            double t = SystemClock.elapsedRealtime() / 1000.0;
            glow(canvas, WIDTH / 2f + (float) Math.sin(t / 47) * 420, HEIGHT + 40, 820, color);
            glow(canvas, WIDTH / 2f + (float) Math.cos(t / 61) * 620, HEIGHT - 60, 560,
                    Palette.mix(color, Color.rgb(20, 60, 70), 0.45f));
        }

        private void glow(Canvas canvas, float x, float y, float radius, int color) {
            shapes.setShader(new RadialGradient(x, y, radius,
                    new int[] {Palette.alpha(color, 0.8f), Palette.alpha(color, 0.3f), Palette.alpha(color, 0)},
                    new float[] {0, 0.5f, 1}, Shader.TileMode.CLAMP));
            canvas.drawCircle(x, y, radius, shapes);
            shapes.setShader(null);
        }

        private void drawPage(Canvas canvas, Scores.Page shown, float y) {
            center(canvas, shown.title, WIDTH / 2f, y, 24, medium, dim, 0.12f);
            Style style = shown.soccer ? SOCCER : NFL;
            float height = (shown.shelves.size() - 1) * SHELF_GAP;
            for (List<Scores.Section> shelf : shown.shelves) {
                height += (shown.soccer ? LEAGUE : 0) + style.down(shelf.get(0).rows());
            }
            float top = y + TITLE + Math.max(0, (GAMES - height) / 2f);
            for (List<Scores.Section> shelf : shown.shelves) {
                int columns = 0;
                for (Scores.Section section : shelf) {
                    columns += section.columns();
                }
                float left = (WIDTH - style.across(columns)) / 2f;
                float games = top + (shown.soccer ? LEAGUE : 0);
                for (Scores.Section section : shelf) {
                    float across = style.across(section.columns());
                    if (shown.soccer) {
                        center(canvas, section.title, left + across / 2, top - 6, 20, medium, section.color, 0.14f);
                    }
                    drawSection(canvas, section, style, left, games, across);
                    left += across + style.gapX;
                }
                top = games + style.down(shelf.get(0).rows()) + SHELF_GAP;
            }
        }

        private void drawSection(Canvas canvas, Scores.Section section, Style style, float left, float top, float across) {
            int count = section.games.size();
            for (int i = 0; i < count; i++) {
                int row = i / Scores.COLUMNS;
                int inRow = Math.min(Scores.COLUMNS, count - row * Scores.COLUMNS);
                float x = left + (across - style.across(inRow)) / 2 + (i % Scores.COLUMNS) * (style.width + style.gapX);
                drawGame(canvas, section.games.get(i), style, x, top + row * (style.height + style.gapY));
            }
        }

        private void drawGame(Canvas canvas, Scores.Game game, Style style, float x, float y) {
            boolean decided = game.over() && (game.top.won || game.bottom.won);
            drawSide(canvas, game.top, style, x, y + style.height / 4f, decided);
            drawSide(canvas, game.bottom, style, x, y + style.height * 3 / 4f, decided);

            float middle = y + style.height / 2f;
            boolean twoLines = !game.detail().isEmpty();
            float line = twoLines ? middle - 15 : middle;
            float left = x + style.statusLeft;
            float space = style.statusWidth;
            if (game.live()) {
                double pulse = 0.5 + 0.5 * Math.sin(SystemClock.elapsedRealtime() / 1000.0 * Math.PI * 1.2);
                shapes.setColor(Palette.alpha(live, (float) (0.12 + 0.2 * pulse)));
                canvas.drawCircle(left + 6, line, 11, shapes);
                shapes.setColor(Palette.alpha(live, (float) (0.45 + 0.55 * pulse)));
                canvas.drawCircle(left + 6, line, 5.5f, shapes);
                left += 22;
                space -= 22;
            }
            text(canvas, game.status(), left, line, 22, medium, game.live() ? live : game.over() ? dim : normal, space);
            if (twoLines) {
                text(canvas, game.detail(), x + style.statusLeft, middle + 16, 19, regular, dim, style.statusWidth);
            }
        }

        private void drawSide(Canvas canvas, Scores.Side side, Style style, float x, float middle, boolean decided) {
            boolean lost = decided && !side.won;
            boolean won = decided && side.won;
            if (won) {
                paint.setShadowLayer(16, 0, 0, Palette.alpha(side.color, 0.75f));
            }
            text(canvas, side.name, x, middle, style.text, medium, lost ? dim : side.color,
                    style.nameWidth);
            set(style.text, lost ? regular : medium, lost ? dim : bright, 0);
            paint.setTextAlign(Paint.Align.RIGHT);
            canvas.drawText(side.score, x + style.scoreRight, baseline(middle), paint);
            paint.clearShadowLayer();
        }

        /** Gold while it's day there, blue at night. The day is only named when it isn't the same as here. */
        private void drawClocks(Canvas canvas) {
            corner(canvas, "WORLD CLOCKS", LEFT_CORNER, Paint.Align.LEFT);
            Date now = new Date();
            SimpleDateFormat day = new SimpleDateFormat("EEE", Locale.US);
            String here = day.format(now);
            float y = CORNER_TOP + 66;
            for (String clock : clocks) {
                String[] parts = clock.split("\\|");
                TimeZone zone = TimeZone.getTimeZone(parts[1]);
                SimpleDateFormat time = new SimpleDateFormat("h:mm a", Locale.US);
                time.setTimeZone(zone);
                day.setTimeZone(zone);
                Calendar there = Calendar.getInstance(zone);
                int hour = there.get(Calendar.HOUR_OF_DAY);
                String name = parts[0] + (day.format(now).equals(here) ? "" : "  \u00B7  " + day.format(now));
                text(canvas, name, LEFT_CORNER, y, 19, regular, dim, CORNER_WIDTH + 30);
                text(canvas, time.format(now), LEFT_CORNER, y + 27, 29, regular,
                        hour >= 7 && hour < 19 ? Color.rgb(255, 214, 120) : Color.rgb(140, 170, 235), CORNER_WIDTH);
                y += 66;
            }
        }

        private void drawConnection(Canvas canvas) {
            corner(canvas, "INTERNET", RIGHT_CORNER, Paint.Align.RIGHT);
            boolean offline = connection.offline();
            int latency = connection.latency();
            int color = !connection.known() ? dim : offline ? Color.rgb(255, 80, 80) : quality(latency);
            String status = !connection.known() ? "Checking" : offline ? "Offline"
                    : latency < 60 ? "Good" : latency < 150 ? "Fair" : "Slow";
            set(19, medium, color, 0);
            paint.setTextAlign(Paint.Align.RIGHT);
            float y = CORNER_TOP + 66;
            canvas.drawText(status, RIGHT_CORNER, baseline(y), paint);
            float dot = RIGHT_CORNER - paint.measureText(status) - 16;
            shapes.setColor(Palette.alpha(color, 0.25f));
            canvas.drawCircle(dot, y, 10, shapes);
            shapes.setColor(color);
            canvas.drawCircle(dot, y, 5, shapes);

            set(44, light, color, 0);
            paint.setTextAlign(Paint.Align.RIGHT);
            canvas.drawText(offline || latency == Connection.FAILED ? "\u2013" : latency + " ms", RIGHT_CORNER, baseline(y + 44), paint);
            drawHistory(canvas, y + 84, y + 144);
        }

        /** A bar for each check, newest on the right. Failed checks are full height in red. */
        private void drawHistory(Canvas canvas, float top, float bottom) {
            List<Integer> history = connection.history();
            float step = CORNER_WIDTH / (float) Connection.HISTORY;
            int most = 100;
            for (int ms : history) {
                most = Math.max(most, Math.min(ms, 400));
            }
            for (int i = 0; i < history.size(); i++) {
                int ms = history.get(history.size() - 1 - i);
                boolean failed = ms == Connection.FAILED;
                float height = failed ? bottom - top : Math.max(3, (bottom - top) * Math.min(ms, most) / most);
                float right = RIGHT_CORNER - i * step;
                shapes.setColor(Palette.alpha(failed ? Color.rgb(255, 80, 80) : quality(ms), 0.65f));
                canvas.drawRoundRect(right - step + 1.6f, bottom - height, right, bottom, 1.5f, 1.5f, shapes);
            }
        }

        private int quality(int ms) {
            return ms < 60 ? Color.rgb(90, 220, 140) : ms < 150 ? Color.rgb(255, 205, 80) : Color.rgb(255, 140, 60);
        }

        private void corner(Canvas canvas, String title, float x, Paint.Align align) {
            set(18, medium, dim, 0.12f);
            paint.setTextAlign(align);
            canvas.drawText(title, x, CORNER_TOP + 5 - paint.ascent(), paint);
        }

        private void drawDots(Canvas canvas, float y) {
            int count = pages.size();
            for (int i = 0; count > 1 && i < count; i++) {
                shapes.setColor(i == page % count ? normal : Color.rgb(60, 60, 60));
                canvas.drawCircle(WIDTH / 2f + (i - (count - 1) / 2f) * 24, y, 4.5f, shapes);
            }
        }

        private void drawFact(Canvas canvas, Fact event, float y) {
            if (laidOut != event) {
                laidOut = event;
                TextPaint body = new TextPaint(Paint.ANTI_ALIAS_FLAG);
                body.setTextSize(34);
                body.setColor(Color.rgb(212, 212, 212));
                body.setTypeface(regular);
                factLayout = StaticLayout.Builder.obtain(event.text, 0, event.text.length(), body, FACT_WIDTH)
                        .setAlignment(Layout.Alignment.ALIGN_CENTER)
                        .setLineSpacing(6, 1)
                        .setMaxLines(3)
                        .setEllipsize(TextUtils.TruncateAt.END)
                        .build();
            }
            int color = Palette.century(event.year);
            paint.setShadowLayer(22, 0, 0, Palette.alpha(color, 0.5f));
            center(canvas, event.year < 0 ? -event.year + " BC" : String.valueOf(event.year), WIDTH / 2f, y, 52, light, color, 0);
            paint.clearShadowLayer();
            canvas.save();
            canvas.translate((WIDTH - FACT_WIDTH) / 2f, y + 74);
            factLayout.draw(canvas);
            canvas.restore();
        }

        private void set(float size, Typeface font, int color, float spacing) {
            paint.setTextSize(size);
            paint.setTypeface(font);
            paint.setColor(color);
            paint.setLetterSpacing(spacing);
        }

        private float baseline(float middle) {
            return middle - (paint.ascent() + paint.descent()) / 2f;
        }

        private void text(Canvas canvas, String value, float x, float middle, float size, Typeface font, int color, float most) {
            set(size, font, color, 0);
            paint.setTextAlign(Paint.Align.LEFT);
            CharSequence fitted = TextUtils.ellipsize(value, paint, most, TextUtils.TruncateAt.END);
            canvas.drawText(fitted, 0, fitted.length(), x, baseline(middle), paint);
        }

        private void center(Canvas canvas, String value, float x, float top, float size, Typeface font, int color, float spacing) {
            set(size, font, color, spacing);
            paint.setTextAlign(Paint.Align.CENTER);
            canvas.drawText(value, x, top - paint.ascent(), paint);
        }
    }
}
