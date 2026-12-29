package io.github.lortegatorben.firetvhome;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Shows the weather, stock prices and news headlines over the Projectivy home screen, and brings that screen back if Home gets stuck on Amazon's. */
public final class OverlayService extends AccessibilityService {
    private static final String TAG = "FireTvHome";
    private static final String LAUNCHER = "com.spocky.projengmenu";
    private static final String LAUNCHER_HOME = LAUNCHER + ".ui.home.MainActivity";
    private static final String AMAZON_LAUNCHER = "com.amazon.tv.launcher";
    private static final String HOME_REDIRECT = "app.homeredirect.tv";
    private static final String AMAZON_HOME = AMAZON_LAUNCHER + ".ui.HomeActivity_vNext";

    // Backup for when Amazon's home screen appears and Projectivy doesn't replace it. Android holds
    // back app switches for 5 seconds after a Home press, so this checks once that has passed.
    private static final long CHECK_DELAY_MS = 6000;
    private static final long CHECK_RETRY_MS = 3000;
    private static final int CHECK_ATTEMPTS = 2;
    // Leaving an app with Back flashes Amazon's screen, and can be heard after Projectivy has taken over.
    private static final long QUICK_SWITCH_MS = 3500;
    private static final long QUICK_CHECK_MS = 1500;
    private static final long ARRIVE_MS = 1000;
    // An arrival this soon after a press may have been replaced by Amazon's screen without notice.
    private static final long TOO_SOON_MS = 1500;

    // After a restart the home screen is usually up before this service, which then hears nothing.
    private static final long STARTUP_MS = 5 * 60 * 1000L;
    private static final long STARTUP_WAIT_MS = 4000;

    private static final long SELECT_GUARD_MS = 8000;

    private static final long REFRESH_MS = 15 * 60 * 1000L;
    private static final long RETRY_MS = 60 * 1000L;
    private static final long STALE_MS = 3 * 60 * 60 * 1000L;

