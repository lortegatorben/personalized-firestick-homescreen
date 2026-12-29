package io.github.lortegatorben.firetvhome;

import android.os.Handler;
import android.os.SystemClock;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Times a round trip to the internet every few seconds while the info screen is showing. */
final class Connection {
    static final int HISTORY = 40;
    static final int FAILED = -1;

    private static final long EVERY_MS = 15 * 1000L;
    private static final int TIMEOUT_MS = 2500;
    private static final int TRIES = 3;

    private final Handler main;
    private final String[] hosts;
    private final Runnable changed;
    private final ExecutorService network = Executors.newSingleThreadExecutor();
    private final List<Integer> history = new ArrayList<>();
    private final Runnable check = new Runnable() {
        @Override
        public void run() {
            check();
        }
    };
    private boolean running;
    private boolean checking;

    Connection(Handler main, String[] hosts, Runnable changed) {
        this.main = main;
        this.hosts = hosts;
        this.changed = changed;
    }

    void start() {
        if (!running) {
            running = true;
            check();
        }
    }

    void stop() {
        running = false;
        main.removeCallbacks(check);
    }

    void close() {
        stop();
        network.shutdownNow();
    }

    List<Integer> history() {
        return Collections.unmodifiableList(history);
    }

    boolean known() {
        return !history.isEmpty();
    }

    /** One missed check can be a hiccup, so it takes two in a row, unless there's been nothing else. */
    boolean offline() {
        int n = history.size();
        return n > 0 && history.get(n - 1) == FAILED && (n == 1 || history.get(n - 2) == FAILED);
    }

    /** The latest time that worked. */
    int latency() {
        for (int i = history.size() - 1; i >= 0; i--) {
            if (history.get(i) != FAILED) {
                return history.get(i);
            }
        }
        return FAILED;
    }

    private void check() {
        main.removeCallbacks(check);
        if (!running || checking) {
            return;
        }
        checking = true;
        network.execute(new Runnable() {
            @Override
            public void run() {
                final int result = measure();
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        checking = false;
                        history.add(result);
                        while (history.size() > HISTORY) {
                            history.remove(0);
                        }
                        if (running) {
                            changed.run();
                            main.postDelayed(check, EVERY_MS);
                        }
                    }
                });
            }
        });
    }

    /** The best of a few tries, as Wi-Fi saving power adds random delays. */
    private int measure() {
        for (String host : hosts) {
            int best = FAILED;
            for (int i = 0; i < TRIES; i++) {
                int time = connect(host);
                if (time == FAILED) {
                    break;
                }
                best = best == FAILED ? time : Math.min(best, time);
            }
            if (best != FAILED) {
                return best;
            }
        }
        return FAILED;
    }

    /** Opening a connection takes one round trip. */
    private static int connect(String host) {
        long start = SystemClock.elapsedRealtimeNanos();
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, 443), TIMEOUT_MS);
            return Math.max(1, Math.round((SystemClock.elapsedRealtimeNanos() - start) / 1_000_000f));
        } catch (IOException e) {
            return FAILED;
        }
    }
}
