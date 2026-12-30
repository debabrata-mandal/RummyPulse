package com.example.rummypulse.ui.festive;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.content.Context;
import android.provider.Settings;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;

import androidx.annotation.Nullable;

import com.example.rummypulse.R;

/**
 * Wraps a card so that, during the festive season, it shows a {@link FestiveCartoonView} of the
 * same size instead. Tapping the cartoon flips the card over to reveal what it wraps for
 * {@link #REVEAL_MS}, then it flips back; touching the revealed card restarts that countdown so
 * it never flips away under the user's finger. The wrapped card keeps its place in the layout
 * while hidden, so nothing around it moves. Outside the season the card is left alone.
 */
public class FestiveFlipCard extends FrameLayout {

    private static final long REVEAL_MS = 5_000L;
    private static final long HALF_FLIP_MS = 260L;

    private final FestiveCartoonView cartoon;
    private final boolean festive;
    private final Runnable flipBackRunnable = () -> flipTo(true);

    private boolean showingCartoon;
    private boolean flipping;

    public FestiveFlipCard(Context context) {
        this(context, null);
    }

    public FestiveFlipCard(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        cartoon = new FestiveCartoonView(context);
        // The cartoon hides itself outside the festive season.
        festive = cartoon.getVisibility() != GONE;
        cartoon.setVisibility(GONE);
        cartoon.setElevation(6f * getResources().getDisplayMetrics().density);
        cartoon.setContentDescription(context.getString(R.string.festive_flip_show_card));
        cartoon.setOnClickListener(v -> flipTo(false));
        addView(cartoon, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        setCameraDistance(8000f * getResources().getDisplayMetrics().density);
        // Let the card's elevation shadow spill past this wrapper, as it did before being wrapped.
        setClipChildren(false);
    }

    @Override
    protected void onFinishInflate() {
        super.onFinishInflate();
        // The wrapped card is only added by inflation, so the cartoon can only take over now.
        showingCartoon = festive && !isInEditMode();
        applyFace();
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        if (!showingCartoon && festive && event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            scheduleFlipBack();
        }
        return super.dispatchTouchEvent(event);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (!showingCartoon && festive && !isInEditMode()) {
            scheduleFlipBack();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(flipBackRunnable);
        animate().setListener(null).cancel();
        flipping = false;
        setRotationY(0f);
        super.onDetachedFromWindow();
    }

    private void scheduleFlipBack() {
        removeCallbacks(flipBackRunnable);
        postDelayed(flipBackRunnable, REVEAL_MS);
    }

    private void flipTo(boolean toCartoon) {
        if (flipping || showingCartoon == toCartoon) {
            return;
        }
        if (toCartoon) {
            removeCallbacks(flipBackRunnable);
        } else {
            scheduleFlipBack();
        }
        if (!animationsEnabled()) {
            showingCartoon = toCartoon;
            applyFace();
            return;
        }
        flipping = true;
        animate().rotationY(90f).setDuration(HALF_FLIP_MS).setInterpolator(new AccelerateInterpolator())
                .setListener(new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(Animator animation) {
                        showingCartoon = toCartoon;
                        applyFace();
                        setRotationY(-90f);
                        animate().rotationY(0f).setDuration(HALF_FLIP_MS)
                                .setInterpolator(new DecelerateInterpolator())
                                .setListener(new AnimatorListenerAdapter() {
                                    @Override
                                    public void onAnimationEnd(Animator animation) {
                                        flipping = false;
                                    }
                                });
                    }
                });
    }

    private boolean animationsEnabled() {
        return Settings.Global.getFloat(getContext().getContentResolver(),
                Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f;
    }

    private void applyFace() {
        cartoon.setVisibility(showingCartoon ? VISIBLE : GONE);
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child != cartoon) {
                // INVISIBLE, not GONE, so the card still sets the height the cartoon fills.
                child.setVisibility(showingCartoon ? INVISIBLE : VISIBLE);
            }
        }
    }
}