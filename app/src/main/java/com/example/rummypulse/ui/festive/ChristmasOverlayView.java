package com.example.rummypulse.ui.festive;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Random;

/**
 * Decorative Christmas layer drawn over a screen: falling snow plus a small cluster of trees
 * along the bottom edge. It never takes touches or accessibility focus, and it hides itself
 * outside {@link ChristmasSeason}. Snow stays still when system animations are turned off.
 */
public class ChristmasOverlayView extends View {

    private static final int FLAKE_COUNT = 70;
    private static final long MAX_FRAME_STEP_MS = 50;

    private static final int SPECK = 0;
    private static final int CLUMP = 1;
    private static final int DENDRITE = 2;
    private static final int PLATE = 3;
    private static final int FORKED_STAR = 4;
    private static final int BEADED_STAR = 5;
    // Cumulative share of each flake type, indexed by type: mostly specks and a varied mix of crystals.
    private static final float[] TYPE_CUMULATIVE_SHARE = {0.38f, 0.50f, 0.64f, 0.76f, 0.88f, 1.00f};

    private static final int[] TIER_COLORS = {0xFF1B5E20, 0xFF2E7D32, 0xFF388E3C};
    private static final int[] ORNAMENT_COLORS = {0xFFE53935, 0xFFFFD54F, 0xFF42A5F5, 0xFFEC407A};
    // {top, bottom, width} of each foliage tier as fractions of the tree height/width, bottom tier first.
    private static final float[][] TIERS = {
            {0.44f, 0.88f, 1.00f},
            {0.24f, 0.64f, 0.80f},
            {0.08f, 0.42f, 0.58f}
    };
    // {x offset, y} of each ornament as fractions of the tree width/height; all lie inside a tier.
    private static final float[][] ORNAMENTS = {
            {-0.22f, 0.78f}, {0.20f, 0.72f}, {-0.30f, 0.84f},
            {0.30f, 0.83f}, {-0.08f, 0.55f}, {0.12f, 0.38f}
    };

    private final Random random = new Random();
    private final float density;

    private final float[] flakeX = new float[FLAKE_COUNT];
    private final float[] flakeY = new float[FLAKE_COUNT];
    private final float[] flakeRadius = new float[FLAKE_COUNT];
    private final float[] flakeSpeed = new float[FLAKE_COUNT];
    private final float[] flakeSway = new float[FLAKE_COUNT];
    private final float[] flakePhase = new float[FLAKE_COUNT];
    private final int[] flakeAlpha = new int[FLAKE_COUNT];
    private final int[] flakeType = new int[FLAKE_COUNT];
    private final float[] flakeRotation = new float[FLAKE_COUNT];
    private final float[] flakeSpin = new float[FLAKE_COUNT];

    private final Paint snowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint crystalPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint foliagePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trunkPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ornamentPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint starPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint groundPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final Path flakePath = new Path();
    private final RectF rect = new RectF();

    private boolean animate;
    private boolean flakesReady;
    private long lastFrameMs;
    private float elapsedSec;

    public ChristmasOverlayView(Context context) {
        this(context, null);
    }

