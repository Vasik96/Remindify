package com.vasik96.remindify.ui;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.res.ColorStateList;
import android.view.View;
import android.view.animation.OvershootInterpolator;

import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;

/**
 * Small select / deselect animation for chips: the background color cross-fades
 * between its unchecked and checked color and the chip gives a short springy pulse.
 */
public final class ChipAnimator {

    private static final long COLOR_DURATION = 180;
    private static final long PULSE_DURATION = 260;
    private static final int[] STATE_CHECKED = {android.R.attr.state_enabled, android.R.attr.state_checked};
    private static final int[] STATE_UNCHECKED = {android.R.attr.state_enabled};

    private ChipAnimator() {
    }

    /** Animates every chip in the group whenever it gets checked or unchecked. */
    public static void attach(ChipGroup group) {
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child instanceof Chip) attach((Chip) child);
        }
    }

    public static void attach(Chip chip) {
        final ColorStateList original = chip.getChipBackgroundColor();
        if (original == null) return;

        chip.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (!chip.isAttachedToWindow() || !chip.isLaidOut()) return;

            int from = original.getColorForState(isChecked ? STATE_UNCHECKED : STATE_CHECKED, original.getDefaultColor());
            int to = original.getColorForState(isChecked ? STATE_CHECKED : STATE_UNCHECKED, original.getDefaultColor());

            ValueAnimator color = ValueAnimator.ofObject(new ArgbEvaluator(), from, to);
            color.setDuration(COLOR_DURATION);
            color.addUpdateListener(a -> chip.setChipBackgroundColor(ColorStateList.valueOf((int) a.getAnimatedValue())));
            color.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(android.animation.Animator animation) {
                    chip.setChipBackgroundColor(original);   // back to the state list
                }

                @Override
                public void onAnimationCancel(android.animation.Animator animation) {
                    chip.setChipBackgroundColor(original);
                }
            });
            color.start();

            float start = isChecked ? 0.92f : 0.96f;
            chip.animate().cancel();
            chip.setScaleX(start);
            chip.setScaleY(start);
            chip.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(PULSE_DURATION)
                    .setInterpolator(new OvershootInterpolator(3f))
                    .start();
        });
    }

    /** Fades + scales a view in or out instead of popping it. */
    public static void animateVisibility(View view, boolean visible) {
        boolean shown = view.getVisibility() == View.VISIBLE;
        if (visible == shown) return;
        view.animate().cancel();
        if (visible) {
            view.setAlpha(0f);
            view.setScaleX(0.85f);
            view.setScaleY(0.85f);
            view.setVisibility(View.VISIBLE);
            view.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(PULSE_DURATION)
                    .setInterpolator(new OvershootInterpolator(2f)).start();
        } else {
            view.animate().alpha(0f).scaleX(0.85f).scaleY(0.85f).setDuration(150)
                    .withEndAction(() -> {
                        view.setVisibility(View.GONE);
                        view.setAlpha(1f);
                        view.setScaleX(1f);
                        view.setScaleY(1f);
                    }).start();
        }
    }
}
