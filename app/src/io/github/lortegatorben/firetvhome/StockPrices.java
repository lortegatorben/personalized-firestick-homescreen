package io.github.lortegatorben.firetvhome;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.SystemClock;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** One line per stock, left of the weather: symbol, price and change since the previous close. */
final class StockPrices {
    private static final String TAG = "FireTvHome";
    private static final long REFRESH_MS = 60 * 1000L;
    // Prices older than this are hidden rather than shown as if they were current.
    private static final long STALE_MS = 10 * 60 * 1000L;

    // Ends left of the widest weather reading.
    private static final int RIGHT = 1190;
    private static final int CENTER_Y = 94;
    private static final int WIDTH = 440;
    private static final int LINE = 46;

    // While the market is open, live prices are drawn at most once a second and flash when they change.
    private static final long DRAW_MS = 1000;
    private static final long FLASH_MS = 450;
    private static final long LIVE_MS = 20 * 1000L;
    private static final long OPEN_MARGIN_MS = 30 * 1000L;

    private static final class Quote {
        double price;
        double previous;
        long opens;
        long closes;
        long at;
        long liveAt;
        long flashUntil;
        boolean flashUp;
    }

    private final Context context;
    private final WindowManager windows;
    private final Handler main;
    private final ExecutorService network = Executors.newSingleThreadExecutor();
    private final String[] symbols;
    private final Quote[] quotes;
    private final Runnable refresh = new Runnable() {
        @Override
        public void run() {
            refresh();
        }
    };
    private final Runnable drawLive = new Runnable() {
        @Override
        public void run() {
            drawLive();
        }
    };
    private final Runnable endFlash = new Runnable() {
        @Override
        public void run() {
            if (view != null) {
                view.invalidate();
            }
        }
    };
    // Written by the stream's thread; 0 means nothing new.
    private final double[] livePrices;
    private StockStream stream;
    private boolean drawPending;
    private long drawnAt;
    private PricesView view;
    private boolean loading;
    private long triedAt = -REFRESH_MS;
    private int failures;

    StockPrices(Context context, WindowManager windows, Handler main) {
        this.context = context;
        this.windows = windows;
        this.main = main;
        symbols = context.getResources().getStringArray(R.array.stocks);
        quotes = new Quote[symbols.length];
        livePrices = new double[symbols.length];
    }

