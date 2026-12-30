package com.example.rummypulse.ui.festive;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.Typeface;

import androidx.annotation.Nullable;

import java.util.Locale;
import java.util.Random;

/**
 * Full-screen opening for {@link NewYearOverlayView}: the old year burns away into drifting embers,
 * sparks spiral in to form the new year, and a flash, shockwave and light rays mark its arrival
 * before the year shrinks into the banner. Without an old year (in January) only the arrival plays.
 * Every position is computed from the elapsed time, so frames can be drawn at any rate.
 */
final class YearRolloverHero {

    private static final float BACKDROP_IN_SEC = 0.6f;
    private static final float OLD_HOLD_END_SEC = 1.8f;
    private static final float SWEEP_SEC = 1.0f;
    private static final float ASSEMBLE_START_SEC = 3.0f;
    private static final float PARTICLE_DELAY_SEC = 0.45f;
    private static final float PARTICLE_FLIGHT_SEC = 1.15f;
    private static final float FINALE_SEC = ASSEMBLE_START_SEC + PARTICLE_DELAY_SEC + PARTICLE_FLIGHT_SEC;
    private static final float EXIT_START_SEC = FINALE_SEC + 2.3f;
    private static final float EXIT_SEC = 0.8f;
    private static final float END_SEC = EXIT_START_SEC + EXIT_SEC;
    private static final int BACKDROP_ALPHA = 200;
    private static final int RAY_COUNT = 14;

    private static final int OLD_COLOR = 0xFFC9CCDA;
    private static final int GOLD = 0xFFFFD600;
    private static final int VIOLET_LIGHT = 0xFFB47EFF;

    private final float density;
    private final float scaledDensity;
    private final Random random = new Random();
    @Nullable
    private final String oldYear;
    private final String newYear;
    private final String farewell;
    private final String greeting;
    // Shifts the timeline so that, without an old year, the arrival starts straight away.
    private final float offsetSec;

    private final Paint backdropPaint = new Paint();
    private final Paint yearPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dustPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rayPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint flashPaint = new Paint();
    private final Path rayPath = new Path();
    private final Rect oldBounds = new Rect();
    private final Rect newBounds = new Rect();

    private int preparedWidth;
    private int preparedHeight;
    private float centerX;
    private float centerY;

    // Old-year embers: start offset, release time, velocity, life and wobble phase.
    private float[] oldDx = new float[0];
    private float[] oldDy = new float[0];
    private float[] oldRelease = new float[0];
    private float[] oldVx = new float[0];
    private float[] oldVy = new float[0];
    private float[] oldLife = new float[0];
    private float[] oldPhase = new float[0];

    // New-year sparks: target offset, spiral start angle and radius, delay and colour.
    private float[] newDx = new float[0];
    private float[] newDy = new float[0];
    private float[] newAngle = new float[0];
    private float[] newRadius = new float[0];
    private float[] newDelay = new float[0];
    private int[] newColor = new int[0];

    private boolean finaleTaken;

    YearRolloverHero(float density, float scaledDensity, @Nullable String oldYear, String newYear,
                     String farewell, String greeting) {
        this.density = density;
        this.scaledDensity = scaledDensity;
        this.oldYear = oldYear;
        this.newYear = newYear;
        this.farewell = farewell.toUpperCase(Locale.getDefault());
        this.greeting = greeting.toUpperCase(Locale.getDefault());
        offsetSec = oldYear == null ? ASSEMBLE_START_SEC : 0f;

        backdropPaint.setColor(Color.BLACK);
        yearPaint.setTypeface(Typeface.DEFAULT_BOLD);
        yearPaint.setTextAlign(Paint.Align.LEFT);
        yearPaint.setLetterSpacing(0.04f);
        labelPaint.setTypeface(Typeface.DEFAULT_BOLD);
        labelPaint.setTextAlign(Paint.Align.CENTER);
        labelPaint.setLetterSpacing(0.32f);
        labelPaint.setTextSize(15f * scaledDensity);
        dustPaint.setStyle(Paint.Style.STROKE);
        dustPaint.setStrokeCap(Paint.Cap.ROUND);
        ringPaint.setStyle(Paint.Style.STROKE);
        flashPaint.setColor(Color.WHITE);
    }

    /** When, on the overlay's clock, the new year lands and the finale fireworks should fire. */
    float finaleSec() {
        return FINALE_SEC - offsetSec;
    }

    float endSec() {
        return END_SEC - offsetSec;
    }

    float centerX() {
        return centerX;
    }

    float centerY() {
        return centerY;
    }

    /** True once, on the first frame at or after the finale. */
    boolean takeFinale(float timeSec) {
        if (finaleTaken || timeSec < finaleSec()) {
            return false;
        }
        finaleTaken = true;
        return true;
    }

