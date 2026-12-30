package com.example.rummypulse.ui.festive;

import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.example.rummypulse.R;

import java.util.Calendar;
import java.util.Locale;
import java.util.Random;

/**
 * Decorative New Year layer drawn over a screen: fireworks bursting in the app palette plus a
 * "Happy New Year" banner along the bottom edge. It never takes touches or accessibility focus,
 * and it hides itself outside {@link NewYearSeason}. Before 1 January the banner first shows the
 * outgoing year and then rolls it over to the new one. With system animations turned off only the
 * banner is drawn, showing the new year.
 */
public class NewYearOverlayView extends View {

    private static final long MAX_FRAME_STEP_MS = 50;
    private static final int MAX_SHELLS = 4;
    private static final int MAX_SPARKS = 700;
    private static final int SPARKS_PER_BURST = 52;
    private static final float GRAVITY_DP = 70f;
    private static final float DRAG_PER_SEC = 1.1f;
    private static final float BANNER_INTRO_SEC = 0.8f;
    // Before 1 January the outgoing year is shown first, then hands over to the new one.
    private static final float OLD_YEAR_HOLD_SEC = 2.2f;
    private static final float YEAR_HANDOVER_SEC = 1.4f;
    private static final int OLD_YEAR_COLOR = 0xFFB9BCCB;
    // Width of the gold line and diamond on each side of the greeting.
    private static final float FLOURISH_DP = 22f;
    private static final float SHIMMER_PERIOD_SEC = 3.6f;
    private static final float SHIMMER_SWEEP_SEC = 1.1f;
    private static final float COMET_LAP_SEC = 5.5f;
    private static final int COMET_TAIL = 14;
    private static final int EMBER_COUNT = 14;
    private static final float EMBER_RISE_SEC = 2.6f;
    private static final float BANNER_POP_PERIOD_SEC = 9f;

    // Gold, mint, coral, violet-light and white from the app palette.
    private static final int[] PALETTE = {0xFFFFD600, 0xFF00E676, 0xFFFF1744, 0xFFB47EFF, 0xFFFFFFFF};
    // {x, y} of the banner sparkles as fractions of the banner's width/height, measured from its centre.
    private static final float[][] SPARKLES = {
            {-0.62f, -0.55f}, {0.60f, -0.62f}, {-0.70f, 0.30f},
            {0.68f, 0.40f}, {-0.30f, -0.95f}, {0.32f, -0.90f}
    };

    private final Random random = new Random();
    private final float density;

    private final float[] shellX = new float[MAX_SHELLS];
    private final float[] shellStartY = new float[MAX_SHELLS];
    private final float[] shellTargetY = new float[MAX_SHELLS];
    private final float[] shellAge = new float[MAX_SHELLS];
    private final float[] shellFlightSec = new float[MAX_SHELLS];
    private final boolean[] shellLive = new boolean[MAX_SHELLS];

    private final float[] sparkX = new float[MAX_SPARKS];
    private final float[] sparkY = new float[MAX_SPARKS];
    private final float[] sparkVx = new float[MAX_SPARKS];
    private final float[] sparkVy = new float[MAX_SPARKS];
    private final float[] sparkAge = new float[MAX_SPARKS];
    private final float[] sparkLife = new float[MAX_SPARKS];
    private final int[] sparkColor = new int[MAX_SPARKS];
    private final boolean[] sparkLive = new boolean[MAX_SPARKS];

    private final float[] flashX = new float[MAX_SHELLS];
    private final float[] flashY = new float[MAX_SHELLS];
    private final float[] flashAge = new float[MAX_SHELLS];
    private final int[] flashColor = new int[MAX_SHELLS];

