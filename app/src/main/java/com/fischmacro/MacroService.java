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
import android.os.SystemClock;
import android.view.*;
import android.view.accessibility.AccessibilityEvent;
import android.widget.*;
import java.nio.ByteBuffer;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.IntBinaryOperator;

public class MacroService extends AccessibilityService {
    static MacroService instance;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Path touch = new Path();
    private final ExecutorService scanner = Executors.newSingleThreadExecutor();
    private byte[] copy = new byte[0];
    private boolean scanning;
    private int scans;
    private WindowManager windows;
    private SharedPreferences saved;
    private View target;
    private Button start, rodButton, forceButton, recordButton;
    private Recorder recorder;
    private boolean micType;
    private final Reel reel = new Reel();
    private int rod;
    private MediaProjection projection;
    private ImageReader reader;
    private boolean running, hold, holding, tapNow, force;
    private long forceUntil, nextForce, nextCast, castEnd, looked;
    private int press;
    private final Path tapBox = new Path();
    private int marker = -1;
    private long markerTime, tapped;
    private int left, right, row;
    private float lastError, speed;
    private long lastTime, switched, pressed;
    private ScrollView list;

    @Override protected void onServiceConnected() {
        instance = this;
        windows = getSystemService(WindowManager.class);
        saved = getSharedPreferences("positions", MODE_PRIVATE);
        GradientDrawable ring = new GradientDrawable();
        ring.setShape(GradientDrawable.OVAL);
        ring.setColor(0x55FF0000);
        ring.setStroke(3, 0xFFFF0000);
        target = new View(this);
        target.setBackground(ring);
        add(target, 100, 100, saved.getInt("x", 300), saved.getInt("y", 600));
        drag(target, target);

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
        rod = saved.getInt("rod", 0);
        rodButton = button(menu, "Rod: " + Reel.RODS[rod], () -> showRods(menu));
        force = saved.getBoolean("force", false);
        forceButton = button(menu, force ? "Force: On" : "Force: Off", () -> {});
        forceButton.setOnClickListener(v -> { // Black Fairy only
            force = !force;
            forceButton.setText(force ? "Force: On" : "Force: Off");
            saved.edit().putBoolean("force", force).apply();
        });
        forceButton.setVisibility(rod == 3 ? View.VISIBLE : View.GONE);
        recordButton = button(menu, "Record", this::record);
        button(menu, "Off", this::disableSelf);
        add(menu, WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, 0, 200);
        drag(handle, menu);
    }

    private void record() {
        if (recorder != null) {
            recorder.stop();
        } else if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != 0) { // needed for game sound
            startActivity(new Intent(this, CaptureActivity.class).putExtra("sound", true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } else if (projection == null) {
            say("Press Start first, then Record");
        } else try {
            recorder = new Recorder(this, projection, reader.getWidth(), reader.getHeight(), () -> {
                Recorder result = recorder;
                recorder = null;
                // Stays on the button: Android can hide pop-up messages.
                recordButton.setText("Record\n" + result.report() + ", mic " + (micType ? "yes" : "no"));
            });
            recordButton.setText("Stop rec");
        } catch (Exception e) {
            say("Can't record: " + e.getMessage());
        }
    }

    private void say(String text) {
        Toast.makeText(this, text, Toast.LENGTH_LONG).show();
    }

    private Button button(LinearLayout menu, String label, Runnable action) {
        Button button = new Button(this);
        button.setText(label);
        button.setOnClickListener(v -> action.run());
        menu.addView(button);
        return button;
    }

    // A list under the Rod button, three rows tall; scroll for the rest.
    private void showRods(LinearLayout menu) {
        if (list != null) {
            closeRods();
            return;
        }
        LinearLayout items = new LinearLayout(this);
        items.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < Reel.RODS.length; i++) {
            int choice = i;
            button(items, Reel.RODS[i], () -> {
                rod = choice;
                forceButton.setVisibility(rod == 3 ? View.VISIBLE : View.GONE);
                rodButton.setText("Rod: " + Reel.RODS[rod]);
                saved.edit().putInt("rod", rod).apply();
                closeRods();
            });
        }
        list = new ScrollView(this);
        list.setBackgroundColor(0xCC000000);
        list.setScrollbarFadingEnabled(false);
        list.addView(items);
        WindowManager.LayoutParams at = (WindowManager.LayoutParams) menu.getLayoutParams();
        add(list, Math.max(rodButton.getWidth(), 350), rodButton.getHeight() * 3,
                at.x + rodButton.getLeft(), at.y + menu.getHeight());
    }