    void prepare(int width, int height) {
        if (width == preparedWidth && height == preparedHeight) {
            return;
        }
        preparedWidth = width;
        preparedHeight = height;
        centerX = width / 2f;
        centerY = height * 0.42f;
        // Rays fade out with distance so they read as light rather than solid wedges.
        rayPaint.setShader(new RadialGradient(centerX, centerY, Math.max(width, height) * 0.5f,
                new int[]{0x66FFD600, 0x22FFC400, 0x00FFC400}, new float[]{0f, 0.45f, 1f},
                Shader.TileMode.CLAMP));

        yearPaint.setTextSize(100f);
        String widest = oldYear != null && yearPaint.measureText(oldYear) > yearPaint.measureText(newYear)
                ? oldYear : newYear;
        float fitSize = 100f * width * 0.74f / yearPaint.measureText(widest);
        yearPaint.setTextSize(Math.min(92f * scaledDensity, fitSize));
        yearPaint.clearShadowLayer();

        int step = Math.max(4, Math.round(2.2f * density));
        if (oldYear != null) {
            float[] points = sample(oldYear, oldBounds, step);
            int count = points.length / 2;
            oldDx = new float[count];
            oldDy = new float[count];
            oldRelease = new float[count];
            oldVx = new float[count];
            oldVy = new float[count];
            oldLife = new float[count];
            oldPhase = new float[count];
            float halfWidth = oldBounds.width() / 2f;
            for (int i = 0; i < count; i++) {
                oldDx[i] = points[i * 2];
                oldDy[i] = points[i * 2 + 1];
                float normX = (oldDx[i] + halfWidth) / Math.max(1f, oldBounds.width());
                oldRelease[i] = normX * SWEEP_SEC + random.nextFloat() * 0.05f;
                oldVx[i] = (25f + random.nextFloat() * 90f) * density;
                oldVy[i] = -(15f + random.nextFloat() * 70f) * density;
                oldLife[i] = 0.9f + random.nextFloat() * 0.8f;
                oldPhase[i] = random.nextFloat() * 6.28f;
            }
        }

        float[] points = sample(newYear, newBounds, step + 1);
        int count = points.length / 2;
        newDx = new float[count];
        newDy = new float[count];
        newAngle = new float[count];
        newRadius = new float[count];
        newDelay = new float[count];
        newColor = new int[count];
        float reach = Math.max(width, height) * 0.62f;
        for (int i = 0; i < count; i++) {
            newDx[i] = points[i * 2];
            newDy[i] = points[i * 2 + 1];
            newAngle[i] = random.nextFloat() * 6.2832f;
            newRadius[i] = reach * (0.45f + random.nextFloat() * 0.55f);
            newDelay[i] = random.nextFloat() * PARTICLE_DELAY_SEC;
            float pick = random.nextFloat();
            newColor[i] = pick < 0.14f ? Color.WHITE : pick < 0.28f ? 0xFFFFA726 : GOLD;
        }
    }

    /** Draws the dimmed backdrop, which sits under the fireworks. */
    void drawBackdrop(Canvas canvas, float clockSec) {
        float fadeIn = Math.min(clockSec / BACKDROP_IN_SEC, 1f);
        float fadeOut = 1f - exitProgress(clockSec + offsetSec);
        backdropPaint.setAlpha((int) (BACKDROP_ALPHA * fadeIn * fadeOut));
        canvas.drawPaint(backdropPaint);
    }

    /** Draws the years, labels and effects, which sit over the fireworks. */
    void drawForeground(Canvas canvas, float clockSec) {
        float t = clockSec + offsetSec;
        if (oldYear != null) {
            drawOldYear(canvas, oldYear, t);
        }
        drawArrival(canvas, t);
    }

