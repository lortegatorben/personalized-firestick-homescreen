package io.github.lortegatorben.firetvhome;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.view.View;

/** A weather icon and temperature, aligned to the right edge of the view. */
final class WeatherView extends View {
    private static final float TEXT_SIZE = 60f;
    private static final float UNIT = 34f;
    private static final float GAP = 20f;

    private static final int GRAY = Color.rgb(190, 190, 190);
    private static final int SUN = Color.rgb(255, 193, 7);
    private static final int MOON = Color.rgb(200, 210, 235);
    private static final int WATER = Color.rgb(90, 170, 245);

    private boolean visible;
    private int temperature;
    private int code;
    private boolean day;
    private final boolean fahrenheit;

    WeatherView(Context context) {
        super(context);
        fahrenheit = context.getString(R.string.unit).equals("fahrenheit");
    }

    void set(int temperature, int code, boolean day) {
        this.visible = true;
        this.temperature = temperature;
        this.code = code;
        this.day = day;
        invalidate();
    }

    void clear() {
        visible = false;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (!visible) {
            return;
        }
        float y = getHeight() / 2f;
        Paint text = fill(Palette.temperature(fahrenheit ? (temperature - 32) / 1.8f : temperature));
        text.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        text.setTextSize(TEXT_SIZE);
        String label = temperature + "\u00B0";
        float left = getWidth() - text.measureText(label);
        Paint.FontMetrics metrics = text.getFontMetrics();
        canvas.drawText(label, left, y - (metrics.ascent + metrics.descent) / 2f, text);
        drawIcon(canvas, left - GAP - UNIT, y);
    }

    /** Codes are WMO weather codes, as returned by Open-Meteo. */
    private void drawIcon(Canvas canvas, float x, float y) {
        if (code <= 1) {
            if (day) {
                drawSun(canvas, x, y, UNIT);
            } else {
                drawMoon(canvas, x, y, UNIT * 0.8f);
            }
            return;
        }
        if (code == 2) {
            if (day) {
                drawSun(canvas, x + UNIT * 0.35f, y - UNIT * 0.3f, UNIT * 0.7f);
            } else {
                drawMoon(canvas, x + UNIT * 0.35f, y - UNIT * 0.35f, UNIT * 0.55f);
            }
            drawCloud(canvas, x - UNIT * 0.1f, y + UNIT * 0.2f, UNIT * 0.85f);
            return;
        }
        if (code == 3) {
            drawCloud(canvas, x, y, UNIT);
            return;
        }

        drawCloud(canvas, x, y - UNIT * 0.25f, UNIT * 0.85f);
        if (code == 45 || code == 48) {
            drawLines(canvas, x, y, GRAY, new float[][] {
                    {-0.8f, 0.6f, 0.8f, 0.6f}, {-0.5f, 0.88f, 0.5f, 0.88f}});
        } else if (code >= 95) {
            Path bolt = new Path();
            bolt.moveTo(x + UNIT * 0.12f, y + UNIT * 0.2f);
            bolt.lineTo(x - UNIT * 0.28f, y + UNIT * 0.68f);
            bolt.lineTo(x, y + UNIT * 0.68f);
            bolt.lineTo(x - UNIT * 0.12f, y + UNIT * 1.08f);
            bolt.lineTo(x + UNIT * 0.32f, y + UNIT * 0.52f);
            bolt.lineTo(x + UNIT * 0.04f, y + UNIT * 0.52f);
            bolt.close();
            canvas.drawPath(bolt, fill(SUN));
        } else if ((code >= 71 && code <= 77) || code == 85 || code == 86) {
            for (float[] p : new float[][] {
                    {-0.45f, 0.6f}, {0f, 0.6f}, {0.45f, 0.6f}, {-0.22f, 0.92f}, {0.22f, 0.92f}}) {
                canvas.drawCircle(x + UNIT * p[0], y + UNIT * p[1], UNIT * 0.09f, fill(Color.WHITE));
            }
        } else {
            drawLines(canvas, x, y, WATER, new float[][] {
                    {-0.38f, 0.55f, -0.52f, 0.95f}, {0.06f, 0.55f, -0.08f, 0.95f},
                    {0.5f, 0.55f, 0.36f, 0.95f}});
        }
    }

    private static void drawSun(Canvas canvas, float x, float y, float r) {
        canvas.drawCircle(x, y, r * 0.48f, fill(SUN));
        Paint rays = stroke(SUN, r * 0.13f);
        for (int i = 0; i < 8; i++) {
            float dx = (float) Math.cos(Math.PI * i / 4);
            float dy = (float) Math.sin(Math.PI * i / 4);
            canvas.drawLine(x + dx * r * 0.7f, y + dy * r * 0.7f,
                    x + dx * r * 0.93f, y + dy * r * 0.93f, rays);
        }
    }

    private static void drawMoon(Canvas canvas, float x, float y, float r) {
        Path moon = new Path();
        moon.addCircle(x, y, r, Path.Direction.CW);
        Path bite = new Path();
        bite.addCircle(x + r * 0.5f, y - r * 0.35f, r * 0.85f, Path.Direction.CW);
        moon.op(bite, Path.Op.DIFFERENCE);
        canvas.drawPath(moon, fill(MOON));
    }

    private static void drawCloud(Canvas canvas, float x, float y, float r) {
        Path cloud = new Path();
        cloud.addRoundRect(x - r * 0.95f, y - r * 0.05f, x + r * 0.95f, y + r * 0.6f,
                r * 0.32f, r * 0.32f, Path.Direction.CW);
        for (float[] c : new float[][] {{-0.4f, -0.05f, 0.36f}, {0.15f, -0.2f, 0.48f}}) {
            Path puff = new Path();
            puff.addCircle(x + r * c[0], y + r * c[1], r * c[2], Path.Direction.CW);
            cloud.op(puff, Path.Op.UNION);
        }
        // Separates the cloud from the sun or moon behind it.
        canvas.drawPath(cloud, stroke(Color.BLACK, r * 0.2f));
        canvas.drawPath(cloud, fill(GRAY));
    }

    private static void drawLines(Canvas canvas, float x, float y, int color, float[][] lines) {
        Paint paint = stroke(color, UNIT * 0.12f);
        for (float[] l : lines) {
            canvas.drawLine(x + UNIT * l[0], y + UNIT * l[1], x + UNIT * l[2], y + UNIT * l[3], paint);
        }
    }

    private static Paint fill(int color) {
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(color);
        return paint;
    }

    private static Paint stroke(int color, float width) {
        Paint paint = fill(color);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(width);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        return paint;
    }
}