    private final Paint trailPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sparkPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bannerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bannerStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint greetingPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint yearPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint twinklePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint haloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hairlinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint flourishPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shimmerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix shaderMatrix = new Matrix();
    private final RectF shaderRect = new RectF();
    private final Paint cometPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint emberPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path borderPath = new Path();
    private final PathMeasure borderMeasure = new PathMeasure();
    private final float[] cometPos = new float[2];
    private float nextBannerPopSec = -1f;
    @Nullable
    private SweepGradient borderShader;
    @Nullable
    private LinearGradient goldShader;
    private final Path path = new Path();
    private final RectF rect = new RectF();

    private final String greeting;
    private final String year;
    @Nullable
    private final String outgoingYear;
    // The full-screen opening plays once per app run, on whichever festive screen opens first.
    private static boolean heroShownThisRun;
    @Nullable
    private YearRolloverHero hero;
    private float heroStartSec;
    // Screens that set showOpening="false" never play the full-screen opening.
    private final boolean showOpening;
    // Screens that set showBanner="false" keep the fireworks but not the "Happy New Year" banner.
    private final boolean showBanner;
    private float bannerStartSec;

    private boolean animate;
    private boolean handoverCelebrated;
    private long lastFrameMs;
    private float elapsedSec;
    private float nextLaunchSec = 0.3f;

    public NewYearOverlayView(Context context) {
        this(context, null);
    }