    private void drawOldYear(Canvas canvas, String text, float t) {
        float appear = Math.min(t / BACKDROP_IN_SEC, 1f);
        float burn = t - OLD_HOLD_END_SEC;
        float left = centerX - oldBounds.width() / 2f;
        float top = centerY - oldBounds.height() / 2f;

        if (burn < SWEEP_SEC + 0.1f) {
            float sweepX = left + oldBounds.width() * Math.max(0f, burn) / SWEEP_SEC;
            canvas.save();
            canvas.clipRect(sweepX, top - 40f * density, preparedWidth, top + oldBounds.height() + 40f * density);
            yearPaint.setColor(OLD_COLOR);
            yearPaint.setAlpha((int) (255 * appear));
            yearPaint.setShadowLayer(10f * density, 0f, 0f, 0x66FFFFFF);
            canvas.drawText(text, left - oldBounds.left, top - oldBounds.top, yearPaint);
            yearPaint.clearShadowLayer();
            canvas.restore();

            if (burn > 0f) {
                // Glowing burn front.
                dustPaint.setColor(0xFFFFB347);
                dustPaint.setAlpha(150);
                dustPaint.setStrokeWidth(3f * density);
                canvas.drawLine(sweepX, top - 6f * density, sweepX, top + oldBounds.height() + 6f * density, dustPaint);
            }

            float labelFade = burn <= 0f ? appear : Math.max(0f, 1f - burn / (SWEEP_SEC * 0.6f));
            labelPaint.setColor(OLD_COLOR);
            labelPaint.setAlpha((int) (220 * labelFade));
            canvas.drawText(farewell, centerX, top - 26f * density, labelPaint);
        }

        if (burn <= 0f) {
            return;
        }
        for (int i = 0; i < oldDx.length; i++) {
            float age = burn - oldRelease[i];
            if (age <= 0f || age >= oldLife[i]) {
                continue;
            }
            float f = age / oldLife[i];
            float x = centerX + oldDx[i] + oldVx[i] * age + 0.5f * 45f * density * age * age;
            float y = centerY + oldDy[i] + oldVy[i] * age - 0.5f * 35f * density * age * age
                    + (float) Math.sin(oldPhase[i] + age * 7f) * 3f * density;
            int color = f < 0.25f ? lerpColor(0xFFFFF3D6, 0xFFFFB347, f / 0.25f)
                    : lerpColor(0xFFFFB347, 0xFFFF4D2E, (f - 0.25f) / 0.75f);
            dustPaint.setColor(color);
            dustPaint.setAlpha((int) (255 * (1f - f) * (1f - f)));
            dustPaint.setStrokeWidth((2.6f - 1.6f * f) * density);
            canvas.drawPoint(x, y, dustPaint);
        }
    }

    private void drawArrival(Canvas canvas, float t) {
        float sinceStart = t - ASSEMBLE_START_SEC;
        if (sinceStart <= 0f) {
            return;
        }
        float sinceFinale = t - FINALE_SEC;
        float exit = exitProgress(t);
        float exitEased = exit * exit * (3f - 2f * exit);

        if (sinceFinale < 0.05f) {
            drawSparks(canvas, sinceStart);
            return;
        }

        float bannerY = preparedHeight - 60f * density;
        float scale = 1f - 0.62f * exitEased;
        float shiftY = (bannerY - centerY) * exitEased;
        float alpha = 1f - exit;

        canvas.save();
        canvas.translate(0f, shiftY);
        canvas.scale(scale, scale, centerX, centerY);

        drawRays(canvas, sinceFinale, alpha);

        float pop = Math.max(0f, 1f - sinceFinale / 0.4f);
        float popScale = 1f + 0.22f * pop * pop;
        canvas.save();
        canvas.scale(popScale, popScale, centerX, centerY);
        float pulse = 0.5f + 0.5f * (float) Math.sin(sinceFinale * 3f);
        yearPaint.setColor(GOLD);
        yearPaint.setAlpha((int) (255 * alpha));
        yearPaint.setShadowLayer((14f + 10f * pulse + 30f * pop) * density, 0f, 0f, 0xCCFFC400);
        float left = centerX - newBounds.width() / 2f;
        float top = centerY - newBounds.height() / 2f;
        canvas.drawText(newYear, left - newBounds.left, top - newBounds.top, yearPaint);
        yearPaint.clearShadowLayer();
        canvas.restore();

        float labelIn = Math.min(Math.max((sinceFinale - 0.15f) / 0.5f, 0f), 1f);
        labelPaint.setColor(VIOLET_LIGHT);
        labelPaint.setAlpha((int) (255 * labelIn * alpha));
        canvas.drawText(greeting, centerX, top - (26f + 14f * (1f - labelIn)) * density, labelPaint);
        canvas.restore();

        drawShockwave(canvas, sinceFinale);
        float flash = 1f - sinceFinale / 0.45f;
        if (flash > 0f) {
            flashPaint.setAlpha((int) (150 * flash));
            canvas.drawPaint(flashPaint);
        }
    }

