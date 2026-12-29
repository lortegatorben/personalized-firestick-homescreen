package io.github.lortegatorben.firetvhome;

import android.graphics.Color;

/** Colors that carry meaning: teams, size of a price move, temperature, century and time of day. */
final class Palette {
    private static final int[] STORIES = {
            Color.rgb(255, 99, 97), Color.rgb(255, 166, 0), Color.rgb(255, 214, 90), Color.rgb(126, 217, 87),
            Color.rgb(45, 212, 191), Color.rgb(56, 189, 248), Color.rgb(99, 132, 255), Color.rgb(167, 119, 255),
            Color.rgb(236, 104, 216), Color.rgb(255, 120, 160)};

    // Degrees Celsius and the color at that temperature.
    private static final float[] DEGREES = {-8, 2, 12, 20, 27, 35};
    private static final int[] TEMPERATURES = {
            Color.rgb(196, 226, 255), Color.rgb(125, 195, 255), Color.rgb(84, 205, 225), Color.rgb(110, 220, 150),
            Color.rgb(255, 205, 80), Color.rgb(255, 118, 48)};

    // Hour of the day and the color of the background glow then.
    private static final float[] HOURS = {0, 5, 7, 10, 16, 18.5f, 20.5f, 24};
    private static final int[] GLOWS = {
            Color.rgb(12, 20, 60), Color.rgb(18, 16, 56), Color.rgb(78, 34, 20), Color.rgb(8, 42, 52),
            Color.rgb(10, 46, 56), Color.rgb(80, 28, 34), Color.rgb(42, 16, 64), Color.rgb(12, 20, 60)};

    private Palette() {
    }

    static int mix(int a, int b, float t) {
        float k = Math.max(0, Math.min(1, t));
        return Color.rgb(Math.round(Color.red(a) + (Color.red(b) - Color.red(a)) * k),
                Math.round(Color.green(a) + (Color.green(b) - Color.green(a)) * k),
                Math.round(Color.blue(a) + (Color.blue(b) - Color.blue(a)) * k));
    }

    static int alpha(int color, float alpha) {
        return Color.argb(Math.round(255 * Math.max(0, Math.min(1, alpha))),
                Color.red(color), Color.green(color), Color.blue(color));
    }

    private static int along(float[] stops, int[] colors, float value) {
        if (value <= stops[0]) {
            return colors[0];
        }
        for (int i = 1; i < stops.length; i++) {
            if (value <= stops[i]) {
                return mix(colors[i - 1], colors[i], (value - stops[i - 1]) / (stops[i] - stops[i - 1]));
            }
        }
        return colors[colors.length - 1];
    }

    /** A team's color, brightened to read on black. Black, white and gray teams use their second color. */
    static int team(String primary, String alternate) {
        int color = parse(primary);
        if (!colorful(color)) {
            int second = parse(alternate);
            if (!colorful(second)) {
                return Color.rgb(205, 210, 218);
            }
            color = second;
        }
        float[] hsv = new float[3];
        Color.colorToHSV(color, hsv);
        hsv[1] = Math.min(hsv[1], 0.78f);
        hsv[2] = Math.max(hsv[2], 0.95f);
        int bright = Color.HSVToColor(hsv);
        // Pure blues and reds look much darker than they measure, so they get some white.
        for (int i = 0; i < 6 && Color.luminance(bright) < 0.26f; i++) {
            bright = mix(bright, Color.WHITE, 0.14f);
        }
        return bright;
    }

    private static boolean colorful(int color) {
        float[] hsv = new float[3];
        Color.colorToHSV(color, hsv);
        return hsv[1] > 0.2f && hsv[2] > 0.09f;
    }

    private static int parse(String hex) {
        try {
            return Color.parseColor("#" + hex);
        } catch (RuntimeException e) {
            return Color.BLACK;
        }
    }

    /** Pale for a small move, vivid from 3 percent. */
    static int change(double percent) {
        if (percent == 0) {
            return Color.rgb(150, 150, 150);
        }
        // The square root keeps ordinary moves of about one percent clearly colored.
        float strength = (float) Math.sqrt(Math.min(1, Math.abs(percent) / 3));
        return percent > 0 ? mix(Color.rgb(172, 200, 180), Color.rgb(0, 236, 118), strength)
                : mix(Color.rgb(212, 172, 172), Color.rgb(255, 48, 60), strength);
    }

    static int temperature(float celsius) {
        return along(DEGREES, TEMPERATURES, celsius);
    }

    static int story(int index) {
        return STORIES[Math.abs(index) % STORIES.length];
    }

    static int century(int year) {
        if (year < 500) {
            return Color.rgb(214, 200, 170);
        } else if (year < 1500) {
            return Color.rgb(176, 196, 140);
        } else if (year < 1600) {
            return Color.rgb(80, 200, 140);
        } else if (year < 1700) {
            return Color.rgb(230, 100, 130);
        } else if (year < 1800) {
            return Color.rgb(217, 146, 78);
        } else if (year < 1900) {
            return Color.rgb(240, 200, 120);
        } else if (year < 1950) {
            return Color.rgb(150, 190, 225);
        } else if (year < 2000) {
            return Color.rgb(255, 130, 150);
        }
        return Color.rgb(60, 240, 225);
    }

    static int glow(float hour) {
        return along(HOURS, GLOWS, hour);
    }
}