    public ChristmasOverlayView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        density = getResources().getDisplayMetrics().density;
        setClickable(false);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);

        snowPaint.setColor(0xFFFFFFFF);
        crystalPaint.setColor(0xFFFFFFFF);
        crystalPaint.setStyle(Paint.Style.STROKE);
        crystalPaint.setStrokeCap(Paint.Cap.ROUND);
        trunkPaint.setColor(0xFF6D4C41);
        trimPaint.setColor(0xD9FFFFFF);
        trimPaint.setStyle(Paint.Style.STROKE);
        trimPaint.setStrokeCap(Paint.Cap.ROUND);
        trimPaint.setStrokeWidth(2f * density);
        starPaint.setColor(0xFFFFD54F);
        groundPaint.setColor(0xE6F5F7FF);

        if (!isInEditMode() && !ChristmasSeason.isActiveNow()) {
            setVisibility(GONE);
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
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w <= 0 || h <= 0) {
            return;
        }
        for (int i = 0; i < FLAKE_COUNT; i++) {
            resetFlake(i, w, random.nextFloat() * h);
        }
        flakesReady = true;
    }

    private void resetFlake(int i, int width, float y) {
        flakeX[i] = random.nextFloat() * width;
        flakeY[i] = y;
        flakeType[i] = pickFlakeType(random.nextFloat());
        switch (flakeType[i]) {
            case SPECK:
                setFlakeLook(i, 0.8f, 1.4f, 16f, 18f, 90, 110);
                break;
            case CLUMP:
                setFlakeLook(i, 2.5f, 2f, 30f, 20f, 150, 70);
                break;
            case DENDRITE:
                setFlakeLook(i, 5.5f, 4.5f, 24f, 20f, 175, 65);
                break;
            case PLATE:
                setFlakeLook(i, 4f, 4f, 22f, 18f, 170, 70);
                break;
            default:
                setFlakeLook(i, 3.5f, 3.5f, 26f, 20f, 165, 75);
                break;
        }
        flakeSway[i] = (8f + random.nextFloat() * 16f) * density;
        flakePhase[i] = random.nextFloat() * (float) (Math.PI * 2);
        flakeRotation[i] = random.nextFloat() * 60f;
        flakeSpin[i] = (random.nextBoolean() ? 1f : -1f) * (10f + random.nextFloat() * 35f);
    }

    private static int pickFlakeType(float roll) {
        for (int type = 0; type < TYPE_CUMULATIVE_SHARE.length; type++) {
            if (roll < TYPE_CUMULATIVE_SHARE[type]) {
                return type;
            }
        }
        return SPECK;
    }

    private void setFlakeLook(int i, float minRadiusDp, float radiusRangeDp, float minSpeedDp,
            float speedRangeDp, int minAlpha, int alphaRange) {
        flakeRadius[i] = (minRadiusDp + random.nextFloat() * radiusRangeDp) * density;
        flakeSpeed[i] = (minSpeedDp + random.nextFloat() * speedRangeDp) * density;
        flakeAlpha[i] = minAlpha + random.nextInt(alphaRange);
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        int width = getWidth();
        int height = getHeight();
        if (!flakesReady || width <= 0 || height <= 0) {
            return;
        }

        float stepSec = 0f;
        if (animate) {
            long now = SystemClock.uptimeMillis();
            // A long gap (screen hidden or first frame) must not teleport the snow.
            stepSec = lastFrameMs == 0 ? 0f : Math.min(now - lastFrameMs, MAX_FRAME_STEP_MS) / 1000f;
            lastFrameMs = now;
            elapsedSec += stepSec;
        }

        drawTrees(canvas, width, height);
        drawSnow(canvas, width, height, stepSec);

        if (animate) {
            postInvalidateOnAnimation();
        }
    }

    private void drawSnow(Canvas canvas, int width, int height, float stepSec) {
        for (int i = 0; i < FLAKE_COUNT; i++) {
            flakeY[i] += flakeSpeed[i] * stepSec;
            if (flakeY[i] - flakeRadius[i] > height) {
                resetFlake(i, width, 0f);
                flakeY[i] = -flakeRadius[i];
            }
            float x = flakeX[i] + (float) Math.sin(elapsedSec * 1.2f + flakePhase[i]) * flakeSway[i];
            if (flakeType[i] == SPECK) {
                // A faint halo around a brighter core gives the speck a soft, out-of-focus edge.
                snowPaint.setAlpha(flakeAlpha[i] / 6);
                canvas.drawCircle(x, flakeY[i], flakeRadius[i] * 1.6f, snowPaint);
                snowPaint.setAlpha(flakeAlpha[i]);
                canvas.drawCircle(x, flakeY[i], flakeRadius[i], snowPaint);
                continue;
            }
            flakeRotation[i] += flakeSpin[i] * stepSec;
            canvas.save();
            canvas.translate(x, flakeY[i]);
            canvas.rotate(flakeRotation[i]);
            float radius = flakeRadius[i];
            crystalPaint.setAlpha(flakeAlpha[i]);
            crystalPaint.setStrokeWidth(Math.max(radius * 0.13f, 0.9f * density));
            switch (flakeType[i]) {
                case CLUMP:
                    drawClump(canvas, radius, flakeAlpha[i]);
                    break;
                case DENDRITE:
                    drawDendrite(canvas, radius);
                    break;
                case PLATE:
                    drawPlate(canvas, radius, flakeAlpha[i]);
                    break;
                case FORKED_STAR:
                    drawForkedStar(canvas, radius);
                    break;
                default:
                    drawBeadedStar(canvas, radius, flakeAlpha[i]);
                    break;
            }
            canvas.restore();
        }
    }

    /** Wet, fluffy snow: a few overlapping soft blobs. */
    private void drawClump(Canvas canvas, float radius, int alpha) {
        snowPaint.setAlpha(alpha / 2);
        canvas.drawCircle(-radius * 0.35f, radius * 0.15f, radius * 0.6f, snowPaint);
        canvas.drawCircle(radius * 0.35f, radius * 0.2f, radius * 0.55f, snowPaint);
        canvas.drawCircle(0f, -radius * 0.3f, radius * 0.6f, snowPaint);
        snowPaint.setAlpha(alpha);
        canvas.drawCircle(0f, 0f, radius * 0.45f, snowPaint);
    }

    /** Classic fern-like crystal with two pairs of side branches on each arm. */
    private void drawDendrite(Canvas canvas, float radius) {
        float branchAt = radius * 0.5f;
        float branchLength = radius * 0.32f;
        float tipBranchAt = radius * 0.78f;
        float tipBranchLength = radius * 0.18f;
        // Side branches point outward at 45 degrees from each arm.
        float diagonal = 0.7071f;
        for (int arm = 0; arm < 6; arm++) {
            canvas.drawLine(0f, 0f, 0f, -radius, crystalPaint);
            canvas.drawLine(0f, -branchAt, branchLength * diagonal, -branchAt - branchLength * diagonal, crystalPaint);
            canvas.drawLine(0f, -branchAt, -branchLength * diagonal, -branchAt - branchLength * diagonal, crystalPaint);
            canvas.drawLine(0f, -tipBranchAt, tipBranchLength * diagonal,
                    -tipBranchAt - tipBranchLength * diagonal, crystalPaint);
            canvas.drawLine(0f, -tipBranchAt, -tipBranchLength * diagonal,
                    -tipBranchAt - tipBranchLength * diagonal, crystalPaint);
            canvas.rotate(60f);
        }
    }

    /** Hexagonal plate: a hexagon ring with spokes through it and a solid centre. */
    private void drawPlate(Canvas canvas, float radius, int alpha) {
        float ring = radius * 0.55f;
        flakePath.reset();
        for (int corner = 0; corner < 6; corner++) {
            double angle = Math.PI / 3 * corner - Math.PI / 2;
            float px = (float) (Math.cos(angle) * ring);
            float py = (float) (Math.sin(angle) * ring);
            if (corner == 0) {
                flakePath.moveTo(px, py);
            } else {
                flakePath.lineTo(px, py);
            }
        }
        flakePath.close();
        canvas.drawPath(flakePath, crystalPaint);
        for (int arm = 0; arm < 6; arm++) {
            canvas.drawLine(0f, 0f, 0f, -radius, crystalPaint);
            canvas.rotate(60f);
        }
        snowPaint.setAlpha(alpha);
        canvas.drawCircle(0f, 0f, radius * 0.18f, snowPaint);
    }

    /** Simple six-pointed star whose arms split into a V at the tip. */
    private void drawForkedStar(Canvas canvas, float radius) {
        float forkAt = radius * 0.72f;
        float forkSpread = radius * 0.22f;
        for (int arm = 0; arm < 6; arm++) {
            canvas.drawLine(0f, 0f, 0f, -forkAt, crystalPaint);
            canvas.drawLine(0f, -forkAt, forkSpread, -radius, crystalPaint);
            canvas.drawLine(0f, -forkAt, -forkSpread, -radius, crystalPaint);
            canvas.rotate(60f);
        }
    }

    /** Six-pointed star with a cross bar on each arm and a bead at every tip. */
    private void drawBeadedStar(Canvas canvas, float radius, int alpha) {
        float barAt = radius * 0.45f;
        float barHalf = radius * 0.17f;
        float beadAt = radius * 0.82f;
        snowPaint.setAlpha(alpha);
        for (int arm = 0; arm < 6; arm++) {
            canvas.drawLine(0f, 0f, 0f, -beadAt, crystalPaint);
            canvas.drawLine(-barHalf, -barAt, barHalf, -barAt, crystalPaint);
            canvas.drawCircle(0f, -beadAt, radius * 0.15f, snowPaint);
            canvas.rotate(60f);
        }
    }

    private void drawTrees(Canvas canvas, int width, int height) {
        float centerX = width / 2f;
        float groundY = height - getPaddingBottom() - 4f * density;

        rect.set(centerX - 92f * density, groundY - 10f * density,
                centerX + 92f * density, groundY + 14f * density);
        canvas.drawOval(rect, groundPaint);

        float baseY = groundY + 2f * density;
        drawTree(canvas, centerX - 46f * density, baseY, 54f * density, 1);
        drawTree(canvas, centerX + 46f * density, baseY, 46f * density, 2);
        drawTree(canvas, centerX, baseY, 74f * density, 0);
    }

    private void drawTree(Canvas canvas, float centerX, float baseY, float treeHeight, int treeIndex) {
        float treeWidth = treeHeight * 0.72f;
        float top = baseY - treeHeight;

        float trunkHalf = treeWidth * 0.08f;
        rect.set(centerX - trunkHalf, baseY - treeHeight * 0.14f, centerX + trunkHalf, baseY);
        canvas.drawRect(rect, trunkPaint);

        for (int i = 0; i < TIERS.length; i++) {
            float tierTop = top + treeHeight * TIERS[i][0];
            float tierBottom = top + treeHeight * TIERS[i][1];
            float half = treeWidth * TIERS[i][2] / 2f;
            path.reset();
            path.moveTo(centerX, tierTop);
            path.lineTo(centerX + half, tierBottom);
            path.lineTo(centerX - half, tierBottom);
            path.close();
            foliagePaint.setColor(TIER_COLORS[i]);
            canvas.drawPath(path, foliagePaint);
            canvas.drawLine(centerX - half * 0.8f, tierBottom, centerX + half * 0.8f, tierBottom, trimPaint);
        }

        float ornamentRadius = Math.max(treeHeight * 0.035f, 1.5f * density);
        for (int i = 0; i < ORNAMENTS.length; i++) {
            ornamentPaint.setColor(ORNAMENT_COLORS[(i + treeIndex) % ORNAMENT_COLORS.length]);
            float twinkle = 0.5f + 0.5f * (float) Math.sin(elapsedSec * 3f + i * 1.7f + treeIndex);
            ornamentPaint.setAlpha(animate ? (int) (150 + 105 * twinkle) : 255);
            canvas.drawCircle(centerX + treeWidth * ORNAMENTS[i][0], top + treeHeight * ORNAMENTS[i][1],
                    ornamentRadius, ornamentPaint);
        }

        drawStar(canvas, centerX, top + treeHeight * 0.06f, treeHeight * 0.075f);
    }

    private void drawStar(Canvas canvas, float cx, float cy, float outerRadius) {
        float innerRadius = outerRadius * 0.45f;
        path.reset();
        for (int i = 0; i < 10; i++) {
            float radius = i % 2 == 0 ? outerRadius : innerRadius;
            double angle = -Math.PI / 2 + i * Math.PI / 5;
            float x = cx + (float) (Math.cos(angle) * radius);
            float y = cy + (float) (Math.sin(angle) * radius);
            if (i == 0) {
                path.moveTo(x, y);
            } else {
                path.lineTo(x, y);
            }
        }
        path.close();
        canvas.drawPath(path, starPaint);
    }
}