    /** Sparks spiral in from around the screen and settle into the new year's shape. */
    private void drawSparks(Canvas canvas, float sinceStart) {
        for (int i = 0; i < newDx.length; i++) {
            float p = (sinceStart - newDelay[i]) / PARTICLE_FLIGHT_SEC;
            if (p <= 0f) {
                continue;
            }
            p = Math.min(p, 1f);
            float eased = 1f - (1f - p) * (1f - p) * (1f - p);
            float tail = Math.max(0f, eased - 0.022f);
            float headX = sparkX(i, eased);
            float headY = sparkY(i, eased);
            dustPaint.setColor(newColor[i]);
            dustPaint.setAlpha((int) (255 * Math.min(p * 2.5f, 1f) * (0.55f + 0.45f * p)));
            dustPaint.setStrokeWidth((1.3f + 1.2f * p) * density);
            if (p < 1f) {
                canvas.drawLine(sparkX(i, tail), sparkY(i, tail), headX, headY, dustPaint);
            } else {
                canvas.drawPoint(headX, headY, dustPaint);
            }
        }
    }

    private float sparkX(int i, float eased) {
        float radius = newRadius[i] * (1f - eased);
        double angle = newAngle[i] + (1f - eased) * 2.4f;
        return centerX + newDx[i] + (float) Math.cos(angle) * radius;
    }

    private float sparkY(int i, float eased) {
        float radius = newRadius[i] * (1f - eased);
        double angle = newAngle[i] + (1f - eased) * 2.4f;
        return centerY + newDy[i] + (float) Math.sin(angle) * radius;
    }

    private void drawRays(Canvas canvas, float sinceFinale, float alpha) {
        float grow = Math.min(sinceFinale / 0.6f, 1f);
        float radius = Math.max(preparedWidth, preparedHeight) * 0.5f * grow;
        if (radius < 1f) {
            return;
        }
        float rotation = sinceFinale * 10f;
        double half = Math.PI / RAY_COUNT / 5.0;
        rayPaint.setAlpha((int) (255 * alpha * grow));
        rayPath.reset();
        for (int i = 0; i < RAY_COUNT; i++) {
            double angle = Math.toRadians(rotation) + i * 2 * Math.PI / RAY_COUNT;
            rayPath.moveTo(centerX, centerY);
            rayPath.lineTo(centerX + (float) Math.cos(angle - half) * radius,
                    centerY + (float) Math.sin(angle - half) * radius);
            rayPath.lineTo(centerX + (float) Math.cos(angle + half) * radius,
                    centerY + (float) Math.sin(angle + half) * radius);
            rayPath.close();
        }
        canvas.drawPath(rayPath, rayPaint);
    }

    private void drawShockwave(Canvas canvas, float sinceFinale) {
        float life = 1f - sinceFinale / 0.9f;
        if (life <= 0f) {
            return;
        }
        float radius = (40f + 520f * (1f - life * life)) * density;
        ringPaint.setColor(GOLD);
        ringPaint.setAlpha((int) (200 * life));
        ringPaint.setStrokeWidth((2f + 6f * life) * density);
        canvas.drawCircle(centerX, centerY, radius, ringPaint);
        ringPaint.setColor(Color.WHITE);
        ringPaint.setAlpha((int) (120 * life));
        ringPaint.setStrokeWidth(1.5f * density);
        canvas.drawCircle(centerX, centerY, radius * 0.82f, ringPaint);
    }

    private float exitProgress(float t) {
        return Math.min(Math.max((t - EXIT_START_SEC) / EXIT_SEC, 0f), 1f);
    }

    /** Offsets, from the text's centre, of points spread over the glyphs of {@code text}. */
    private float[] sample(String text, Rect bounds, int step) {
        yearPaint.getTextBounds(text, 0, text.length(), bounds);
        int width = bounds.width() + 2;
        int height = bounds.height() + 2;
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        yearPaint.setColor(Color.WHITE);
        canvas.drawText(text, 1 - bounds.left, 1 - bounds.top, yearPaint);
        int[] pixels = new int[width * height];
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height);
        bitmap.recycle();

        float[] points = new float[(width / step + 1) * (height / step + 1) * 2];
        int count = 0;
        for (int y = 0; y < height; y += step) {
            for (int x = 0; x < width; x += step) {
                if (Color.alpha(pixels[y * width + x]) < 128) {
                    continue;
                }
                points[count++] = x - width / 2f + (random.nextFloat() - 0.5f) * step * 0.6f;
                points[count++] = y - height / 2f + (random.nextFloat() - 0.5f) * step * 0.6f;
            }
        }
        float[] result = new float[count];
        System.arraycopy(points, 0, result, 0, count);
        return result;
    }

    private static int lerpColor(int from, int to, float f) {
        float g = Math.min(Math.max(f, 0f), 1f);
        return Color.argb(255,
                (int) (Color.red(from) + (Color.red(to) - Color.red(from)) * g),
                (int) (Color.green(from) + (Color.green(to) - Color.green(from)) * g),
                (int) (Color.blue(from) + (Color.blue(to) - Color.blue(from)) * g));
    }
}
