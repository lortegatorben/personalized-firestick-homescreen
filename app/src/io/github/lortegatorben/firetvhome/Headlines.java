package io.github.lortegatorben.firetvhome;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.SystemClock;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.Log;
import android.util.Xml;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

import org.xmlpull.v1.XmlPullParser;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Top news headlines, one at a time, left of the stock prices. */
final class Headlines {
    private static final String TAG = "FireTvHome";
    private static final int COUNT = 10;
    private static final long EACH_MS = 10 * 1000L;
    private static final long FADE_MS = 500;
    private static final long REFRESH_MS = 60 * 60 * 1000L;
    private static final long RETRY_MS = 5 * 60 * 1000L;
    // Older headlines are hidden rather than shown as if they were current.
    private static final long STALE_MS = 3 * 60 * 60 * 1000L;

    // Starts level with the app tiles and ends before the stock prices.
    private static final int LEFT = 112;
    private static final int WIDTH = 590;
    private static final int BAR = 5;
    private static final int TEXT_LEFT = 20;
    private static final int CENTER_Y = 94;
    private static final int HEIGHT = 104;

    private final Context context;
    private final WindowManager windows;
    private final Handler main;
    private final ExecutorService network = Executors.newSingleThreadExecutor();
    private final Runnable refresh = new Runnable() {
        @Override
        public void run() {
            refresh();
        }
    };
    private final Runnable next = new Runnable() {
        @Override
        public void run() {
            fadeToNext();
        }
    };
    private List<String> headlines = Collections.emptyList();
    private HeadlineView view;
    private int index;
    private boolean loading;
    private int failures;
    private long loadedAt;

    Headlines(Context context, WindowManager windows, Handler main) {
        this.context = context;
        this.windows = windows;
        this.main = main;
    }

    void show() {
        if (view != null) {
            return;
        }
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(WIDTH, HEIGHT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.LEFT;
        params.x = LEFT;
        params.y = CENTER_Y - HEIGHT / 2;
        params.setTitle("Headlines");
        view = new HeadlineView(context);
        windows.addView(view, params);
        draw();
        main.postDelayed(next, EACH_MS);

        long age = SystemClock.elapsedRealtime() - loadedAt;
        if (loadedAt > 0 && age < REFRESH_MS) {
            main.postDelayed(refresh, REFRESH_MS - age);
        } else {
            refresh();
        }
    }

    void hide() {
        main.removeCallbacks(refresh);
        main.removeCallbacks(next);
        if (view != null) {
            view.animate().cancel();
            windows.removeViewImmediate(view);
            view = null;
        }
    }

    void close() {
        hide();
        network.shutdownNow();
    }

    private void draw() {
        boolean current = !headlines.isEmpty() && SystemClock.elapsedRealtime() - loadedAt < STALE_MS;
        view.set(current ? headlines.get(index % headlines.size()) : null, Palette.story(index));
    }

    private void fadeToNext() {
        if (view == null) {
            return;
        }
        main.postDelayed(next, EACH_MS);
        if (headlines.size() < 2) {
            draw();
            return;
        }
        final HeadlineView fading = view;
        fading.animate().alpha(0f).setDuration(FADE_MS).withEndAction(new Runnable() {
            @Override
            public void run() {
                if (view == fading) {
                    index = (index + 1) % headlines.size();
                    draw();
                    fading.animate().alpha(1f).setDuration(FADE_MS);
                }
            }
        });
    }

    private void refresh() {
        main.removeCallbacks(refresh);
        if (view == null || loading) {
            return;
        }
        loading = true;
        network.execute(new Runnable() {
            @Override
            public void run() {
                List<String> loaded = null;
                try {
                    loaded = load();
                } catch (Exception e) {
                    Log.w(TAG, "No headlines", e);
                }
                final List<String> result = loaded;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        loading = false;
                        boolean ok = result != null && !result.isEmpty();
                        failures = ok ? 0 : failures + 1;
                        if (ok) {
                            headlines = result;
                            index = 0;
                            loadedAt = SystemClock.elapsedRealtime();
                        }
                        if (view != null) {
                            draw();
                            main.removeCallbacks(refresh);
                            main.postDelayed(refresh, ok ? REFRESH_MS : StockPrices.retryDelay(failures, RETRY_MS));
                        }
                    }
                });
            }
        });
    }

    /** The first titles inside the feed's items; the feed's own title is outside them. */
    private List<String> load() throws Exception {
        HttpURLConnection connection =
                (HttpURLConnection) new URL(context.getString(R.string.news_feed)).openConnection();
        connection.setConnectTimeout(8000);
        connection.setReadTimeout(8000);
        connection.setRequestProperty("User-Agent", "Mozilla/5.0");
        try (InputStream in = connection.getInputStream()) {
            XmlPullParser xml = Xml.newPullParser();
            xml.setInput(in, null);
            List<String> titles = new ArrayList<>();
            boolean inItem = false;
            for (int e = xml.next(); e != XmlPullParser.END_DOCUMENT && titles.size() < COUNT; e = xml.next()) {
                if (e == XmlPullParser.START_TAG && xml.getName().equals("item")) {
                    inItem = true;
                } else if (e == XmlPullParser.END_TAG && xml.getName().equals("item")) {
                    inItem = false;
                } else if (e == XmlPullParser.START_TAG && inItem && xml.getName().equals("title")
                        && xml.getPrefix() == null) {
                    String title = xml.nextText().trim();
                    if (!title.isEmpty() && !titles.contains(title)) {
                        titles.add(title);
                    }
                }
            }
            return titles;
        } finally {
            connection.disconnect();
        }
    }

    private final class HeadlineView extends View {
        private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final String source;
        private StaticLayout layout;

        HeadlineView(Context context) {
            super(context);
            source = context.getString(R.string.news_source);
            text.setColor(Color.rgb(200, 200, 200));
            text.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
            label.setColor(Color.rgb(130, 130, 130));
            label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            label.setTextSize(18);
            label.setLetterSpacing(0.08f);
        }

        void set(String headline, int color) {
            bar.setColor(color);
            layout = null;
            if (headline != null) {
                // Slightly smaller for the few headlines that don't fit on two lines.
                for (int size = 29; size >= 25; size -= 2) {
                    text.setTextSize(size);
                    layout = StaticLayout.Builder.obtain(headline, 0, headline.length(), text, WIDTH - TEXT_LEFT)
                            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                            .setIncludePad(false)
                            .build();
                    if (layout.getLineCount() <= 2) {
                        break;
                    }
                }
                if (layout.getLineCount() > 2) {
                    layout = StaticLayout.Builder.obtain(headline, 0, headline.length(), text, WIDTH - TEXT_LEFT)
                            .setIncludePad(false)
                            .setMaxLines(2)
                            .setEllipsize(TextUtils.TruncateAt.END)
                            .build();
                }
            }
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (layout == null) {
                return;
            }
            float gap = 6;
            float labelHeight = label.descent() - label.ascent();
            float top = (HEIGHT - labelHeight - gap - layout.getHeight()) / 2f;
            canvas.drawRoundRect(0, top + 3, BAR, HEIGHT - top - 1, BAR / 2f, BAR / 2f, bar);
            canvas.translate(TEXT_LEFT, 0);
            canvas.drawText(source, 0, top - label.ascent(), label);
            canvas.translate(0, top + labelHeight + gap);
            layout.draw(canvas);
        }
    }
}