    void show() {
        if (view != null) {
            return;
        }
        int height = LINE * symbols.length;
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(WIDTH, height,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.LEFT;
        params.x = RIGHT - WIDTH;
        params.y = CENTER_Y - height / 2;
        params.setTitle("StockPrices");
        view = new PricesView(context);
        windows.addView(view, params);

        // Going back and forth between apps shouldn't ask more than once a minute.
        long wait = REFRESH_MS - (SystemClock.elapsedRealtime() - triedAt);
        if (wait <= 0 || failures > 0) {
            refresh();
        } else {
            main.postDelayed(refresh, wait);
            updateStream();
        }
    }

    void hide() {
        main.removeCallbacks(refresh);
        stopStream();
        if (view != null) {
            windows.removeViewImmediate(view);
            view = null;
        }
    }

    void close() {
        hide();
        network.shutdownNow();
    }

    private void updateStream() {
        long now = System.currentTimeMillis();
        boolean open = false;
        for (Quote quote : quotes) {
            open |= quote != null && now > quote.opens - OPEN_MARGIN_MS && now < quote.closes + OPEN_MARGIN_MS;
        }
        if (!open || view == null) {
            stopStream();
        } else if (stream == null) {
            stream = new StockStream(symbols, new StockStream.Listener() {
                @Override
                public void onPrice(String symbol, double price) {
                    received(symbol, price);
                }
            });
            stream.start();
        }
    }

    private void stopStream() {
        main.removeCallbacks(drawLive);
        main.removeCallbacks(endFlash);
        synchronized (livePrices) {
            Arrays.fill(livePrices, 0);
            drawPending = false;
        }
        if (stream != null) {
            stream.stop();
            stream = null;
        }
    }

    private void received(String symbol, double price) {
        synchronized (livePrices) {
            for (int i = 0; i < symbols.length; i++) {
                if (symbols[i].equals(symbol)) {
                    livePrices[i] = price;
                    if (!drawPending) {
                        drawPending = true;
                        long wait = DRAW_MS - (SystemClock.elapsedRealtime() - drawnAt);
                        main.postDelayed(drawLive, Math.max(0, wait));
                    }
                }
            }
        }
    }

    private void drawLive() {
        long now = SystemClock.elapsedRealtime();
        boolean changed = false;
        synchronized (livePrices) {
            drawPending = false;
            drawnAt = now;
            for (int i = 0; i < symbols.length; i++) {
                Quote quote = quotes[i];
                if (livePrices[i] == 0 || quote == null) {
                    continue;
                }
                double shown = Math.round(quote.price * 100);
                double latest = Math.round(livePrices[i] * 100);
                if (shown != latest) {
                    quote.flashUp = latest > shown;
                    quote.flashUntil = now + FLASH_MS;
                    changed = true;
                }
                quote.price = livePrices[i];
                quote.at = now;
                quote.liveAt = now;
                livePrices[i] = 0;
            }
        }
        if (view != null && changed) {
            view.invalidate();
            main.removeCallbacks(endFlash);
            main.postDelayed(endFlash, FLASH_MS + 20);
        }
    }

    private void refresh() {
        main.removeCallbacks(refresh);
        if (view == null) {
            return;
        }
        main.postDelayed(refresh, REFRESH_MS);
        view.invalidate();
        if (loading) {
            return;
        }
        loading = true;
        triedAt = SystemClock.elapsedRealtime();
        network.execute(new Runnable() {
            @Override
            public void run() {
                final Quote[] loaded = new Quote[symbols.length];
                for (int i = 0; i < symbols.length; i++) {
                    try {
                        loaded[i] = load(symbols[i]);
                    } catch (Exception e) {
                        Log.w(TAG, "No price for " + symbols[i], e);
                    }
                }
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        loading = false;
                        boolean complete = true;
                        for (int i = 0; i < loaded.length; i++) {
                            if (loaded[i] != null) {
                                Quote old = quotes[i];
                                // The minute check can lag a little behind the live price.
                                if (old != null && old.liveAt > 0
                                        && SystemClock.elapsedRealtime() - old.liveAt < LIVE_MS) {
                                    loaded[i].price = old.price;
                                    loaded[i].liveAt = old.liveAt;
                                    loaded[i].flashUp = old.flashUp;
                                    loaded[i].flashUntil = old.flashUntil;
                                }
                                quotes[i] = loaded[i];
                            } else {
                                complete = false;
                            }
                        }
                        failures = complete ? 0 : failures + 1;
                        if (view != null) {
                            view.invalidate();
                            updateStream();
                            if (!complete) {
                                main.removeCallbacks(refresh);
                                main.postDelayed(refresh, retryDelay(failures, REFRESH_MS));
                            }
                        }
                    }
                });
            }
        });
    }

    /** Every 3 seconds at first, as Wi-Fi is often still connecting after a restart, then less often. */
    static long retryDelay(int failures, long most) {
        return Math.min(most, 3000L << Math.min(10, Math.max(0, failures - 5)));
    }

    private static Quote load(String symbol) throws Exception {
        URL url = new URL("https://query1.finance.yahoo.com/v8/finance/chart/"
                + URLEncoder.encode(symbol, "UTF-8") + "?interval=1d&range=1d");
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        try {
            connection.setConnectTimeout(8000);
            connection.setReadTimeout(8000);
            connection.setRequestProperty("User-Agent", "Mozilla/5.0");
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            try (InputStream in = connection.getInputStream()) {
                byte[] buffer = new byte[4096];
                int n;
                while ((n = in.read(buffer)) > 0) {
                    body.write(buffer, 0, n);
                }
            }
            JSONObject meta = new JSONObject(body.toString("UTF-8")).getJSONObject("chart")
                    .getJSONArray("result").getJSONObject(0).getJSONObject("meta");
            Quote quote = new Quote();
            quote.price = meta.getDouble("regularMarketPrice");
            quote.previous = meta.getDouble("chartPreviousClose");
            JSONObject periods = meta.optJSONObject("currentTradingPeriod");
            JSONObject regular = periods == null ? null : periods.optJSONObject("regular");
            if (regular != null) {
                quote.opens = regular.getLong("start") * 1000;
                quote.closes = regular.getLong("end") * 1000;
            }
            quote.at = SystemClock.elapsedRealtime();
            return quote;
        } finally {
            connection.disconnect();
        }
    }

    private final class PricesView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        PricesView(Context context) {
            super(context);
            paint.setTextSize(34);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            Paint.FontMetrics metrics = paint.getFontMetrics();
            for (int i = 0; i < symbols.length; i++) {
                float y = LINE * (i + 0.5f) - (metrics.ascent + metrics.descent) / 2f;
                Quote quote = quotes[i];
                long age = quote == null ? -1 : SystemClock.elapsedRealtime() - quote.at;
                boolean current = age >= 0 && age < STALE_MS;

                text(canvas, symbols[i], 0, y, Paint.Align.LEFT, "sans-serif-medium", Color.rgb(150, 150, 150));
                text(canvas, current ? String.format(Locale.US, "%,.2f", quote.price) : "\u2013",
                        WIDTH - 170, y, Paint.Align.RIGHT, "sans-serif", priceColor(quote));
                if (current) {
                    // Rounded first, so a tiny move isn't shown as a red or green 0.00%.
                    double change = Math.round((quote.price - quote.previous) / quote.previous * 10000) / 100.0;
                    String arrow = change > 0 ? "\u25B2 " : change < 0 ? "\u25BC " : "";
                    int color = Palette.change(change);
                    text(canvas, arrow + String.format(Locale.US, "%.2f%%", Math.abs(change)),
                            WIDTH, y, Paint.Align.RIGHT, "sans-serif", color);
                }
            }
        }

        private int priceColor(Quote quote) {
            if (quote == null || SystemClock.elapsedRealtime() >= quote.flashUntil) {
                return Color.rgb(200, 200, 200);
            }
            return quote.flashUp ? Color.rgb(110, 235, 150) : Color.rgb(255, 125, 120);
        }

        private void text(Canvas canvas, String value, float x, float y, Paint.Align align, String font, int color) {
            paint.setTypeface(Typeface.create(font, Typeface.NORMAL));
            paint.setTextAlign(align);
            paint.setColor(color);
            canvas.drawText(value, x, y, paint);
        }
    }
}
