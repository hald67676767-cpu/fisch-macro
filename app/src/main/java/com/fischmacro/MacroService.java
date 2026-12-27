package com.fischmacro;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.view.accessibility.AccessibilityEvent;
import android.widget.*;

public class MacroService extends AccessibilityService {
    private WindowManager windows;
    private View target;

    @Override protected void onServiceConnected() {
        windows = getSystemService(WindowManager.class);
        GradientDrawable ring = new GradientDrawable();
        ring.setShape(GradientDrawable.OVAL);
        ring.setColor(0x55FF0000);
        ring.setStroke(4, 0xFFFF0000);
        target = new View(this);
        target.setBackground(ring);
        add(target, 100, 300);
        drag(target, target);

        LinearLayout menu = new LinearLayout(this);
        menu.setBackgroundColor(0xCC000000);
        TextView handle = new TextView(this);
        handle.setText("  MOVE  ");
        handle.setTextColor(0xFFFFFFFF);
        menu.addView(handle);
        button(menu, "Tap", () -> press(50));
        button(menu, "Hold 2s", () -> press(2000));
        button(menu, "Off", this::disableSelf);
        add(menu, WindowManager.LayoutParams.WRAP_CONTENT, 0);
        drag(handle, menu);
    }

    private void button(LinearLayout menu, String label, Runnable action) {
        Button button = new Button(this);
        button.setText(label);
        button.setOnClickListener(v -> action.run());
        menu.addView(button);
    }

    private void add(View view, int size, int position) {
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(size, size,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.LEFT;
        p.x = p.y = position;
        windows.addView(view, p);
    }

    private void drag(View handle, View window) {
        float[] last = new float[2];
        handle.setOnTouchListener((v, e) -> {
            WindowManager.LayoutParams p = (WindowManager.LayoutParams) window.getLayoutParams();
            if (e.getAction() == MotionEvent.ACTION_MOVE) {
                p.x += Math.round(e.getRawX() - last[0]);
                p.y += Math.round(e.getRawY() - last[1]);
                windows.updateViewLayout(window, p);
            }
            last[0] = e.getRawX();
            last[1] = e.getRawY();
            return true;
        });
    }

    // Lets the simulated touch pass through the red circle to the game.
    private void passThrough(boolean on) {
        WindowManager.LayoutParams p = (WindowManager.LayoutParams) target.getLayoutParams();
        if (on) p.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        else p.flags &= ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        windows.updateViewLayout(target, p);
    }

    private void press(int millis) {
        passThrough(true);
        target.postDelayed(() -> {
            int[] at = new int[2];
            target.getLocationOnScreen(at);
            Path path = new Path();
            path.moveTo(at[0] + target.getWidth() / 2f, at[1] + target.getHeight() / 2f);
            GestureDescription gesture = new GestureDescription.Builder()
                    .addStroke(new GestureDescription.StrokeDescription(path, 0, millis)).build();
            boolean accepted = dispatchGesture(gesture, new GestureResultCallback() {
                @Override public void onCompleted(GestureDescription g) { done("Touch sent"); }
                @Override public void onCancelled(GestureDescription g) { done("Touch cancelled"); }
            }, null);
            if (!accepted) done("Touch refused");
        }, 500);
    }

    private void done(String message) {
        passThrough(false);
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {}
    @Override public void onInterrupt() {}
}