    private void closeRods() {
        if (list != null) windows.removeView(list);
        list = null;
    }

    private void add(View view, int width, int height, int x, int y) {
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(width, height,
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
                if (window == target) saved.edit().putInt("x", p.x).putInt("y", p.y).apply();
            }
            last[0] = e.getRawX();
            last[1] = e.getRawY();
            return true;
        });
    }

    private void run(boolean on) {
        if (on) {
            closeRods();
            // Where Fisch draws the reel bar, as fractions of the screen.
            left = Math.round(reader.getWidth() * .2983f);
            right = Math.round(reader.getWidth() * .7013f);
            row = Math.round(reader.getHeight() * .856f);
            int[] at = new int[2];
            target.getLocationOnScreen(at);
            touch.reset();
            touch.moveTo(at[0] + target.getWidth() / 2f, at[1] + target.getHeight() / 2f);
        }
        running = on;
        hold = tapNow = false;
        nextCast = castEnd = 0; // cast straight away
        start.setText(on ? "Stop" : "Start");
        target.setVisibility(on ? View.INVISIBLE : View.VISIBLE);
        pump();
    }

    void capture(int result, Intent data) {
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel("capture", "Screen capture", NotificationManager.IMPORTANCE_LOW));
        foreground();
        projection = getSystemService(MediaProjectionManager.class).getMediaProjection(result, data);
        projection.registerCallback(new MediaProjection.Callback() {
            @Override public void onStop() {
                projection = null;
                if (recorder != null) recorder.stop();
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

    // Without the microphone type Android records silence while another app is on screen.
    void foreground() {
        Notification note = new Notification.Builder(this, "capture").setContentTitle("Fisch Macro")
                .setSmallIcon(android.R.drawable.ic_menu_view).build();
        micType = false;
        int type = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION;
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == 0) try {
            startForeground(1, note, type | ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
            micType = true;
            return;
        } catch (Exception e) {
            android.util.Log.e("fisch", "no sound", e);
        }
        startForeground(1, note, type);
    }

    boolean capturing() {
        return projection != null;
    }

    private void frame(ImageReader source) {
        try (Image image = source.acquireLatestImage()) {
            if (image == null) return;
            if (recorder != null) recorder.frame(image);
            if (!running) return;
            Image.Plane plane = image.getPlanes()[0];
            ByteBuffer pixels = plane.getBuffer();
            IntBinaryOperator pixel = (x, y) -> {
                int i = y * plane.getRowStride() + x * plane.getPixelStride();
                return (pixels.get(i) & 255) << 16 | (pixels.get(i + 1) & 255) << 8 | (pixels.get(i + 2) & 255);
            };
            int[] found = reel.find(pixel, rod, left, right, row);
            if (rod == 3) timing(Reel.tapMarker(pixel, image.getWidth(), image.getHeight()), image);
            long now = image.getTimestamp();
            if (found == null) {
                if (now - lastTime > 250_000_000) idle(image, now); // ignore brief flickers
                if (now - lastTime > 1_000_000_000) forceUntil = nextForce = 0; // next fish
            } else {
                nextCast = now + 2_500_000_000L; // after this fish
                castEnd = 0;
                // Holding moves the bar right. Aim slightly ahead so it doesn't overshoot.
                int width = right - left;
                float error = found[0] - found[1];
                float seconds = Math.max((now - lastTime) / 1e9f, .001f);
                speed = seconds > .2f ? 0 : (speed + (error - lastError) / seconds) / 2;
                float ahead = error + .5f * speed;
                // The bar can't be centred on a fish this close to an edge, so rest it there.
                // Elsewhere keep the fish in the middle of the bar.
                float at = (found[0] - left) / (float) width, half = found[2] / 2f / width;
                boolean want = at < half ? false : at > 1 - half ? true
                        : Math.abs(ahead) > width * .01f ? ahead > 0 : hold;
                if (rod == 3 && force && forcing(now, Reel.progress(pixel, left, right, row)))
                    want = at < .45f || (at <= .55f && hold); // move the bar away from the fish
                if (want != hold && now - switched > 100_000_000) { // 0.1 s cooldown
                    hold = want;
                    switched = now;
                }
                lastError = error;
                lastTime = now;
            }
            pump();
        }
    }

    // No reel on screen: press SHAKE when it shows, and cast again when nothing is happening.
    private void idle(Image image, long now) {
        hold = now < castEnd; // a cast is a one second hold on the red circle
        if (hold || now - looked < 200_000_000) return;
        looked = now;
        if (scanning) return;
        // The SHAKE search is slow, so copy the screen and search it in the background.
        Image.Plane plane = image.getPlanes()[0];
        ByteBuffer pixels = plane.getBuffer().duplicate();
        pixels.rewind();
        if (copy.length != pixels.remaining()) copy = new byte[pixels.remaining()];
        pixels.get(copy);
        int rowBytes = plane.getRowStride(), pixelBytes = plane.getPixelStride();
        int width = image.getWidth(), height = image.getHeight();
        // SHAKE's size differs between devices: try sizes until one is found, then remember it.
        float known = saved.getFloat("shake", 0);
        float size = known > 0 ? known : ++scans % 2 == 0 ? .0598f : .035f + scans / 2 % 40 * .0014f;
        scanning = true;
        scanner.execute(() -> {
            int[] shake = Reel.shake((x, y) -> {
                int i = y * rowBytes + x * pixelBytes;
                return (copy[i] & 255) << 16 | (copy[i + 1] & 255) << 8 | (copy[i + 2] & 255);
            }, width, height, size);
            main.post(() -> {
                if (shake != null) saved.edit().putFloat("shake", size).apply();
                scanned(shake, now);
            });
        });
    }

    private void scanned(int[] shake, long now) {
        scanning = false;
        if (!running || lastTime > now) return; // stopped, or a reel started meanwhile
        if (shake != null) {
            tap(shake[0], shake[1]);
            nextCast = now + 12_000_000_000L;
        } else if (now >= nextCast) {
            castEnd = now + 1_000_000_000L;
            nextCast = now + 12_000_000_000L; // cast again if nothing bites
        }
    }

    private void tap(float x, float y) {
        tapBox.reset();
        tapBox.moveTo(x, y);
        tapNow = true;
    }

    // Force Soul Judgement: stay off the fish until TAP appears, only while progress is safe.
    private boolean forcing(long now, float progress) {
        if (forceUntil == 0 && now >= nextForce && progress > .5f) forceUntil = now + 6_000_000_000L;
        if (forceUntil == 0) return false;
        if (marker < 0 && now < forceUntil && progress > .3f) return true;
        forceUntil = 0; // TAP showed up, it took too long, or progress got low
        nextForce = now + 8_000_000_000L;
        return false;
    }

    // Black Fairy: tap the TAP box as the marker reaches the middle of the knife.
    private void timing(int x, Image image) {
        long now = image.getTimestamp();
        if (x >= 0 && marker >= 0 && now > markerTime && now - markerTime < 200_000_000) {
            float middle = image.getWidth() * .5f;
            float ahead = x + (x - marker) * (70_000_000f / (now - markerTime)); // allow 70 ms for the tap to land
            boolean arrives = (x - middle) * (ahead - middle) <= 0 || Math.abs(ahead - middle) < 12;
            if (arrives && now - tapped > 400_000_000) {
                tap(image.getWidth() * .5f, image.getHeight() * .206f);
                tapped = now;
            }
        }
        marker = x;
        markerTime = now;
    }

    // "Holding" is one long press. Android ends it as soon as we send any other gesture.
    private void pump() {
        long now = SystemClock.uptimeMillis();
        if (tapNow) {
            tapNow = holding = false;
            pressed = now; // give the tap time to finish before pressing again
            send(tapBox, 40);
        } else if (hold && !holding && now - pressed >= 100) {
            holding = true;
            pressed = now;
            send(touch, 59_000);
        } else if (!hold && holding) {
            holding = false;
            pressed = now;
            send(touch, 1); // this short touch replaces the long press, releasing it
        }
    }

    private void send(Path path, int millis) {
        int id = ++press;
        GestureDescription gesture = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(path, 0, millis)).build();
        boolean accepted = dispatchGesture(gesture, new GestureResultCallback() {
            @Override public void onCompleted(GestureDescription g) { if (id == press) holding = false; }
            @Override public void onCancelled(GestureDescription g) { if (id == press) holding = false; }
        }, null);
        if (!accepted) holding = false;
    }

    @Override public void onDestroy() {
        instance = null;
        scanner.shutdown();
        if (recorder != null) recorder.stop();
        if (projection != null) projection.stop();
        super.onDestroy();
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {}
    @Override public void onInterrupt() {}
}
