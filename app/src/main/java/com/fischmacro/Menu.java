package com.fischmacro;

import android.animation.ValueAnimator;
import android.content.SharedPreferences;
import android.graphics.PixelFormat;
import android.graphics.drawable.*;
import android.os.SystemClock;
import android.view.*;
import android.widget.*;

/** The floating menu: buttons, rod list and the small bubble it shrinks into. */
final class Menu {
    // The order rods are listed in. Normal comes first; the numbers are Reel.RODS positions.
    private static final int[] ORDER = {1, 0, 2, 3, 4, 5, 6};
    private final MacroService service;
    private final WindowManager windows;
    private final SharedPreferences saved;
    private final FrameLayout root;
    private final LinearLayout panel;
    private final ImageView bubble;
    private final TextView status, start, rod, force, record;
    private final GradientDrawable startShape, forceShape, cap;
    private final ValueAnimator pulse = ValueAnimator.ofArgb(Ui.RED, 0xFF6E1216);
    private ScrollView list;
    private long recordingSince;
    private final Runnable clock = new Runnable() {
        @Override public void run() {
            long seconds = (SystemClock.uptimeMillis() - recordingSince) / 1000;
            record.setText(String.format(java.util.Locale.ROOT, "■  %d:%02d", seconds / 60, seconds % 60));
            record.postDelayed(this, 500);
        }
    };

    Menu(MacroService service, WindowManager windows, SharedPreferences saved, int chosen, boolean forceOn) {
        this.service = service;
        this.windows = windows;
        this.saved = saved;
        root = new FrameLayout(service);
        root.setPadding(dp(6), dp(6), dp(6), dp(6));
        root.setClipToPadding(false);
        panel = new LinearLayout(service);
        panel.setPadding(dp(6), dp(6), dp(6), dp(6));
        panel.setBackground(Ui.panel(service));
        panel.setClipChildren(false);
        panel.setBaselineAligned(false); // keeps the padded Record button level with the rest

        LinearLayout grip = new LinearLayout(service);
        grip.setOrientation(LinearLayout.VERTICAL);
        grip.setGravity(Gravity.CENTER);
        TextView title = text("⠿ FISCH", 13, Ui.CYAN);
        status = text("Ready", 10, 0xFFB8CBE0);
        grip.addView(title);
        grip.addView(status);
        panel.addView(grip, new LinearLayout.LayoutParams(dp(76), dp(48)));

        startShape = Ui.round(service, Ui.GREEN, 16);
        start = Ui.chip(service, "▶  Start", startShape, service::toggle);
        add(start, 96);
        rod = Ui.chip(service, "", Ui.round(service, Ui.CHIP, 16), this::toggleList);
        add(rod, 128);
        forceShape = Ui.round(service, forceOn ? Ui.GOLD : Ui.CHIP, 16);
        force = Ui.chip(service, forceOn ? "⚡ Force on" : "⚡ Force off", forceShape, service::toggleForce);
        add(force, 108);
        force.setVisibility(View.GONE);
        setRod(chosen);

        // Record: a dark button with a red top.
        cap = Ui.round(service, Ui.RED, 16);
        LayerDrawable top = new LayerDrawable(new Drawable[]{cap, Ui.round(service, 0xFF232A36, 12)});
        top.setLayerInset(1, 0, dp(13), 0, 0);
        record = Ui.chip(service, "●  Record", top, service::record);
        record.setPadding(0, dp(11), 0, 0);
        add(record, 112);
        pulse.setDuration(700);
        pulse.setRepeatCount(ValueAnimator.INFINITE);
        pulse.setRepeatMode(ValueAnimator.REVERSE);
        pulse.addUpdateListener(a -> cap.setColor((int) a.getAnimatedValue()));

        add(Ui.chip(service, "—", Ui.round(service, Ui.CHIP, 16), () -> minimise(true)), 40);
        TextView[] close = new TextView[1];
        close[0] = Ui.chip(service, "✕", Ui.round(service, Ui.CHIP, 16), () -> {
            if (close[0].getText().equals("Off?")) {
                service.disableSelf();
                return;
            }
            close[0].setText("Off?"); // a second tap turns the macro off
            close[0].postDelayed(() -> close[0].setText("✕"), 2500);
        });
        add(close[0], 40);

        bubble = new ImageView(service);
        bubble.setImageResource(R.drawable.fish);
        bubble.setBackground(Ui.panel(service));
        bubble.setPadding(dp(8), dp(8), dp(8), dp(8));
        bubble.setVisibility(View.GONE);
        root.addView(panel, new FrameLayout.LayoutParams(-2, -2));
        root.addView(bubble, new FrameLayout.LayoutParams(dp(48), dp(48)));

        windows.addView(root, place(-2, -2, saved.getInt("mx", 0), saved.getInt("my", 150)));
        drag(grip, null);
        drag(bubble, () -> minimise(false));
        Ui.popIn(panel, 0);
        for (int i = 1; i < panel.getChildCount(); i++)
            if (panel.getChildAt(i).getVisibility() == View.VISIBLE) Ui.popIn(panel.getChildAt(i), 60 + i * 45);
    }

