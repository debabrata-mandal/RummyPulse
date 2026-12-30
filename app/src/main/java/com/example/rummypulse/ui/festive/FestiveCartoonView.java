package com.example.rummypulse.ui.festive;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewOutlineProvider;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.example.rummypulse.R;

import java.util.Arrays;
import java.util.Calendar;
import java.util.Random;

/**
 * Festive cartoon strip that loops two scenes, each for {@link #SCENE_SEC} with a short fade
 * between them: Santa's sleigh crossing a moonlit village and dropping presents, and a party-hat
 * snowman popping confetti beside balloons spelling the new year. It opens on the scene for the
 * current season ({@link NewYearSeason} or {@link ChristmasSeason}), is hidden outside both
 * seasons, and is shown as a still frame of that opening scene when system animations are off.
 */
public class FestiveCartoonView extends View {

    private static final long MAX_FRAME_STEP_MS = 50;
    private static final int STAR_COUNT = 26;
    private static final int FLAKE_COUNT = 34;
    private static final int MAX_GIFTS = 6;
    private static final int MAX_CONFETTI = 90;
    private static final float SLEIGH_LAP_SEC = 8f;
    private static final float GIFT_INTERVAL_SEC = 1.3f;
    private static final float GIFT_FADE_SEC = 1f;
    private static final float POP_INTERVAL_SEC = 3.6f;
    private static final float BUBBLE_SEC = 2.2f;
    /** Time shown when animations are off, chosen so the sleigh is mid-sky. */
    private static final float STILL_FRAME_SEC = 3.4f;
    private static final float DESIGN_HEIGHT_DP = 130f;
    private static final float MAX_SCENE_SCALE = 1.35f;
    /** How long each scene plays; two full sleigh laps, so the sleigh never vanishes mid-sky. */
    private static final float SCENE_SEC = 2f * SLEIGH_LAP_SEC;
    private static final float SCENE_FADE_SEC = 0.5f;

    // Gold, violet-light, mint, coral and sky blue from the app palette.
    private static final int[] FESTIVE_COLORS = {0xFFFFD600, 0xFFB47EFF, 0xFF00E676, 0xFFFF5252, 0xFF40C4FF};

    private final float density;
    private final boolean opensWithNewYear;
    private boolean newYear;
    private final String[] yearDigits;
    private final String bubbleText;

    private final float[] starX = new float[STAR_COUNT];
    private final float[] starY = new float[STAR_COUNT];
    private final float[] starPhase = new float[STAR_COUNT];
    private final float[] starSize = new float[STAR_COUNT];

    private final float[] flakeX = new float[FLAKE_COUNT];
    private final float[] flakeY = new float[FLAKE_COUNT];
    private final float[] flakeSpeed = new float[FLAKE_COUNT];
    private final float[] flakeSize = new float[FLAKE_COUNT];

    private final float[] giftX = new float[MAX_GIFTS];
    private final float[] giftY = new float[MAX_GIFTS];
    private final float[] giftVx = new float[MAX_GIFTS];
    private final float[] giftVy = new float[MAX_GIFTS];
    private final float[] giftRotation = new float[MAX_GIFTS];
    private final float[] giftLandedSec = new float[MAX_GIFTS];
    private final int[] giftColor = new int[MAX_GIFTS];
    private final boolean[] giftLive = new boolean[MAX_GIFTS];

    private final float[] confettiX = new float[MAX_CONFETTI];
    private final float[] confettiY = new float[MAX_CONFETTI];
    private final float[] confettiVx = new float[MAX_CONFETTI];
    private final float[] confettiVy = new float[MAX_CONFETTI];
    private final float[] confettiRotation = new float[MAX_CONFETTI];
    private final float[] confettiSpin = new float[MAX_CONFETTI];
    private final float[] confettiAge = new float[MAX_CONFETTI];
    private final int[] confettiColor = new int[MAX_CONFETTI];
    private final boolean[] confettiLive = new boolean[MAX_CONFETTI];

    private final Random random = new Random();
    private final Paint skyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint digitPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bubblePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final Path backHill = new Path();
    private final Path frontHill = new Path();
    private final RectF rect = new RectF();

    private float sceneScale = 1f;
    private float sceneTop;
    private int sceneWidth;
    private int sceneHeight;
    private boolean animate;
    private long lastFrameMs;
    private float elapsedSec;
    private float nextGiftSec = 0.8f;
    private float nextPopSec = 1.2f;
    private float lastPopSec = -100f;
    private float popperMouthX;
    private float popperMouthY;

    public FestiveCartoonView(Context context) {
        this(context, null);
    }

