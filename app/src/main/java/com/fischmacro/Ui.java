package com.fischmacro;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.*;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.OvershootInterpolator;
import android.widget.TextView;

/** Colours, shapes and animations shared by the menu and the setup screen. */
final class Ui {
    static final int NAVY = 0xF20B1B2E, TEAL = 0xF2123B55, CHIP = 0xFF1C4666, LINE = 0x8053D6E8,
            CYAN = 0xFF53D6E8, GREEN = 0xFF1FA971, RED = 0xFFE5484D, GOLD = 0xFFC8901B;

    static int dp(Context context, float value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    static GradientDrawable round(Context context, int color, float radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(context, radius));
        return shape;
    }

    static GradientDrawable panel(Context context) {
        GradientDrawable shape = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{NAVY, TEAL});
        shape.setCornerRadius(dp(context, 22));
        shape.setStroke(dp(context, 1), LINE);
        return shape;
    }

    static RippleDrawable ripple(Drawable body) {
        return new RippleDrawable(ColorStateList.valueOf(0x55FFFFFF), body, null);
    }

    static TextView chip(Context context, String text, Drawable body, Runnable action) {
        TextView chip = new TextView(context);
        chip.setText(text);
        chip.setTextColor(0xFFFFFFFF);
        chip.setTextSize(13);
        chip.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        chip.setGravity(android.view.Gravity.CENTER);
        chip.setBackground(ripple(body));
        press(chip);
        chip.setOnClickListener(v -> action.run());
        return chip;
    }

    // Buttons dip when touched and spring back.
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    static void press(View view) {
        view.setOnTouchListener((v, e) -> {
            int action = e.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) v.animate().scaleX(.92f).scaleY(.92f).setDuration(80).start();
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL)
                v.animate().scaleX(1).scaleY(1).setInterpolator(new OvershootInterpolator(4)).setDuration(220).start();
            return false;
        });
    }

    static void popIn(View view, long delay) {
        view.setVisibility(View.VISIBLE);
        view.setAlpha(0);
        view.setScaleX(.8f);
        view.setScaleY(.8f);
        view.animate().alpha(1).scaleX(1).scaleY(1).setStartDelay(delay).setDuration(280)
                .setInterpolator(new OvershootInterpolator(1.6f)).withEndAction(null).start();
    }

    static void popOut(View view, Runnable after) {
        view.animate().alpha(0).scaleX(.8f).scaleY(.8f).setStartDelay(0).setDuration(150)
                .setInterpolator(null).withEndAction(after).start();
    }

    static void fade(GradientDrawable shape, int from, int to) {
        ValueAnimator colour = ValueAnimator.ofArgb(from, to);
        colour.addUpdateListener(a -> shape.setColor((int) a.getAnimatedValue()));
        colour.setDuration(300).start();
    }
}