    private int dp(float value) {
        return Ui.dp(service, value);
    }

    private TextView text(String value, int size, int colour) {
        TextView view = new TextView(service);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(colour);
        view.setGravity(Gravity.CENTER);
        view.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        view.setSingleLine();
        return view;
    }

    private void add(View view, int width) {
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(dp(width), dp(48));
        size.leftMargin = dp(6);
        panel.addView(view, size);
    }

    private static WindowManager.LayoutParams place(int width, int height, int x, int y) {
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(width, height,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.LEFT;
        p.x = x;
        p.y = y;
        return p;
    }

    // Drag to move the menu. A touch that barely moves counts as a tap.
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private void drag(View handle, Runnable tap) {
        float[] first = new float[4];
        handle.setOnTouchListener((v, e) -> {
            WindowManager.LayoutParams p = (WindowManager.LayoutParams) root.getLayoutParams();
            float dx = e.getRawX() - first[0], dy = e.getRawY() - first[1];
            if (e.getAction() == MotionEvent.ACTION_DOWN) {
                first[0] = e.getRawX();
                first[1] = e.getRawY();
                first[2] = p.x;
                first[3] = p.y;
                closeList();
            } else if (e.getAction() == MotionEvent.ACTION_MOVE) {
                p.x = Math.round(first[2] + dx);
                p.y = Math.round(first[3] + dy);
                windows.updateViewLayout(root, p);
            } else if (e.getAction() == MotionEvent.ACTION_UP) {
                saved.edit().putInt("mx", p.x).putInt("my", p.y).apply();
                if (tap != null && Math.hypot(dx, dy) < dp(8)) tap.run();
            }
            return true;
        });
    }

    private void minimise(boolean small) {
        closeList();
        View from = small ? panel : bubble, to = small ? bubble : panel;
        Ui.popOut(from, () -> {
            from.setVisibility(View.GONE);
            Ui.popIn(to, 0);
        });
    }

    void setStatus(String value) {
        if (status.getText().toString().equals(value)) return;
        status.setText(value);
        status.setAlpha(.2f);
        status.animate().alpha(1).setDuration(250).start();
    }

    void setRunning(boolean on) {
        closeList();
        start.setText(on ? "■  Stop" : "▶  Start");
        Ui.fade(startShape, on ? Ui.GREEN : Ui.RED, on ? Ui.RED : Ui.GREEN);
        setStatus(on ? "Running" : "Ready");
        root.setKeepScreenOn(on);
    }

    void setRod(int chosen) {
        rod.setText(Reel.RODS[chosen] + "  ▾");
        if (chosen != 3) force.setVisibility(View.GONE); // Force is only for Black Fairy
        else if (force.getVisibility() != View.VISIBLE) Ui.popIn(force, 0);
    }

    void setForce(boolean on) {
        force.setText(on ? "⚡ Force on" : "⚡ Force off");
        Ui.fade(forceShape, on ? Ui.CHIP : Ui.GOLD, on ? Ui.GOLD : Ui.CHIP);
    }

    void setRecording(boolean on) {
        record.removeCallbacks(clock);
        if (on) {
            recordingSince = SystemClock.uptimeMillis();
            clock.run();
            pulse.start();
        } else {
            pulse.cancel();
            cap.setColor(Ui.RED);
            record.setText("●  Record");
        }
    }

    private void toggleList() {
        if (list != null) {
            closeList();
            return;
        }
        LinearLayout items = new LinearLayout(service);
        items.setOrientation(LinearLayout.VERTICAL);
        items.setPadding(dp(6), dp(3), dp(6), dp(3));
        int current = saved.getInt("rod", 1);
        for (int i = 0; i < ORDER.length; i++) {
            int choice = ORDER[i];
            TextView row = Ui.chip(service, (choice == current ? "✓  " : "") + Reel.RODS[choice],
                    Ui.round(service, choice == current ? 0xFF1B7F93 : Ui.CHIP, 12), () -> {
                        service.chooseRod(choice);
                        closeList();
                    });
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, dp(42));
            size.setMargins(0, dp(3), 0, dp(3));
            items.addView(row, size);
            row.setAlpha(0);
            row.setTranslationX(-dp(24));
            row.animate().alpha(1).translationX(0).setStartDelay(i * 40L).setDuration(220).start();
        }
        list = new ScrollView(service);
        list.setBackground(Ui.panel(service));
        list.setScrollbarFadingEnabled(false);
        list.setClipToOutline(true);
        list.addView(items);
        int[] at = new int[2];
        rod.getLocationOnScreen(at);
        WindowManager.LayoutParams p = place(Math.max(rod.getWidth(), dp(150)), dp(150),
                at[0], at[1] + rod.getHeight() + dp(8));
        p.flags |= WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH;
        windows.addView(list, p);
        list.setPivotY(0);
        list.setScaleY(.3f);
        list.setAlpha(0);
        list.animate().scaleY(1).alpha(1).setDuration(220)
                .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
    }

    private void closeList() {
        if (list == null) return;
        View old = list;
        list = null;
        Ui.popOut(old, () -> {
            if (old.isAttachedToWindow()) windows.removeView(old);
        });
    }
}