    public NewYearOverlayView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        density = getResources().getDisplayMetrics().density;
        setClickable(false);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);

        TypedArray attributes = context.obtainStyledAttributes(attrs, R.styleable.NewYearOverlayView);
        showOpening = attributes.getBoolean(R.styleable.NewYearOverlayView_showOpening, true);
        showBanner = attributes.getBoolean(R.styleable.NewYearOverlayView_showBanner, true);
        attributes.recycle();

        greeting = context.getString(R.string.new_year_banner_greeting).toUpperCase(Locale.getDefault());
        Calendar today = Calendar.getInstance();
        int celebrated = NewYearSeason.celebratedYear(today);
        year = String.format(Locale.getDefault(), "%d", celebrated);
        outgoingYear = today.get(Calendar.YEAR) < celebrated
                ? String.format(Locale.getDefault(), "%d", celebrated - 1)
                : null;

        trailPaint.setStyle(Paint.Style.STROKE);
        trailPaint.setStrokeCap(Paint.Cap.ROUND);
        sparkPaint.setStyle(Paint.Style.STROKE);
        sparkPaint.setStrokeCap(Paint.Cap.ROUND);

        bannerStrokePaint.setStyle(Paint.Style.STROKE);
        bannerStrokePaint.setStrokeWidth(1.8f * density);
        haloPaint.setStyle(Paint.Style.STROKE);
        haloPaint.setStrokeWidth(4f * density);
        haloPaint.setColor(0xFF8C52FF);
        hairlinePaint.setStyle(Paint.Style.STROKE);
        hairlinePaint.setStrokeWidth(1f * density);
        hairlinePaint.setColor(0xFFFFFFFF);
        flourishPaint.setStrokeWidth(1.2f * density);
        flourishPaint.setColor(0xFFFFD600);

        greetingPaint.setColor(0xFFCDB3FF);
        greetingPaint.setTextAlign(Paint.Align.CENTER);
        greetingPaint.setTypeface(Typeface.DEFAULT_BOLD);
        greetingPaint.setTextSize(11f * getResources().getDisplayMetrics().scaledDensity);
        greetingPaint.setLetterSpacing(0.26f);

        yearPaint.setColor(0xFFFFD600);
        yearPaint.setTextAlign(Paint.Align.CENTER);
        yearPaint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        yearPaint.setTextSize(34f * getResources().getDisplayMetrics().scaledDensity);
        yearPaint.setLetterSpacing(0.1f);
        shimmerPaint.setTextAlign(Paint.Align.CENTER);
        shimmerPaint.setTypeface(yearPaint.getTypeface());
        shimmerPaint.setTextSize(yearPaint.getTextSize());
        shimmerPaint.setLetterSpacing(yearPaint.getLetterSpacing());

        twinklePaint.setColor(0xFFFFFFFF);

        if (!isInEditMode() && !NewYearSeason.isActiveNow()) {
            setVisibility(GONE);
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        animate = isInEditMode() || Settings.Global.getFloat(getContext().getContentResolver(),
                Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f;
        lastFrameMs = 0;
        if (!animate || isInEditMode() || getVisibility() != VISIBLE) {
            return;
        }
        if (showOpening && !heroShownThisRun) {
            heroShownThisRun = true;
            startHero();
        }
    }

    /** Starts the full-screen opening now; the banner steps aside until it ends and then slides back in. */
    private void startHero() {
        hero = new YearRolloverHero(density, getResources().getDisplayMetrics().scaledDensity,
                outgoingYear, year, getContext().getString(R.string.new_year_farewell), greeting);
        heroStartSec = elapsedSec;
        bannerStartSec = heroStartSec + hero.endSec() - 0.35f;
        nextLaunchSec = heroStartSec + hero.finaleSec() + 0.9f;
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        int width = getWidth();
        int height = getHeight();
        if (width <= 0 || height <= 0) {
            return;
        }

        float stepSec = 0f;
        if (animate) {
            long now = SystemClock.uptimeMillis();
            // A long gap (screen hidden or first frame) must not jump the fireworks forward.
            stepSec = lastFrameMs == 0 ? 0f : Math.min(now - lastFrameMs, MAX_FRAME_STEP_MS) / 1000f;
            lastFrameMs = now;
            elapsedSec += stepSec;
            float heroSec = elapsedSec - heroStartSec;
            YearRolloverHero activeHero = hero != null && heroSec < hero.endSec() ? hero : null;
            if (activeHero != null) {
                activeHero.prepare(width, height);
                activeHero.drawBackdrop(canvas, heroSec);
                if (activeHero.takeFinale(heroSec)) {
                    finaleBursts(activeHero.centerX(), activeHero.centerY());
                }
            }
            scheduleLaunches(width, height);
            drawShells(canvas, stepSec);
            drawFlashes(canvas, stepSec);
            drawSparks(canvas, stepSec);
            if (activeHero != null) {
                activeHero.drawForeground(canvas, heroSec);
            }
        }

        if (showBanner && elapsedSec >= bannerStartSec) {
            drawBanner(canvas, width, height);
        }

        if (animate) {
            postInvalidateOnAnimation();
        }
    }

    private void scheduleLaunches(int width, int height) {
        if (elapsedSec < nextLaunchSec) {
            return;
        }
        launchShell(width, height);
        // Every so often a second shell goes up alongside the first.
        if (random.nextFloat() < 0.3f) {
            launchShell(width, height);
        }
        nextLaunchSec = elapsedSec + 0.8f + random.nextFloat() * 1.0f;
    }

    private void launchShell(int width, int height) {
        for (int i = 0; i < MAX_SHELLS; i++) {
            if (shellLive[i]) {
                continue;
            }
            shellLive[i] = true;
            shellX[i] = width * (0.15f + random.nextFloat() * 0.7f);
            shellStartY[i] = height;
            shellTargetY[i] = height * (0.12f + random.nextFloat() * 0.33f);
            shellAge[i] = 0f;
            shellFlightSec[i] = 1.0f + random.nextFloat() * 0.4f;
            return;
        }
    }

    private void drawShells(Canvas canvas, float stepSec) {
        for (int i = 0; i < MAX_SHELLS; i++) {
            if (!shellLive[i]) {
                continue;
            }
            shellAge[i] += stepSec;
            float progress = Math.min(shellAge[i] / shellFlightSec[i], 1f);
            float y = shellPositionY(i, progress);
            if (progress >= 1f) {
                shellLive[i] = false;
                burst(i, shellX[i], y);
                continue;
            }
            float tailY = shellPositionY(i, Math.max(progress - 0.08f, 0f));
            trailPaint.setStrokeWidth(2f * density);
            trailPaint.setColor(0x80FFE9A8);
            canvas.drawLine(shellX[i], tailY, shellX[i], y, trailPaint);
            sparkPaint.setStrokeWidth(3f * density);
            sparkPaint.setColor(0xFFFFF4D6);
            canvas.drawPoint(shellX[i], y, sparkPaint);
        }
    }

    /** Eases the shell upward so it slows as it reaches its burst height. */
    private float shellPositionY(int i, float progress) {
        float eased = 1f - (1f - progress) * (1f - progress);
        return shellStartY[i] + (shellTargetY[i] - shellStartY[i]) * eased;
    }

    private void burst(int shell, float x, float y) {
        int primary = PALETTE[random.nextInt(PALETTE.length)];
        int secondary = random.nextFloat() < 0.5f ? PALETTE[random.nextInt(PALETTE.length)] : primary;
        float speed = (95f + random.nextFloat() * 45f) * density;
        int placed = 0;
        for (int i = 0; i < MAX_SPARKS && placed < SPARKS_PER_BURST; i++) {
            if (sparkLive[i]) {
                continue;
            }
            double angle = (Math.PI * 2 * placed) / SPARKS_PER_BURST + random.nextFloat() * 0.12f;
            float sparkSpeed = speed * (0.75f + random.nextFloat() * 0.3f);
            sparkLive[i] = true;
            sparkX[i] = x;
            sparkY[i] = y;
            sparkVx[i] = (float) Math.cos(angle) * sparkSpeed;
            sparkVy[i] = (float) Math.sin(angle) * sparkSpeed;
            sparkAge[i] = 0f;
            sparkLife[i] = 1.4f + random.nextFloat() * 0.7f;
            sparkColor[i] = placed % 2 == 0 ? primary : secondary;
            placed++;
        }
        flashX[shell] = x;
        flashY[shell] = y;
        flashAge[shell] = 0f;
        flashColor[shell] = primary;
    }

    private void drawFlashes(Canvas canvas, float stepSec) {
        for (int i = 0; i < MAX_SHELLS; i++) {
            if (flashColor[i] == 0) {
                continue;
            }
            flashAge[i] += stepSec;
            float fade = 1f - flashAge[i] / 0.35f;
            if (fade <= 0f) {
                flashColor[i] = 0;
                continue;
            }
            glowPaint.setColor(flashColor[i]);
            glowPaint.setAlpha((int) (70 * fade));
            canvas.drawCircle(flashX[i], flashY[i], (18f + 30f * (1f - fade)) * density, glowPaint);
        }
    }

    private void drawSparks(Canvas canvas, float stepSec) {
        float drag = Math.max(0f, 1f - DRAG_PER_SEC * stepSec);
        float gravity = GRAVITY_DP * density * stepSec;
        sparkPaint.setStrokeWidth(2.2f * density);
        for (int i = 0; i < MAX_SPARKS; i++) {
            if (!sparkLive[i]) {
                continue;
            }
            sparkAge[i] += stepSec;
            float life = 1f - sparkAge[i] / sparkLife[i];
            if (life <= 0f) {
                sparkLive[i] = false;
                continue;
            }
            sparkVx[i] *= drag;
            sparkVy[i] = sparkVy[i] * drag + gravity;
            sparkX[i] += sparkVx[i] * stepSec;
            sparkY[i] += sparkVy[i] * stepSec;

            // Sparks crackle (flicker) as they burn out.
            float flicker = life < 0.35f && random.nextFloat() < 0.35f ? 0.3f : 1f;
            int alpha = (int) (230 * life * flicker);
            sparkPaint.setColor(sparkColor[i]);
            sparkPaint.setAlpha(alpha);
            canvas.drawLine(sparkX[i] - sparkVx[i] * 0.05f, sparkY[i] - sparkVy[i] * 0.05f,
                    sparkX[i], sparkY[i], sparkPaint);
        }
    }

    private void drawBanner(Canvas canvas, int width, int height) {
        float intro = animate ? Math.min((elapsedSec - bannerStartSec) / BANNER_INTRO_SEC, 1f) : 1f;
        // Ease-out-back so the banner settles with a slight overshoot.
        float overshoot = 1.6f;
        float t = intro - 1f;
        float scale = 1f + (overshoot + 1f) * t * t * t + overshoot * t * t;

        float flourish = FLOURISH_DP * density;
        float textWidth = Math.max(greetingPaint.measureText(greeting) + 2f * flourish,
                yearPaint.measureText(year));
        float bannerWidth = textWidth + 52f * density;
        float bannerHeight = 82f * density;
        float centerX = width / 2f;
        float bottom = height - getPaddingBottom() - 14f * density;
        // A slow float so the banner never sits completely still.
        float bob = animate ? 2.5f * density * (float) Math.sin(elapsedSec * 1.3f) : 0f;
        float centerY = bottom - bannerHeight / 2f - 2.5f * density;
        float greetingBaseline = centerY - 15f * density;
        float yearBaseline = centerY + 25f * density;

        rect.set(centerX - bannerWidth / 2f, centerY - bannerHeight / 2f,
                centerX + bannerWidth / 2f, centerY + bannerHeight / 2f);
        prepareBannerShaders(yearBaseline);

        canvas.save();
        canvas.translate(0f, bob);
        canvas.scale(scale, scale, centerX, centerY);
        int bannerAlpha = (int) (255 * intro);
        float glow = animate ? 0.5f + 0.5f * (float) Math.sin(elapsedSec * 2.4f) : 0.6f;
        float corner = 22f * density;

        // Soft violet halo, built from layered outlines so it works without blur support.
        for (int i = 3; i >= 1; i--) {
            float spread = i * 4f * density;
            haloPaint.setAlpha((int) ((10 + 8 * glow) * (4 - i) * intro));
            canvas.drawRoundRect(rect.left - spread, rect.top - spread, rect.right + spread,
                    rect.bottom + spread, corner + spread, corner + spread, haloPaint);
        }

        bannerPaint.setAlpha(bannerAlpha);
        canvas.drawRoundRect(rect, corner, corner, bannerPaint);
        sheenPaint.setAlpha(bannerAlpha);
        canvas.drawRoundRect(rect.left, rect.top, rect.right, centerY, corner, corner, sheenPaint);

        shaderMatrix.setRotate(animate ? elapsedSec * 45f : 0f, centerX, centerY);
        SweepGradient border = borderShader;
        if (border != null) {
            border.setLocalMatrix(shaderMatrix);
        }
        bannerStrokePaint.setAlpha(bannerAlpha);
        canvas.drawRoundRect(rect, corner, corner, bannerStrokePaint);
        float inset = 3.5f * density;
        hairlinePaint.setAlpha((int) (0x22 * intro));
        canvas.drawRoundRect(rect.left + inset, rect.top + inset, rect.right - inset, rect.bottom - inset,
                corner - inset, corner - inset, hairlinePaint);

        greetingPaint.setAlpha(bannerAlpha);
        canvas.drawText(greeting, centerX, greetingBaseline, greetingPaint);
        drawFlourishes(canvas, centerX, greetingBaseline, flourish, bannerAlpha);
        if (animate) {
            drawEmbers(canvas, centerX, yearBaseline, bannerAlpha);
        }
        // A gentle breathing pulse on the year.
        float breath = animate ? 1f + 0.035f * (float) Math.sin(elapsedSec * 2.1f) : 1f;
        canvas.save();
        canvas.scale(breath, breath, centerX, yearBaseline - 12f * density);
        drawYears(canvas, centerX, yearBaseline, bannerAlpha, glow);
        canvas.restore();
        if (animate) {
            drawComets(canvas, bannerAlpha);
        }

        for (int i = 0; i < SPARKLES.length; i++) {
            float twinkle = animate ? 0.5f + 0.5f * (float) Math.sin(elapsedSec * 3.2f + i * 1.9f) : 0.7f;
            twinklePaint.setColor(i % 2 == 0 ? 0xFFFFD600 : 0xFFFFFFFF);
            twinklePaint.setAlpha((int) (bannerAlpha * (0.35f + 0.65f * twinkle)));
            drawSparkle(canvas,
                    centerX + SPARKLES[i][0] * bannerWidth,
                    centerY + SPARKLES[i][1] * bannerHeight,
                    (3f + 3f * twinkle) * density);
        }
        canvas.restore();

        if (animate && intro >= 1f) {
            if (nextBannerPopSec < 0f) {
                nextBannerPopSec = elapsedSec + 2f;
            } else if (elapsedSec >= nextBannerPopSec) {
                nextBannerPopSec = elapsedSec + BANNER_POP_PERIOD_SEC;
                // Two small fireworks pop just above the banner's top corners.
                burst(1, rect.left + 18f * density, rect.top - 70f * density);
                burst(3, rect.right - 18f * density, rect.top - 90f * density);
            }
        }
    }

    /** Gold embers that drift up from behind the year and fade before reaching the greeting. */
    private void drawEmbers(Canvas canvas, float centerX, float yearBaseline, int bannerAlpha) {
        float spread = yearPaint.measureText(year) * 0.6f;
        float rise = 46f * density;
        for (int k = 0; k < EMBER_COUNT; k++) {
            float speed = 0.75f + 0.5f * ((k * 7) % EMBER_COUNT) / (float) EMBER_COUNT;
            float phase = (elapsedSec * speed / EMBER_RISE_SEC + k / (float) EMBER_COUNT) % 1f;
            float lane = ((k * 5) % EMBER_COUNT) / (float) (EMBER_COUNT - 1) * 2f - 1f;
            float x = centerX + lane * spread
                    + 4f * density * (float) Math.sin(elapsedSec * 2f + k * 1.3f);
            float y = yearBaseline + 2f * density - phase * rise;
            float fade = (float) Math.sin(Math.PI * phase);
            emberPaint.setColor(k % 3 == 0 ? 0xFFFFF6C2 : 0xFFFFB300);
            emberPaint.setAlpha((int) (bannerAlpha * 0.75f * fade));
            canvas.drawCircle(x, y, (0.9f + 0.9f * fade) * density, emberPaint);
        }
    }

    /** Two bright comets with fading tails that race around the banner border. */
    private void drawComets(Canvas canvas, int bannerAlpha) {
        float length = borderMeasure.getLength();
        if (length <= 0f) {
            return;
        }
        float head = (elapsedSec / COMET_LAP_SEC % 1f) * length;
        float spacing = 4f * density;
        for (int c = 0; c < 2; c++) {
            float start = head + c * length / 2f;
            for (int i = COMET_TAIL - 1; i >= 0; i--) {
                float d = start - i * spacing;
                d = ((d % length) + length) % length;
                if (!borderMeasure.getPosTan(d, cometPos, null)) {
                    continue;
                }
                float fade = 1f - i / (float) COMET_TAIL;
                cometPaint.setColor(i == 0 ? 0xFFFFFFFF : (c == 0 ? 0xFFFFD600 : 0xFF00E676));
                cometPaint.setAlpha((int) (bannerAlpha * fade * fade));
                canvas.drawCircle(cometPos[0], cometPos[1], (0.8f + 2f * fade) * density, cometPaint);
            }
        }
    }

    /** Builds the banner's gradients for its current position; they only change when the view resizes. */
    private void prepareBannerShaders(float yearBaseline) {
        if (borderShader != null && shaderRect.equals(rect)) {
            return;
        }
        shaderRect.set(rect);
        float cx = rect.centerX();
        float cy = rect.centerY();
        float corner = 22f * density;
        borderPath.reset();
        borderPath.addRoundRect(rect, corner, corner, Path.Direction.CW);
        borderMeasure.setPath(borderPath, true);
        borderShader = new SweepGradient(cx, cy,
                new int[]{0xFFFFD600, 0xFF8C52FF, 0xFF00E676, 0xFF8C52FF, 0xFFFFD600}, null);
        bannerStrokePaint.setShader(borderShader);
        bannerPaint.setShader(new LinearGradient(0f, rect.top, 0f, rect.bottom,
                0xFC271644, 0xFC0B0A14, Shader.TileMode.CLAMP));
        sheenPaint.setShader(new LinearGradient(0f, rect.top, 0f, cy,
                0x1FFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
        float capHeight = 25f * density;
        goldShader = new LinearGradient(0f, yearBaseline - capHeight, 0f, yearBaseline,
                new int[]{0xFFFFF6C2, 0xFFFFD600, 0xFFFF9F00}, new float[]{0f, 0.5f, 1f},
                Shader.TileMode.CLAMP);
        float band = 34f * density;
        shimmerPaint.setShader(new LinearGradient(-band, 0f, band, 0f,
                new int[]{0x00FFFFFF, 0xCCFFFFFF, 0x00FFFFFF}, null, Shader.TileMode.CLAMP));
    }

    /** Thin gold lines with a small diamond on each side of the greeting. */
    private void drawFlourishes(Canvas canvas, float centerX, float baseline, float flourish, int alpha) {
        float half = greetingPaint.measureText(greeting) / 2f;
        float y = baseline - 4f * density;
        float gap = 6f * density;
        float stretch = animate ? 0.75f + 0.25f * (float) Math.sin(elapsedSec * 2.4f) : 1f;
        float line = (flourish - 6f * density) * stretch;
        flourishPaint.setAlpha((int) (alpha * 0.85f));
        canvas.drawLine(centerX - half - gap - line, y, centerX - half - gap, y, flourishPaint);
        canvas.drawLine(centerX + half + gap, y, centerX + half + gap + line, y, flourishPaint);
        twinklePaint.setColor(0xFFFFD600);
        twinklePaint.setAlpha(alpha);
        float spin = animate ? elapsedSec * 120f : 0f;
        float radius = (2.2f + 0.8f * stretch) * density;
        float leftX = centerX - half - gap - line - 3f * density;
        float rightX = centerX + half + gap + line + 3f * density;
        canvas.save();
        canvas.rotate(spin, leftX, y);
        drawDiamond(canvas, leftX, y, radius);
        canvas.restore();
        canvas.save();
        canvas.rotate(-spin, rightX, y);
        drawDiamond(canvas, rightX, y, radius);
        canvas.restore();
    }

    private void drawDiamond(Canvas canvas, float cx, float cy, float radius) {
        path.reset();
        path.moveTo(cx, cy - radius);
        path.lineTo(cx + radius, cy);
        path.lineTo(cx, cy + radius);
        path.lineTo(cx - radius, cy);
        path.close();
        canvas.drawPath(path, twinklePaint);
    }

    /**
     * Draws the year line. Before 1 January the old year (silver) drifts up and fades out while
     * the new year (gold) rises in with a slight overshoot, and fireworks mark the handover.
     */
    private void drawYears(Canvas canvas, float centerX, float baselineY, int bannerAlpha, float glow) {
        float handover = 1f;
        // When the full-screen opening has already rolled the year over, the banner just shows the new year.
        if (outgoingYear != null && animate && hero == null) {
            float sinceIntro = elapsedSec - BANNER_INTRO_SEC - OLD_YEAR_HOLD_SEC;
            handover = Math.max(0f, Math.min(sinceIntro / YEAR_HANDOVER_SEC, 1f));
        }
        float lift = 18f * density;
        canvas.save();
        // Keep both years inside the year line while they roll; afterwards the glow must not be clipped.
        if (outgoingYear != null && handover < 1f) {
            canvas.clipRect(rect.left, baselineY - 30f * density, rect.right, rect.bottom);
        }

        if (outgoingYear != null && handover < 1f) {
            float out = handover * handover;
            canvas.save();
            float oldScale = 1f - 0.3f * out;
            canvas.scale(oldScale, oldScale, centerX, baselineY - 10f * density - lift * out);
            yearPaint.setShader(null);
            yearPaint.setColor(OLD_YEAR_COLOR);
            yearPaint.setAlpha((int) (bannerAlpha * (1f - out)));
            yearPaint.clearShadowLayer();
            canvas.drawText(outgoingYear, centerX, baselineY - lift * out, yearPaint);
            canvas.restore();
        }

        if (handover <= 0f) {
            canvas.restore();
            return;
        }
        if (outgoingYear != null && handover >= 1f && !handoverCelebrated && animate) {
            handoverCelebrated = true;
            celebrateHandover(centerX, baselineY);
        }
        // Ease-out-back so the new year settles with a small bounce.
        float t = handover - 1f;
        float eased = 1f + 2.7f * t * t * t + 1.7f * t * t;
        canvas.save();
        float newScale = 0.6f + 0.4f * eased;
        canvas.scale(newScale, newScale, centerX, baselineY - 10f * density);
        yearPaint.setColor(0xFFFFD600);
        yearPaint.setShader(null);
        yearPaint.setAlpha((int) (bannerAlpha * Math.min(handover * 1.6f, 1f)));
        yearPaint.setShadowLayer((6f + 8f * glow + 10f * (1f - handover)) * density, 0f, 0f, 0xB3FFC400);
        float yearY = baselineY + lift * (1f - eased);
        // Glow pass with a solid colour; a shader combined with a shadow layer renders a visible box.
        canvas.drawText(year, centerX, yearY, yearPaint);
        yearPaint.clearShadowLayer();
        yearPaint.setShader(goldShader);
        canvas.drawText(year, centerX, yearY, yearPaint);
        yearPaint.setShader(null);

        // A light sweep glints across the gold every few seconds.
        float sweep = animate && handover >= 1f ? (elapsedSec % SHIMMER_PERIOD_SEC) / SHIMMER_SWEEP_SEC : 2f;
        Shader shimmer = shimmerPaint.getShader();
        if (sweep < 1f && shimmer != null) {
            float half = yearPaint.measureText(year) / 2f + 40f * density;
            shaderMatrix.setRotate(20f);
            shaderMatrix.postTranslate(centerX - half + 2f * half * sweep, 0f);
            shimmer.setLocalMatrix(shaderMatrix);
            shimmerPaint.setAlpha(bannerAlpha);
            canvas.drawText(year, centerX, yearY, shimmerPaint);
        }
        canvas.restore();
        canvas.restore();
    }

    /** A ring of simultaneous bursts around the new year as it lands. */
    private void finaleBursts(float centerX, float centerY) {
        float spreadX = getWidth() * 0.34f;
        float spreadY = 150f * density;
        burst(0, centerX - spreadX, centerY - spreadY);
        burst(1, centerX + spreadX, centerY - spreadY * 1.2f);
        burst(2, centerX, centerY - spreadY * 1.7f);
        burst(3, centerX - spreadX * 0.8f, centerY + spreadY);
        burst(0, centerX + spreadX * 0.85f, centerY + spreadY * 0.9f);
    }

    /** A pair of bursts just above the banner as the new year arrives. */
    private void celebrateHandover(float centerX, float baselineY) {
        float y = baselineY - 120f * density;
        burst(0, centerX - 70f * density, y);
        burst(1, centerX + 70f * density, y - 30f * density);
    }
    private void drawSparkle(Canvas canvas, float cx, float cy, float radius) {
        float waist = radius * 0.22f;
        path.reset();
        path.moveTo(cx, cy - radius);
        path.lineTo(cx + waist, cy - waist);
        path.lineTo(cx + radius, cy);
        path.lineTo(cx + waist, cy + waist);
        path.lineTo(cx, cy + radius);
        path.lineTo(cx - waist, cy + waist);
        path.lineTo(cx - radius, cy);
        path.lineTo(cx - waist, cy - waist);
        path.close();
        canvas.drawPath(path, twinklePaint);
    }
}
