package com.fischmacro;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.hardware.display.DisplayManager;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Handler;
import android.os.Looper;
import android.view.*;
import android.view.accessibility.AccessibilityEvent;
import android.widget.*;
import java.nio.ByteBuffer;

public class MacroService extends AccessibilityService {
    static MacroService instance;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Path touch = new Path();
    private WindowManager windows;
    private SharedPreferences saved;
    private View target, leftDot, rightDot;
    private Button start;
    private MediaProjection projection;
    private ImageReader reader;
    private GestureDescription.StrokeDescription stroke;
    private boolean running, hold, busy;
    private int left, right, row;
    private float lastError, speed;
    private long lastTime;

    @Override protected void onServiceConnected() {
        instance = this;
        windows = getSystemService(WindowManager.class);
        saved = getSharedPreferences("positions", MODE_PRIVATE);
        target = dot("touch", 100, 0x55FF0000, 300, 600);
        leftDot = dot("left", 50, 0xAA00FF00, 500, 900);
        rightDot = dot("right", 50, 0xAAFFFF00, 1200, 900);

        LinearLayout menu = new LinearLayout(this);
        menu.setBackgroundColor(0xCC000000);
        TextView handle = new TextView(this);
        handle.setText("  MOVE  ");
        handle.setTextColor(0xFFFFFFFF);
        menu.addView(handle);
        start = button(menu, "Start", () -> {
            if (running) run(false);
            else if (projection != null) run(true);
            else startActivity(new Intent(this, CaptureActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        });
        button(menu, "Off", this::disableSelf);
        add(menu, WindowManager.LayoutParams.WRAP_CONTENT, 0, 200);
        drag(handle, menu);
    }

    private View dot(String name, int size, int color, int x, int y) {
        GradientDrawable ring = new GradientDrawable();
        ring.setShape(GradientDrawable.OVAL);
        ring.setColor(color);
        ring.setStroke(3, 0xFFFFFFFF);
        View view = new View(this);
        view.setBackground(ring);
        view.setTag(name);
        add(view, size, saved.getInt(name + "x", x), saved.getInt(name + "y", y));
        drag(view, view);
        return view;
    }

    private Button button(LinearLayout menu, String label, Runnable action) {
        Button button = new Button(this);
        button.setText(label);
        button.setOnClickListener(v -> action.run());
        menu.addView(button);
        return button;
    }

    private void add(View view, int size, int x, int y) {
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(size, size,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.LEFT;
        p.x = x;
        p.y = y;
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
                if (window.getTag() != null)
                    saved.edit().putInt(window.getTag() + "x", p.x).putInt(window.getTag() + "y", p.y).apply();
            }
            last[0] = e.getRawX();
            last[1] = e.getRawY();
            return true;
        });
    }

    private int[] centre(View view) {
        int[] at = new int[2];
        view.getLocationOnScreen(at);
        at[0] += view.getWidth() / 2;
        at[1] += view.getHeight() / 2;
        return at;
    }

    private void run(boolean on) {
        if (on) {
            int[] a = centre(leftDot), b = centre(rightDot), t = centre(target);
            left = a[0];
            right = b[0];
            row = (a[1] + b[1]) / 2;
            touch.reset();
            touch.moveTo(t[0], t[1]);
        }
        running = on;
        hold = false;
        start.setText(on ? "Stop" : "Start");
        for (View view : new View[] {target, leftDot, rightDot}) view.setVisibility(on ? View.INVISIBLE : View.VISIBLE);
        pump();
    }

    void capture(int result, Intent data) {
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel("capture", "Screen capture", NotificationManager.IMPORTANCE_LOW));
        startForeground(1, new Notification.Builder(this, "capture").setContentTitle("Fisch Macro")
                .setSmallIcon(android.R.drawable.ic_menu_view).build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        projection = getSystemService(MediaProjectionManager.class).getMediaProjection(result, data);
        projection.registerCallback(new MediaProjection.Callback() {
            @Override public void onStop() {
                projection = null;
                reader.close();
                run(false);
            }
        }, main);
        android.graphics.Rect screen = windows.getMaximumWindowMetrics().getBounds();
        reader = ImageReader.newInstance(screen.width(), screen.height(), PixelFormat.RGBA_8888, 2);
        reader.setOnImageAvailableListener(this::frame, main);
        projection.createVirtualDisplay("fisch", screen.width(), screen.height(),
                getResources().getDisplayMetrics().densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.getSurface(), null, null);
        // Wait for the permission screen to close before reading.
        main.postDelayed(() -> run(true), 1000);
    }

    private void frame(ImageReader source) {
        try (Image image = source.acquireLatestImage()) {
            if (image == null || !running) return;
            Image.Plane plane = image.getPlanes()[0];
            ByteBuffer pixels = plane.getBuffer();
            int[] found = null;
            if (left >= 0 && right <= image.getWidth() && row < image.getHeight())
                found = Reel.find((x, y) -> {
                    int i = y * plane.getRowStride() + x * plane.getPixelStride();
                    return (pixels.get(i) & 255) << 16 | (pixels.get(i + 1) & 255) << 8 | (pixels.get(i + 2) & 255);
                }, left, right, row);
            long now = image.getTimestamp();
            if (found == null) {
                if (now - lastTime > 250_000_000) hold = false; // ignore brief flickers
            } else {
                // Holding moves the bar right. Aim slightly ahead so it doesn't overshoot.
                int width = right - left;
                float error = found[0] - found[1];
                float seconds = Math.max((now - lastTime) / 1e9f, .001f);
                speed = seconds > .2f ? 0 : (speed + (error - lastError) / seconds) / 2;
                float ahead = error + .15f * speed;
                // Near an edge: rest the bar against that wall. Elsewhere: only switch
                // once the fish is clearly off centre, so it holds instead of spamming.
                if (found[0] < left + width * .2f) hold = false;
                else if (found[0] > right - width * .2f) hold = true;
                else if (Math.abs(ahead) > width * .1f) hold = ahead > 0;
                lastError = error;
                lastTime = now;
            }
            pump();
        }
    }

    // Keeps one finger down in short chained pieces for as long as "hold" is true.
    private void pump() {
        if (busy || (!hold && stroke == null)) return;
        GestureDescription.StrokeDescription next = stroke == null
                ? new GestureDescription.StrokeDescription(touch, 0, 30, hold)
                : stroke.continueStroke(touch, 0, 30, hold);
        stroke = hold ? next : null;
        busy = dispatchGesture(new GestureDescription.Builder().addStroke(next).build(), new GestureResultCallback() {
            @Override public void onCompleted(GestureDescription g) { busy = false; pump(); }
            @Override public void onCancelled(GestureDescription g) { busy = false; stroke = null; }
        }, null);
        if (!busy) stroke = null;
    }

    @Override public void onDestroy() {
        instance = null;
        if (projection != null) projection.stop();
        super.onDestroy();
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {}
    @Override public void onInterrupt() {}
}