    // Leaves room for the status icons to shift left when the clock shows four digits.
    private static final int RIGHT = 1428;
    private static final int CENTER_Y = 94;
    private static final int WIDTH = 260;
    private static final int HEIGHT = 120;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService network = Executors.newSingleThreadExecutor();
    private final Runnable refresh = new Runnable() {
        @Override
        public void run() {
            refreshIfNeeded();
        }
    };
    private final Runnable checkHome = new Runnable() {
        @Override
        public void run() {
            // Re-opening Projectivy resets the selected app, so only do it when it didn't arrive.
            if (covered || launcherAt - homeAt >= TOO_SOON_MS || checksLeft <= 0) {
                return;
            }
            checksLeft--;
            try {
                startActivity(new Intent().setClassName(LAUNCHER, LAUNCHER_HOME)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                main.postDelayed(checkHome, CHECK_RETRY_MS);
                assumeHomeUnlessHeard();
            } catch (ActivityNotFoundException e) {
                Log.w(TAG, "Projectivy is not installed", e);
            }
        }
    };
    private final BroadcastReceiver screenEvents = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            covered = Intent.ACTION_DREAMING_STARTED.equals(action)
                    || Intent.ACTION_SCREEN_OFF.equals(action);
            update();
        }
    };

    private WindowManager windows;
    private WeatherView view;
    private StockPrices stocks;
    private Headlines headlines;
    private InfoScreen info;
    private boolean infoShown;
    private long infoShownAt;
    private int swallowed;
    private boolean homeShown;
    private boolean onHome;
    private boolean heardWindow;
    private int windowsHeard;
    private boolean covered;
    private boolean loading;
    private int failures;
    private long loadedAt;
    private int checksLeft;
    private long homeAt;
    private long launcherAt;

    @Override
    protected void onServiceConnected() {
        if (windows != null) {
            return;
        }
        windows = getSystemService(WindowManager.class);
        stocks = new StockPrices(this, windows, main);
        headlines = new Headlines(this, windows, main);
        info = new InfoScreen(this, new InfoScreen.Listener() {
            @Override
            public void onInfoShown(boolean shown) {
                infoShown = shown;
                infoShownAt = SystemClock.uptimeMillis();
                updateListening();
            }
        }, windows, main);
        IntentFilter filter = new IntentFilter(Intent.ACTION_DREAMING_STARTED);
        filter.addAction(Intent.ACTION_DREAMING_STOPPED);
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        registerReceiver(screenEvents, filter);
        if (SystemClock.elapsedRealtime() < STARTUP_MS) {
            main.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (!heardWindow && stocks != null) {
                        onHome = true;
                        update();
                    }
                }
            }, STARTUP_WAIT_MS);
        }
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event.getEventType() == AccessibilityEvent.TYPE_VIEW_FOCUSED) {
            if (view != null && LAUNCHER.contentEquals(String.valueOf(event.getPackageName()))) {
                info.restart();
            }
            return;
        }
        if (event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                || event.getPackageName() == null || windows == null) {
            return;
        }
        String app = event.getPackageName().toString();
        String window = String.valueOf(event.getClassName());
        if (app.equals(getPackageName()) || app.equals("com.android.systemui")) {
            return;
        }
        // Home Redirect's short cover, not its settings: whatever is underneath stays in front.
        if (app.equals(HOME_REDIRECT) && !window.startsWith(HOME_REDIRECT)) {
            return;
        }
        heardWindow = true;
        windowsHeard++;
        if (!app.equals(LAUNCHER)) {
            onHome = false;
        } else if (window.startsWith(LAUNCHER)) {
            onHome = window.equals(LAUNCHER_HOME);
        }

        if (window.equals(AMAZON_HOME)) {
            expectHome();
        } else if (window.equals(LAUNCHER_HOME)) {
            launcherAt = event.getEventTime();
        } else if (!app.equals(AMAZON_LAUNCHER) || window.startsWith(AMAZON_LAUNCHER)) {
            main.removeCallbacks(checkHome);
        }
        update();
    }

    private void expectHome() {
        homeAt = SystemClock.uptimeMillis();
        checksLeft = CHECK_ATTEMPTS;
        main.removeCallbacks(checkHome);
        main.postDelayed(checkHome, homeAt - launcherAt < QUICK_SWITCH_MS ? QUICK_CHECK_MS : CHECK_DELAY_MS);
    }

    /** Projectivy says nothing when it's opened while already in front, so silence means it's there. */
    private void assumeHomeUnlessHeard() {
        final int before = windowsHeard;
        main.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (windowsHeard == before && !covered && stocks != null) {
                    main.removeCallbacks(checkHome);
                    launcherAt = SystemClock.uptimeMillis();
                    onHome = true;
                    update();
                }
            }
        }, ARRIVE_MS);
    }

    @Override
    public void onInterrupt() {
    }

    @Override
    public void onDestroy() {
        if (windows != null) {
            unregisterReceiver(screenEvents);
            main.removeCallbacks(checkHome);
            hide();
            stocks.close();
            headlines.close();
            info.close();
            stocks = null;
        }
        network.shutdownNow();
        super.onDestroy();
    }

    private void update() {
        boolean visible = onHome && !covered;
        homeShown = visible;
        updateListening();
        if (visible) {
            show();
            info.restart();
        } else {
            hide();
        }
    }

    /** Hears about selection moves only on the home screen, and button presses only while the info screen covers it. */
    private void updateListening() {
        AccessibilityServiceInfo service = getServiceInfo();
        if (service == null) {
            return;
        }
        int events = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                | (homeShown ? AccessibilityEvent.TYPE_VIEW_FOCUSED : 0);
        int keys = AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS;
        int flags = infoShown || swallowed != 0 ? service.flags | keys : service.flags & ~keys;
        if (events != service.eventTypes || flags != service.flags) {
            service.eventTypes = events;
            service.flags = flags;
            setServiceInfo(service);
        }
    }

    /**
     * Any button except volume clears the info screen. The press still goes on, as Projectivy uses it to
     * bring its apps back, except right at the start, when select could open an app that isn't hidden yet.
     */
    @Override
    protected boolean onKeyEvent(KeyEvent event) {
        int key = event.getKeyCode();
        if (swallowed != 0 && key == swallowed) {
            if (event.getAction() == KeyEvent.ACTION_UP) {
                swallowed = 0;
                updateListening();
            }
            return true;
        }
        if (!infoShown || key == KeyEvent.KEYCODE_VOLUME_UP || key == KeyEvent.KEYCODE_VOLUME_DOWN
                || key == KeyEvent.KEYCODE_VOLUME_MUTE) {
            return false;
        }
        boolean select = key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER;
        if (select && event.getAction() == KeyEvent.ACTION_DOWN
                && SystemClock.uptimeMillis() - infoShownAt < SELECT_GUARD_MS) {
            swallowed = key;
        }
        info.restart();
        return swallowed != 0;
    }

    private void show() {
        if (view == null) {
            WindowManager.LayoutParams params = new WindowManager.LayoutParams(WIDTH, HEIGHT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSLUCENT);
            params.gravity = Gravity.TOP | Gravity.LEFT;
            params.x = RIGHT - WIDTH;
            params.y = CENTER_Y - HEIGHT / 2;
            params.setTitle("Weather");
            view = new WeatherView(this);
            windows.addView(view, params);
        }
        draw();
        refreshIfNeeded();
        stocks.show();
        headlines.show();
    }

    private void hide() {
        stocks.hide();
        headlines.hide();
        info.stop();
        main.removeCallbacks(refresh);
        if (view != null) {
            windows.removeViewImmediate(view);
            view = null;
        }
    }

    private SharedPreferences cache() {
        // Kept per unit so a saved reading is never shown in the wrong one.
        return getSharedPreferences("weather_" + getString(R.string.unit), MODE_PRIVATE);
    }

    /** The clock can be behind just after a restart, so a saved reading may seem to be from the future. */
    private boolean current(long savedAt) {
        return loadedAt > 0 ? SystemClock.elapsedRealtime() - loadedAt < STALE_MS
                : Math.abs(System.currentTimeMillis() - savedAt) < STALE_MS;
    }

    private void draw() {
        if (view == null) {
            return;
        }
        SharedPreferences cache = cache();
        // Old readings are hidden rather than shown as if they were current.
        if (current(cache.getLong("at", 0))) {
            view.set(cache.getInt("temp", 0), cache.getInt("code", 0), cache.getBoolean("day", true));
        } else {
            view.clear();
        }
    }

    private void refreshIfNeeded() {
        main.removeCallbacks(refresh);
        if (view == null || loading) {
            return;
        }
        long age = SystemClock.elapsedRealtime() - loadedAt;
        if (loadedAt > 0 && age < REFRESH_MS) {
            main.postDelayed(refresh, REFRESH_MS - age);
            return;
        }
        loading = true;
        network.execute(new Runnable() {
            @Override
            public void run() {
                final boolean ok = load();
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        loading = false;
                        failures = ok ? 0 : failures + 1;
                        if (ok) {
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

    private boolean load() {
        HttpURLConnection connection = null;
        try {
            URL url = new URL("https://api.open-meteo.com/v1/forecast?latitude="
                    + getString(R.string.latitude) + "&longitude=" + getString(R.string.longitude)
                    + "&current=temperature_2m,weather_code,is_day&timezone=auto&temperature_unit="
                    + getString(R.string.unit));
            connection = (HttpURLConnection) url.openConnection();
            connection.setConnectTimeout(8000);
            connection.setReadTimeout(8000);
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            try (InputStream in = connection.getInputStream()) {
                byte[] buffer = new byte[4096];
                int n;
                while ((n = in.read(buffer)) > 0) {
                    body.write(buffer, 0, n);
                }
            }
            JSONObject current = new JSONObject(body.toString("UTF-8")).getJSONObject("current");
            cache().edit()
                    .putInt("temp", (int) Math.round(current.getDouble("temperature_2m")))
                    .putInt("code", current.getInt("weather_code"))
                    .putBoolean("day", current.getInt("is_day") == 1)
                    .putLong("at", System.currentTimeMillis())
                    .apply();
            return true;
        } catch (Exception e) {
            Log.w(TAG, "Weather update failed", e);
            return false;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }
}