    public FestiveCartoonView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        density = getResources().getDisplayMetrics().density;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);

        Calendar today = Calendar.getInstance();
        opensWithNewYear = isInEditMode() || NewYearSeason.isActive(today);
        newYear = opensWithNewYear;
        if (!isInEditMode() && !opensWithNewYear && !ChristmasSeason.isActive(today)) {
            setVisibility(GONE);
        }
        int celebrated = NewYearSeason.celebratedYear(today);
        String year = String.valueOf(celebrated);
        yearDigits = new String[year.length()];
        for (int i = 0; i < year.length(); i++) {
            yearDigits[i] = String.valueOf(year.charAt(i));
        }
        bubbleText = context.getString(R.string.festive_cartoon_bubble, celebrated);

        float cornerRadius = 26f * density;
        setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), cornerRadius);
            }
        });
        setClipToOutline(true);

        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeCap(Paint.Cap.ROUND);
        strokePaint.setStrokeJoin(Paint.Join.ROUND);
        float sp = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 1f, getResources().getDisplayMetrics());
        digitPaint.setColor(0xFFFFFFFF);
        digitPaint.setTextAlign(Paint.Align.CENTER);
        digitPaint.setTypeface(Typeface.DEFAULT_BOLD);
        digitPaint.setTextSize(14f * sp);
        digitPaint.setShadowLayer(2f * density, 0f, 1f * density, 0x66000000);
        bubblePaint.setColor(0xFF4527A0);
        bubblePaint.setTextAlign(Paint.Align.CENTER);
        bubblePaint.setTypeface(Typeface.DEFAULT_BOLD);
        bubblePaint.setTextSize(12f * sp);

        Random layout = new Random(2027L);
        for (int i = 0; i < STAR_COUNT; i++) {
            starX[i] = layout.nextFloat();
            starY[i] = layout.nextFloat() * 0.55f;
            starPhase[i] = layout.nextFloat() * 6.28f;
            starSize[i] = 0.6f + layout.nextFloat() * 0.9f;
        }
        for (int i = 0; i < FLAKE_COUNT; i++) {
            flakeX[i] = layout.nextFloat();
            flakeY[i] = layout.nextFloat();
            flakeSpeed[i] = 0.08f + layout.nextFloat() * 0.12f;
            flakeSize[i] = 0.8f + layout.nextFloat() * 1.2f;
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        animate = isInEditMode() || Settings.Global.getFloat(getContext().getContentResolver(),
                Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f;
        lastFrameMs = 0;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        // The cartoon has no natural height: it fills whatever height its container gives it
        // exactly, and asks for none otherwise, so it never stretches a wrap_content parent.
        setMeasuredDimension(getDefaultSize(getSuggestedMinimumWidth(), widthMeasureSpec),
                resolveSize(0, heightMeasureSpec));
    }

    @Override
    protected void onSizeChanged(int viewW, int viewH, int oldw, int oldh) {
        super.onSizeChanged(viewW, viewH, oldw, oldh);
        skyPaint.setShader(new LinearGradient(0f, 0f, 0f, viewH,
                new int[]{0xFF0B1030, 0xFF1E1748, 0xFF3A2468}, null, Shader.TileMode.CLAMP));
        // The scene is laid out for a strip DESIGN_HEIGHT_DP tall. Taller cards scale it up a little
        // and sit it on the bottom edge, leaving open starry sky above.
        float designHeight = DESIGN_HEIGHT_DP * density;
        sceneScale = Math.max(1f, Math.min(viewH / designHeight, MAX_SCENE_SCALE));
        int w = Math.round(viewW / sceneScale);
        int h = Math.round(Math.min(viewH / sceneScale, designHeight));
        sceneWidth = w;
        sceneHeight = h;
        sceneTop = viewH - h * sceneScale;
        backHill.reset();
        backHill.moveTo(0f, h * 0.78f);
        backHill.cubicTo(w * 0.25f, h * 0.62f, w * 0.45f, h * 0.86f, w * 0.7f, h * 0.74f);
        backHill.cubicTo(w * 0.85f, h * 0.68f, w * 0.95f, h * 0.72f, w, h * 0.70f);
        backHill.lineTo(w, h);
        backHill.lineTo(0f, h);
        backHill.close();
        frontHill.reset();
        frontHill.moveTo(0f, h * 0.88f);
        frontHill.cubicTo(w * 0.3f, h * 0.80f, w * 0.6f, h * 0.95f, w, h * 0.84f);
        frontHill.lineTo(w, h);
        frontHill.lineTo(0f, h);
        frontHill.close();
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        float stepSec = 0f;
        if (animate) {
            long now = SystemClock.uptimeMillis();
            // A long gap (scrolled away or first frame) must not jump the scene forward.
            stepSec = lastFrameMs == 0 ? 0f : Math.min(now - lastFrameMs, MAX_FRAME_STEP_MS) / 1000f;
            lastFrameMs = now;
            elapsedSec += stepSec;
        }
        float t = animate ? elapsedSec : STILL_FRAME_SEC;
        float loopSec = t % (2f * SCENE_SEC);
        boolean showNewYear = opensWithNewYear != (loopSec >= SCENE_SEC);
        if (showNewYear != newYear) {
            switchScene(showNewYear);
        }
        float intoScene = loopSec % SCENE_SEC;
        float edgeSec = Math.min(intoScene, SCENE_SEC - intoScene);
        float sceneFade = animate && edgeSec < SCENE_FADE_SEC ? 1f - edgeSec / SCENE_FADE_SEC : 0f;

        skyPaint.setAlpha(255);
        canvas.drawRect(0f, 0f, w, h, skyPaint);
        drawStars(canvas, w, h, t);
        int viewW = w;
        int viewH = h;
        w = sceneWidth;
        h = sceneHeight;
        canvas.save();
        canvas.translate(0f, sceneTop);
        canvas.scale(sceneScale, sceneScale);
        drawMoon(canvas, w - 42f * density, 28f * density, newYear ? 9f * density : 12f * density);
        fillPaint.setColor(0xFF9FA8DA);
        canvas.drawPath(backHill, fillPaint);
        if (newYear) {
            drawNewYearScene(canvas, w, h, t, stepSec);
        } else {
            drawVillage(canvas, w, h, t);
            fillPaint.setColor(0xFFEFF3FF);
            canvas.drawPath(frontHill, fillPaint);
            drawSleighScene(canvas, w, h, t, stepSec);
        }
        canvas.restore();
        if (sceneFade > 0f) {
            // Dip the scene into the night sky while one scene hands over to the other.
            skyPaint.setAlpha(Math.round(255 * sceneFade));
            canvas.drawRect(0f, 0f, viewW, viewH, skyPaint);
            skyPaint.setAlpha(255);
        }
        drawSnow(canvas, viewW, viewH, t);

        if (animate) {
            postInvalidateOnAnimation();
        }
    }

    /** Clears the outgoing scene's presents and confetti so the next visit starts fresh. */
    private void switchScene(boolean toNewYear) {
        newYear = toNewYear;
        Arrays.fill(giftLive, false);
        Arrays.fill(confettiLive, false);
        nextGiftSec = elapsedSec + 0.8f;
        nextPopSec = elapsedSec + 1.2f;
        lastPopSec = -100f;
    }

    private void drawStars(Canvas canvas, int w, int h, float t) {
        for (int i = 0; i < STAR_COUNT; i++) {
            float twinkle = 0.5f + 0.5f * (float) Math.sin(t * 2.2f + starPhase[i]);
            fillPaint.setColor(i % 5 == 0 ? 0xFFFFE082 : 0xFFFFFFFF);
            fillPaint.setAlpha((int) (70 + 160 * twinkle));
            canvas.drawCircle(starX[i] * w, starY[i] * h, starSize[i] * density * (0.7f + 0.5f * twinkle), fillPaint);
        }
    }

    private void drawMoon(Canvas canvas, float cx, float cy, float r) {
        for (int i = 3; i >= 1; i--) {
            fillPaint.setColor(0xFFFFF59D);
            fillPaint.setAlpha(14 * (4 - i));
            canvas.drawCircle(cx, cy, r + i * 4f * density, fillPaint);
        }
        fillPaint.setColor(0xFFFFF8E1);
        canvas.drawCircle(cx, cy, r, fillPaint);
        fillPaint.setColor(0x1F8D6E63);
        canvas.drawCircle(cx - r * 0.35f, cy - r * 0.2f, r * 0.22f, fillPaint);
        canvas.drawCircle(cx + r * 0.3f, cy + r * 0.35f, r * 0.15f, fillPaint);
    }

    private void drawSnow(Canvas canvas, int w, int h, float t) {
        fillPaint.setColor(0xFFFFFFFF);
        for (int i = 0; i < FLAKE_COUNT; i++) {
            float y = ((flakeY[i] + t * flakeSpeed[i]) % 1f) * (h + 6f * density) - 3f * density;
            float x = flakeX[i] * w + 6f * density * (float) Math.sin(t * 0.9f + i);
            fillPaint.setAlpha(150 + (i % 4) * 25);
            canvas.drawCircle(x, y, flakeSize[i] * density, fillPaint);
        }
    }

    // ---------------------------------------------------------------- Christmas

    private void drawVillage(Canvas canvas, int w, int h, float t) {
        drawHouse(canvas, w * 0.13f, h * 0.84f, t, 0f);
        drawTree(canvas, w * 0.30f, h * 0.86f, 30f * density);
        drawTree(canvas, w * 0.66f, h * 0.83f, 24f * density);
        drawHouse(canvas, w * 0.84f, h * 0.80f, t, 1.7f);
    }

    private void drawHouse(Canvas canvas, float cx, float baseY, float t, float phase) {
        float d = density;
        float halfW = 14f * d;
        float wallTop = baseY - 18f * d;
        // Chimney smoke drifts up and fades.
        float chimneyX = cx + 7f * d;
        float chimneyTop = wallTop - 11f * d;
        for (int k = 0; k < 3; k++) {
            float p = ((t * 0.45f) + k / 3f + phase) % 1f;
            fillPaint.setColor(0xFFE8EAF6);
            fillPaint.setAlpha((int) (120 * (1f - p)));
            canvas.drawCircle(chimneyX + 3f * d * (float) Math.sin(p * 6f + phase),
                    chimneyTop - p * 18f * d, (1.5f + 3f * p) * d, fillPaint);
        }
        fillPaint.setColor(0xFF4A3470);
        canvas.drawRect(chimneyX - 2.5f * d, chimneyTop, chimneyX + 2.5f * d, wallTop, fillPaint);
        fillPaint.setColor(0xFF3B2A5C);
        canvas.drawRect(cx - halfW, wallTop, cx + halfW, baseY, fillPaint);
        // Roof with a snow cap.
        path.reset();
        path.moveTo(cx - halfW - 3f * d, wallTop + 1f * d);
        path.lineTo(cx, wallTop - 12f * d);
        path.lineTo(cx + halfW + 3f * d, wallTop + 1f * d);
        path.close();
        fillPaint.setColor(0xFFF5F7FF);
        canvas.drawPath(path, fillPaint);
        // Warm, gently flickering windows.
        float flicker = 0.85f + 0.15f * (float) Math.sin(t * 7f + phase * 3f);
        fillPaint.setColor(0xFFFFC107);
        fillPaint.setAlpha((int) (255 * flicker));
        canvas.drawRect(cx - 9f * d, wallTop + 5f * d, cx - 3f * d, wallTop + 11f * d, fillPaint);
        canvas.drawRect(cx + 3f * d, wallTop + 5f * d, cx + 9f * d, wallTop + 11f * d, fillPaint);
    }

    private void drawTree(Canvas canvas, float cx, float baseY, float height) {
        float d = density;
        fillPaint.setColor(0xFF5D4037);
        canvas.drawRect(cx - 1.5f * d, baseY - 4f * d, cx + 1.5f * d, baseY, fillPaint);
        int[] greens = {0xFF1B5E20, 0xFF2E7D32, 0xFF388E3C};
        for (int i = 0; i < 3; i++) {
            float bottom = baseY - 3f * d - i * height * 0.24f;
            float halfW = height * (0.36f - i * 0.08f);
            path.reset();
            path.moveTo(cx - halfW, bottom);
            path.lineTo(cx, bottom - height * 0.42f);
            path.lineTo(cx + halfW, bottom);
            path.close();
            fillPaint.setColor(greens[i]);
            canvas.drawPath(path, fillPaint);
        }
        fillPaint.setColor(0xFFFFD600);
        canvas.drawCircle(cx, baseY - 3f * d - height * 0.9f, 2f * d, fillPaint);
    }

    private void drawSleighScene(Canvas canvas, int w, int h, float t, float stepSec) {
        float d = density;
        float travel = w + 260f * d;
        float speed = travel / SLEIGH_LAP_SEC;
        float progress = (t % SLEIGH_LAP_SEC) / SLEIGH_LAP_SEC;
        float x = -130f * d + progress * travel;
        float y = 44f * d + 10f * d * (float) Math.sin(progress * Math.PI * 3);
        float slope = 10f * d * (float) (Math.cos(progress * Math.PI * 3) * Math.PI * 3) / travel;
        float tilt = (float) Math.toDegrees(Math.atan(slope));

        // Magic sparkle trail behind the runners.
        for (int k = 1; k <= 10; k++) {
            float p = progress - k * 0.006f;
            float tx = -130f * d + p * travel - 24f * d;
            float ty = 44f * d + 10f * d * (float) Math.sin(p * Math.PI * 3) + 10f * d;
            fillPaint.setColor(k % 2 == 0 ? 0xFFFFD600 : 0xFFFFFFFF);
            fillPaint.setAlpha((int) (220 * (1f - k / 11f)));
            canvas.drawCircle(tx, ty + 2f * d * (float) Math.sin(t * 12f + k), (1.6f - k * 0.1f) * d, fillPaint);
        }

        if (animate) {
            if (elapsedSec >= nextGiftSec) {
                nextGiftSec = elapsedSec + GIFT_INTERVAL_SEC;
                if (x > 20f * d && x < w - 20f * d) {
                    spawnGift(x - 18f * d, y - 8f * d, speed * 0.35f);
                }
            }
            updateGifts(stepSec, h * 0.86f);
        }
        drawGifts(canvas);

        canvas.save();
        canvas.translate(x, y);
        canvas.rotate(tilt);
        strokePaint.setColor(0xFFFFC107);
        strokePaint.setStrokeWidth(1.2f * d);
        canvas.drawLine(18f * d, -3f * d, 74f * d, -2f * d, strokePaint);
        drawReindeer(canvas, 44f * d, 2f * d, t, false);
        drawReindeer(canvas, 80f * d, 0f, t + 0.15f, true);
        drawSleigh(canvas, t);
        canvas.restore();
    }

    private void drawReindeer(Canvas canvas, float x, float y, float t, boolean rudolph) {
        float d = density;
        float swing = (float) Math.sin(t * 14f);
        strokePaint.setColor(0xFF6D4127);
        strokePaint.setStrokeWidth(2.2f * d);
        drawLeg(canvas, x + 8f * d, y + 3f * d, 35f * swing);
        drawLeg(canvas, x + 5f * d, y + 3f * d, -25f * swing);
        drawLeg(canvas, x - 7f * d, y + 3f * d, -35f * swing);
        drawLeg(canvas, x - 4f * d, y + 3f * d, 25f * swing);

        fillPaint.setColor(0xFFFFFFFF);
        canvas.drawCircle(x - 11f * d, y - 3f * d, 2.2f * d, fillPaint);
        fillPaint.setColor(0xFF8D5A3B);
        rect.set(x - 11f * d, y - 5f * d, x + 11f * d, y + 5f * d);
        canvas.drawOval(rect, fillPaint);
        strokePaint.setColor(0xFF8D5A3B);
        strokePaint.setStrokeWidth(5f * d);
        canvas.drawLine(x + 7f * d, y - 3f * d, x + 12f * d, y - 9f * d, strokePaint);

        strokePaint.setColor(0xFFE0C08F);
        strokePaint.setStrokeWidth(1.4f * d);
        canvas.drawLine(x + 12.5f * d, y - 15.5f * d, x + 9.5f * d, y - 23f * d, strokePaint);
        canvas.drawLine(x + 11f * d, y - 19.5f * d, x + 7.5f * d, y - 21f * d, strokePaint);
        canvas.drawLine(x + 15f * d, y - 15.5f * d, x + 17f * d, y - 23f * d, strokePaint);
        canvas.drawLine(x + 16f * d, y - 19.5f * d, x + 19.5f * d, y - 21f * d, strokePaint);

        fillPaint.setColor(0xFF8D5A3B);
        canvas.drawCircle(x + 14f * d, y - 12f * d, 4.5f * d, fillPaint);
        rect.set(x + 11f * d, y - 17f * d, x + 14f * d, y - 13.5f * d);
        canvas.drawOval(rect, fillPaint);
        fillPaint.setColor(0xFFA47250);
        rect.set(x + 15f * d, y - 12.5f * d, x + 21.5f * d, y - 8.5f * d);
        canvas.drawOval(rect, fillPaint);
        fillPaint.setColor(0xFF1A1A1A);
        canvas.drawCircle(x + 15.5f * d, y - 13.5f * d, 0.9f * d, fillPaint);
        if (rudolph) {
            float glow = 0.5f + 0.5f * (float) Math.sin(t * 6f);
            fillPaint.setColor(0xFFFF1744);
            fillPaint.setAlpha((int) (60 + 70 * glow));
            canvas.drawCircle(x + 21.5f * d, y - 10.5f * d, (3.5f + 1.5f * glow) * d, fillPaint);
            fillPaint.setAlpha(255);
            canvas.drawCircle(x + 21.5f * d, y - 10.5f * d, 2f * d, fillPaint);
        } else {
            fillPaint.setColor(0xFF3E2723);
            canvas.drawCircle(x + 21.5f * d, y - 10.5f * d, 1.5f * d, fillPaint);
        }
        fillPaint.setColor(0xFFFFD600);
        canvas.drawCircle(x + 9.5f * d, y - 5f * d, 1.6f * d, fillPaint);
    }

    private void drawLeg(Canvas canvas, float sx, float sy, float angleDeg) {
        double a = Math.toRadians(angleDeg);
        float len = 9f * density;
        canvas.drawLine(sx, sy, sx + (float) Math.sin(a) * len, sy + (float) Math.cos(a) * len, strokePaint);
    }

    private void drawSleigh(Canvas canvas, float t) {
        float d = density;
        // Sack of presents behind Santa.
        fillPaint.setColor(0xFF8D6E63);
        canvas.drawCircle(-19f * d, -11f * d, 6.5f * d, fillPaint);
        fillPaint.setColor(0xFF00E676);
        canvas.drawRect(-23f * d, -20f * d, -18f * d, -15f * d, fillPaint);
        fillPaint.setColor(0xFFB47EFF);
        canvas.drawRect(-18f * d, -19f * d, -13.5f * d, -14.5f * d, fillPaint);

        // Santa.
        fillPaint.setColor(0xFFD32F2F);
        canvas.drawCircle(-5f * d, -8f * d, 7.5f * d, fillPaint);
        fillPaint.setColor(0xFFFFD1B0);
        canvas.drawCircle(-4.5f * d, -19f * d, 4.5f * d, fillPaint);
        fillPaint.setColor(0xFFFFFFFF);
        rect.set(-9.5f * d, -18f * d, 0.5f * d, -10f * d);
        canvas.drawOval(rect, fillPaint);
        fillPaint.setColor(0xFF1A1A1A);
        canvas.drawCircle(-5.8f * d, -20f * d, 0.7f * d, fillPaint);
        canvas.drawCircle(-2.8f * d, -20f * d, 0.7f * d, fillPaint);
        fillPaint.setColor(0xFFFF8A80);
        canvas.drawCircle(-4.3f * d, -18.2f * d, 1f * d, fillPaint);
        path.reset();
        path.moveTo(-9f * d, -22f * d);
        path.lineTo(0f, -22f * d);
        path.lineTo(-11f * d, -30f * d);
        path.close();
        fillPaint.setColor(0xFFD32F2F);
        canvas.drawPath(path, fillPaint);
        fillPaint.setColor(0xFFFFFFFF);
        rect.set(-9.5f * d, -24f * d, 0.5f * d, -21f * d);
        canvas.drawRoundRect(rect, 1.5f * d, 1.5f * d, fillPaint);
        canvas.drawCircle(-11.5f * d, -30.5f * d, 1.9f * d, fillPaint);
        // Waving arm.
        double wave = Math.toRadians(-60 + 28 * Math.sin(t * 6f));
        float shoulderX = -1f * d;
        float shoulderY = -12f * d;
        float handX = shoulderX + (float) Math.cos(wave) * 8f * d;
        float handY = shoulderY + (float) Math.sin(wave) * 8f * d;
        strokePaint.setColor(0xFFD32F2F);
        strokePaint.setStrokeWidth(3f * d);
        canvas.drawLine(shoulderX, shoulderY, handX, handY, strokePaint);
        canvas.drawCircle(handX, handY, 2f * d, fillPaint);

        // Sleigh body and runners.
        path.reset();
        path.moveTo(-25f * d, -11f * d);
        path.lineTo(-22f * d, 6f * d);
        path.lineTo(10f * d, 6f * d);
        path.quadTo(19f * d, 6f * d, 19f * d, -3f * d);
        path.quadTo(19f * d, -8f * d, 15f * d, -7f * d);
        path.lineTo(8f * d, -2f * d);
        path.lineTo(-18f * d, -2f * d);
        path.lineTo(-19f * d, -11f * d);
        path.close();
        fillPaint.setColor(0xFFC62828);
        canvas.drawPath(path, fillPaint);
        strokePaint.setColor(0xFFFFC107);
        strokePaint.setStrokeWidth(1.3f * d);
        canvas.drawLine(-21f * d, 2f * d, 12f * d, 2f * d, strokePaint);
        strokePaint.setStrokeWidth(1.8f * d);
        canvas.drawLine(-14f * d, 6f * d, -14f * d, 10f * d, strokePaint);
        canvas.drawLine(6f * d, 6f * d, 6f * d, 10f * d, strokePaint);
        path.reset();
        path.moveTo(-25f * d, 10f * d);
        path.lineTo(14f * d, 10f * d);
        path.quadTo(23f * d, 10f * d, 21f * d, 4f * d);
        canvas.drawPath(path, strokePaint);
    }

    private void spawnGift(float x, float y, float vx) {
        for (int i = 0; i < MAX_GIFTS; i++) {
            if (!giftLive[i]) {
                giftLive[i] = true;
                giftX[i] = x;
                giftY[i] = y;
                giftVx[i] = vx;
                giftVy[i] = -25f * density;
                giftRotation[i] = random.nextFloat() * 40f - 20f;
                giftLandedSec[i] = -1f;
                giftColor[i] = FESTIVE_COLORS[random.nextInt(FESTIVE_COLORS.length)];
                return;
            }
        }
    }

    private void updateGifts(float stepSec, float groundY) {
        for (int i = 0; i < MAX_GIFTS; i++) {
            if (!giftLive[i]) {
                continue;
            }
            if (giftLandedSec[i] >= 0f) {
                if (elapsedSec - giftLandedSec[i] > GIFT_FADE_SEC) {
                    giftLive[i] = false;
                }
                continue;
            }
            giftVy[i] += 200f * density * stepSec;
            giftX[i] += giftVx[i] * stepSec;
            giftY[i] += giftVy[i] * stepSec;
            giftRotation[i] += 220f * stepSec;
            if (giftY[i] >= groundY) {
                giftY[i] = groundY;
                giftRotation[i] = 0f;
                giftLandedSec[i] = elapsedSec;
            }
        }
    }

    private void drawGifts(Canvas canvas) {
        for (int i = 0; i < MAX_GIFTS; i++) {
            if (!giftLive[i]) {
                continue;
            }
            int alpha = giftLandedSec[i] < 0f ? 255
                    : (int) (255 * Math.max(0f, 1f - (elapsedSec - giftLandedSec[i]) / GIFT_FADE_SEC));
            canvas.save();
            canvas.rotate(giftRotation[i], giftX[i], giftY[i]);
            drawGift(canvas, giftX[i], giftY[i], 4.5f * density, giftColor[i], alpha);
            canvas.restore();
        }
    }

    private void drawGift(Canvas canvas, float cx, float cy, float half, int color, int alpha) {
        float d = density;
        fillPaint.setColor(color);
        fillPaint.setAlpha(alpha);
        canvas.drawRect(cx - half, cy - half, cx + half, cy + half, fillPaint);
        strokePaint.setColor(0xFFFFFFFF);
        strokePaint.setAlpha(alpha);
        strokePaint.setStrokeWidth(1.3f * d);
        canvas.drawLine(cx, cy - half, cx, cy + half, strokePaint);
        canvas.drawLine(cx - half, cy, cx + half, cy, strokePaint);
        fillPaint.setColor(0xFFFFFFFF);
        fillPaint.setAlpha(alpha);
        canvas.drawCircle(cx - 1.5f * d, cy - half - 1f * d, 1.4f * d, fillPaint);
        canvas.drawCircle(cx + 1.5f * d, cy - half - 1f * d, 1.4f * d, fillPaint);
    }

    // ---------------------------------------------------------------- New Year

    private void drawNewYearScene(Canvas canvas, int w, int h, float t, float stepSec) {
        float d = density;
        fillPaint.setColor(0xFFEFF3FF);
        canvas.drawPath(frontHill, fillPaint);

        float anchorX = w * 0.21f;
        float anchorY = h * 0.86f;
        drawBalloons(canvas, w, anchorX, anchorY, t);
        drawGift(canvas, anchorX, anchorY - 4f * d, 5f * d, 0xFFB47EFF, 255);

        float sinceLastPop = t - lastPopSec;
        if (animate && elapsedSec >= nextPopSec) {
            nextPopSec = elapsedSec + POP_INTERVAL_SEC;
            lastPopSec = elapsedSec;
            sinceLastPop = 0f;
            burstConfetti(popperMouthX, popperMouthY);
        }
        drawSnowman(canvas, w * 0.78f, h * 0.93f, t, sinceLastPop);
        if (animate) {
            updateConfetti(stepSec, h);
        }
        drawConfetti(canvas);
        if (sinceLastPop >= 0f && sinceLastPop < BUBBLE_SEC) {
            float snowmanX = w * 0.78f;
            drawBubble(canvas, snowmanX - 72f * d, 22f * d, snowmanX - 13f * d, 50f * d, sinceLastPop);
        }
    }

    private void drawBalloons(Canvas canvas, int w, float anchorX, float anchorY, float t) {
        float d = density;
        float rx = 11f * d;
        float ry = 13.5f * d;
        float startX = w * 0.21f - (yearDigits.length - 1) * 13.5f * d;
        for (int i = 0; i < yearDigits.length; i++) {
            float bx = startX + i * 27f * d + 2f * d * (float) Math.sin(t * 1.1f + i);
            float by = (i % 2 == 0 ? 36f : 44f) * d + 3.5f * d * (float) Math.sin(t * 1.7f + i * 1.3f);
            strokePaint.setColor(0xB3FFFFFF);
            strokePaint.setStrokeWidth(1f * d);
            path.reset();
            path.moveTo(bx, by + ry + 2f * d);
            path.quadTo(bx + 4f * d * (float) Math.sin(t * 2f + i), (by + anchorY) / 2f, anchorX, anchorY - 9f * d);
            canvas.drawPath(path, strokePaint);

            int color = FESTIVE_COLORS[i % FESTIVE_COLORS.length];
            fillPaint.setColor(color);
            path.reset();
            path.moveTo(bx - 2.5f * d, by + ry + 2.5f * d);
            path.lineTo(bx, by + ry - 1f * d);
            path.lineTo(bx + 2.5f * d, by + ry + 2.5f * d);
            path.close();
            canvas.drawPath(path, fillPaint);
            rect.set(bx - rx, by - ry, bx + rx, by + ry);
            canvas.drawOval(rect, fillPaint);
            fillPaint.setColor(0x66FFFFFF);
            rect.set(bx - 6.5f * d, by - 9.5f * d, bx - 2.5f * d, by - 3f * d);
            canvas.drawOval(rect, fillPaint);
            canvas.drawText(yearDigits[i], bx, by + 5f * d, digitPaint);
        }
    }

    private void drawSnowman(Canvas canvas, float sx, float groundY, float t, float sinceLastPop) {
        float d = density;
        float r1 = 19f * d;
        float r2 = 13.5f * d;
        float r3 = 10f * d;
        float c1 = groundY - r1;
        float c2 = c1 - r1 - r2 + 7f * d;
        float c3 = c2 - r2 - r3 + 5f * d;

        fillPaint.setColor(0x33000000);
        rect.set(sx - 24f * d, groundY - 3f * d, sx + 24f * d, groundY + 3f * d);
        canvas.drawOval(rect, fillPaint);

        canvas.save();
        // A quick squash when the popper goes off.
        float squash = sinceLastPop >= 0f && sinceLastPop < 0.3f
                ? 0.06f * (float) Math.sin(sinceLastPop / 0.3f * Math.PI) : 0f;
        canvas.scale(1f + squash, 1f - squash, sx, groundY);

        // Waving arm (behind the body).
        double wave = Math.toRadians(-150 + 22 * Math.sin(t * 5f));
        drawStickArm(canvas, sx - r2 + 3f * d, c2 - 2f * d, wave, 17f * d);
        // Arm holding the party popper.
        double hold = Math.toRadians(-40);
        float handX = sx + r2 - 3f * d + (float) Math.cos(hold) * 14f * d;
        float handY = c2 - 2f * d + (float) Math.sin(hold) * 14f * d;
        drawStickArm(canvas, sx + r2 - 3f * d, c2 - 2f * d, hold, 14f * d);
        drawPopper(canvas, handX, handY, sinceLastPop);

        for (int i = 0; i < 3; i++) {
            float cy = i == 0 ? c1 : i == 1 ? c2 : c3;
            float r = i == 0 ? r1 : i == 1 ? r2 : r3;
            fillPaint.setColor(0xFFF7F9FF);
            canvas.drawCircle(sx, cy, r, fillPaint);
            fillPaint.setColor(0x1A3949AB);
            canvas.drawCircle(sx + r * 0.25f, cy + r * 0.2f, r * 0.8f, fillPaint);
        }
        fillPaint.setColor(0xFF263238);
        canvas.drawCircle(sx, c2 - 4f * d, 1.5f * d, fillPaint);
        canvas.drawCircle(sx, c2 + 2f * d, 1.5f * d, fillPaint);
        canvas.drawCircle(sx, c1 - 7f * d, 1.6f * d, fillPaint);

        // Face: blinking eyes, rosy cheeks, carrot nose and a coal smile.
        boolean blink = (t % 3.2f) < 0.12f;
        if (blink) {
            strokePaint.setColor(0xFF263238);
            strokePaint.setStrokeWidth(1.2f * d);
            canvas.drawLine(sx - 5f * d, c3 - 2f * d, sx - 2f * d, c3 - 2f * d, strokePaint);
            canvas.drawLine(sx + 2f * d, c3 - 2f * d, sx + 5f * d, c3 - 2f * d, strokePaint);
        } else {
            canvas.drawCircle(sx - 3.5f * d, c3 - 2f * d, 1.4f * d, fillPaint);
            canvas.drawCircle(sx + 3.5f * d, c3 - 2f * d, 1.4f * d, fillPaint);
        }
        fillPaint.setColor(0x66FF80AB);
        canvas.drawCircle(sx - 6.5f * d, c3 + 2f * d, 2f * d, fillPaint);
        canvas.drawCircle(sx + 6.5f * d, c3 + 2f * d, 2f * d, fillPaint);
        path.reset();
        path.moveTo(sx, c3 - 0.5f * d);
        path.lineTo(sx + 9f * d, c3 + 1.5f * d);
        path.lineTo(sx, c3 + 2.5f * d);
        path.close();
        fillPaint.setColor(0xFFFF8F00);
        canvas.drawPath(path, fillPaint);
        fillPaint.setColor(0xFF263238);
        for (int k = 0; k < 5; k++) {
            double a = Math.toRadians(35 + k * 27.5);
            canvas.drawCircle(sx + (float) Math.cos(a) * 5.5f * d, c3 + 1f * d + (float) Math.sin(a) * 5.5f * d,
                    0.8f * d, fillPaint);
        }

        // Scarf with a swinging tail.
        fillPaint.setColor(0xFFE53935);
        rect.set(sx - r3 - 1f * d, c3 + r3 - 4f * d, sx + r3 + 1f * d, c3 + r3 + 1.5f * d);
        canvas.drawRoundRect(rect, 3f * d, 3f * d, fillPaint);
        canvas.save();
        canvas.rotate(8f * (float) Math.sin(t * 3f), sx - 5f * d, c3 + r3);
        rect.set(sx - 8f * d, c3 + r3 - 1f * d, sx - 3f * d, c3 + r3 + 13f * d);
        canvas.drawRoundRect(rect, 2f * d, 2f * d, fillPaint);
        strokePaint.setColor(0xFFFFFFFF);
        strokePaint.setStrokeWidth(1.2f * d);
        canvas.drawLine(sx - 8f * d, c3 + r3 + 6f * d, sx - 3f * d, c3 + r3 + 6f * d, strokePaint);
        canvas.drawLine(sx - 8f * d, c3 + r3 + 9.5f * d, sx - 3f * d, c3 + r3 + 9.5f * d, strokePaint);
        canvas.restore();

        // Tilted party hat.
        float hatBase = c3 - r3 + 3f * d;
        canvas.save();
        canvas.rotate(12f + 4f * (float) Math.sin(t * 2.5f), sx, hatBase);
        path.reset();
        path.moveTo(sx - 7.5f * d, hatBase);
        path.lineTo(sx, hatBase - 18f * d);
        path.lineTo(sx + 7.5f * d, hatBase);
        path.close();
        fillPaint.setColor(0xFF7C4DFF);
        canvas.drawPath(path, fillPaint);
        fillPaint.setColor(0xFFFFD600);
        canvas.drawCircle(sx - 2f * d, hatBase - 4f * d, 1.3f * d, fillPaint);
        canvas.drawCircle(sx + 2.5f * d, hatBase - 8f * d, 1.3f * d, fillPaint);
        canvas.drawCircle(sx - 0.5f * d, hatBase - 12f * d, 1.1f * d, fillPaint);
        rect.set(sx - 8f * d, hatBase - 1.5f * d, sx + 8f * d, hatBase + 1f * d);
        canvas.drawRoundRect(rect, 1f * d, 1f * d, fillPaint);
        canvas.drawCircle(sx, hatBase - 18f * d, 2.6f * d, fillPaint);
        canvas.restore();
        canvas.restore();
    }

    private void drawStickArm(Canvas canvas, float sx, float sy, double angle, float length) {
        float d = density;
        float ex = sx + (float) Math.cos(angle) * length;
        float ey = sy + (float) Math.sin(angle) * length;
        strokePaint.setColor(0xFF6D4C41);
        strokePaint.setStrokeWidth(2f * d);
        canvas.drawLine(sx, sy, ex, ey, strokePaint);
        strokePaint.setStrokeWidth(1.4f * d);
        for (int side = -1; side <= 1; side += 2) {
            double f = angle + side * Math.toRadians(35);
            canvas.drawLine(ex, ey, ex + (float) Math.cos(f) * 4.5f * d, ey + (float) Math.sin(f) * 4.5f * d,
                    strokePaint);
        }
    }

    /** A striped cone aimed up and to the left; remembers its mouth for the confetti burst. */
    private void drawPopper(Canvas canvas, float handX, float handY, float sinceLastPop) {
        float d = density;
        double aim = Math.toRadians(-110);
        float dx = (float) Math.cos(aim);
        float dy = (float) Math.sin(aim);
        float px = -dy;
        float py = dx;
        float len = 13f * d;
        popperMouthX = handX + dx * len;
        popperMouthY = handY + dy * len;
        path.reset();
        path.moveTo(handX + px * 1.2f * d, handY + py * 1.2f * d);
        path.lineTo(popperMouthX + px * 4.5f * d, popperMouthY + py * 4.5f * d);
        path.lineTo(popperMouthX - px * 4.5f * d, popperMouthY - py * 4.5f * d);
        path.lineTo(handX - px * 1.2f * d, handY - py * 1.2f * d);
        path.close();
        fillPaint.setColor(0xFFFFD600);
        canvas.drawPath(path, fillPaint);
        strokePaint.setColor(0xFFFF5252);
        strokePaint.setStrokeWidth(1.5f * d);
        for (int k = 1; k <= 2; k++) {
            float f = k / 3f;
            float cx = handX + dx * len * f;
            float cy = handY + dy * len * f;
            float half = (1.2f + 3.3f * f) * d;
            canvas.drawLine(cx + px * half, cy + py * half, cx - px * half, cy - py * half, strokePaint);
        }
        if (sinceLastPop >= 0f && sinceLastPop < 0.35f) {
            float p = sinceLastPop / 0.35f;
            fillPaint.setColor(0xFFFFF59D);
            fillPaint.setAlpha((int) (200 * (1f - p)));
            canvas.drawCircle(popperMouthX, popperMouthY, (4f + 14f * p) * d, fillPaint);
        }
    }

    private void burstConfetti(float x, float y) {
        int spawned = 0;
        for (int i = 0; i < MAX_CONFETTI && spawned < 45; i++) {
            if (confettiLive[i]) {
                continue;
            }
            spawned++;
            double a = Math.toRadians(-110 + (random.nextFloat() * 2f - 1f) * 40f);
            float speed = (70f + random.nextFloat() * 110f) * density;
            confettiLive[i] = true;
            confettiX[i] = x;
            confettiY[i] = y;
            confettiVx[i] = (float) Math.cos(a) * speed;
            confettiVy[i] = (float) Math.sin(a) * speed;
            confettiRotation[i] = random.nextFloat() * 360f;
            confettiSpin[i] = (random.nextFloat() * 2f - 1f) * 600f;
            confettiAge[i] = 0f;
            confettiColor[i] = FESTIVE_COLORS[random.nextInt(FESTIVE_COLORS.length)];
        }
    }

    private void updateConfetti(float stepSec, int h) {
        float drag = (float) Math.exp(-2.2f * stepSec);
        for (int i = 0; i < MAX_CONFETTI; i++) {
            if (!confettiLive[i]) {
                continue;
            }
            confettiAge[i] += stepSec;
            confettiVx[i] *= drag;
            confettiVy[i] = confettiVy[i] * drag + 140f * density * stepSec;
            confettiX[i] += confettiVx[i] * stepSec;
            confettiY[i] += confettiVy[i] * stepSec;
            confettiRotation[i] += confettiSpin[i] * stepSec;
            if (confettiAge[i] > 2.6f || confettiY[i] > h) {
                confettiLive[i] = false;
            }
        }
    }

    private void drawConfetti(Canvas canvas) {
        float d = density;
        for (int i = 0; i < MAX_CONFETTI; i++) {
            if (!confettiLive[i]) {
                continue;
            }
            fillPaint.setColor(confettiColor[i]);
            fillPaint.setAlpha((int) (255 * Math.min(1f, (2.6f - confettiAge[i]) / 0.6f)));
            canvas.save();
            canvas.rotate(confettiRotation[i], confettiX[i], confettiY[i]);
            // Scaling one axis by the spin makes each piece look like it is flipping.
            float flip = Math.abs((float) Math.cos(Math.toRadians(confettiRotation[i] * 1.7f)));
            canvas.drawRect(confettiX[i] - 1.5f * d, confettiY[i] - 2.5f * d * flip,
                    confettiX[i] + 1.5f * d, confettiY[i] + 2.5f * d * flip, fillPaint);
            canvas.restore();
        }
    }

    /** Speech bubble that pops in after each confetti burst, with its tail pointing at the snowman. */
    private void drawBubble(Canvas canvas, float cx, float cy, float tailX, float tailY, float age) {
        float d = density;
        float in = Math.min(age / 0.25f, 1f);
        float t = in - 1f;
        float scale = 1f + 2.6f * t * t * t + 1.6f * t * t;
        float alpha = Math.min(1f, (BUBBLE_SEC - age) / 0.3f);
        float halfW = bubblePaint.measureText(bubbleText) / 2f + 9f * d;
        float halfH = 11f * d;

        canvas.save();
        canvas.scale(scale, scale, cx + halfW * 0.6f, cy + halfH);
        fillPaint.setColor(0xFFFFFFFF);
        fillPaint.setAlpha((int) (245 * alpha));
        path.reset();
        path.moveTo(cx + halfW - 16f * d, cy + halfH - 1f * d);
        path.lineTo(tailX, tailY);
        path.lineTo(cx + halfW - 6f * d, cy + halfH - 1f * d);
        path.close();
        canvas.drawPath(path, fillPaint);
        rect.set(cx - halfW, cy - halfH, cx + halfW, cy + halfH);
        canvas.drawRoundRect(rect, halfH, halfH, fillPaint);
        bubblePaint.setAlpha((int) (255 * alpha));
        canvas.drawText(bubbleText, cx, cy + 4f * d, bubblePaint);
        canvas.restore();
    }
}
