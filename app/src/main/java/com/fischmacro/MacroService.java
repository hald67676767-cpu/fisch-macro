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
    private Menu menu;
    private Recorder recorder;
    private final Reel reel = new Reel();
    private int rod;
    private MediaProjection projection;
    private ImageReader reader;
    private boolean running, hold, holding, tapNow, force;
    private int noteX;
    private int[] seen;
    private long sought;
    private long noteUntil, plain, forceUntil, nextForce, nextCast, castEnd, looked;
    private int press;
    private final Path tapBox = new Path();
    private int marker = -1;
    private long markerTime, tapped;
    private int left, right, row;
    private float lastError, speed, push;
    private long lastTime, switched, pressed;

    @Override protected void onServiceConnected() {
        instance = this;
        windows = getSystemService(WindowManager.class);
        saved = getSharedPreferences("positions", MODE_PRIVATE);
        // The cast spot: a soft ring with a dot where the finger will press.
        target = new View(this) {
            private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas canvas) {
                float c = getWidth() / 2f;
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0x55E5484D);
                canvas.drawCircle(c, c, c - 4, paint);
                paint.setColor(0xFFFFFFFF);
                canvas.drawCircle(c, c, 7, paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(5);
                paint.setColor(Ui.RED);
                canvas.drawCircle(c, c, c - 4, paint);
            }
        };
        add(target, 100, 100, saved.getInt("x", 300), saved.getInt("y", 600));
        drag(target, target);
        Ui.popIn(target, 300);
        rod = saved.getInt("rod", 1); // Normal to begin with
        force = saved.getBoolean("force", false);
        menu = new Menu(this, windows, saved, rod, force);
    }

    void toggle() {
        if (running) run(false);
        else if (projection != null) run(true);
        else startActivity(new Intent(this, CaptureActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    void chooseRod(int choice) {
        rod = choice;
        saved.edit().putInt("rod", rod).apply();
        menu.setRod(rod);
    }

    void toggleForce() { // Black Fairy only
        force = !force;
        saved.edit().putBoolean("force", force).apply();
        menu.setForce(force);
    }

    void record() {
        if (recorder != null) {
            recorder.stop();
        } else if (projection == null) {
            menu.setStatus("Start first");
        } else try {
            recorder = new Recorder(this, projection, reader.getWidth(), reader.getHeight(), () -> {
                recorder = null;
                menu.setRecording(false);
                if (!running) menu.setStatus("Video saved");
            });
            menu.setRecording(true);
        } catch (Exception e) {
            menu.setStatus("Can't record");
            android.util.Log.e("fisch", "record", e);
        }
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
            // Where Fisch draws the reel bar, as fractions of the screen. Wide screens (folded, most phones) differ.
            boolean wide = reader.getWidth() > reader.getHeight() * 1.7f;
            left = Math.round(reader.getWidth() * (wide ? .3143f : .2983f));
            right = Math.round(reader.getWidth() * (wide ? .6851f : .7013f));
            row = Math.round(reader.getHeight() * (wide ? .828f : .856f));
            int[] at = new int[2];
            target.getLocationOnScreen(at);
            touch.reset();
            touch.moveTo(at[0] + target.getWidth() / 2f, at[1] + target.getHeight() / 2f);
        }
        running = on;
        hold = tapNow = false;
        nextCast = castEnd = 0; // cast straight away
        menu.setRunning(on);
        target.setVisibility(on ? View.INVISIBLE : View.VISIBLE);
        pump();
    }

    void capture(int result, Intent data) {
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel("capture", "Screen capture", NotificationManager.IMPORTANCE_LOW));
        startForeground(1, new Notification.Builder(this, "capture").setContentTitle("Fisch Macro")
                .setSmallIcon(R.drawable.fish).build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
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

    private void frame(ImageReader source) {
        try (Image image = source.acquireLatestImage()) {
            if (image == null) return;
            if (running) steer(image);
            if (recorder != null) recorder.frame(image);
        }
    }

    private void steer(Image image) {
        Image.Plane plane = image.getPlanes()[0];
        ByteBuffer pixels = plane.getBuffer();
        IntBinaryOperator pixel = (x, y) -> {
            int i = y * plane.getRowStride() + x * plane.getPixelStride();
            return (pixels.get(i) & 255) << 16 | (pixels.get(i + 1) & 255) << 8 | (pixels.get(i + 2) & 255);
        };
        int[] found = reel.find(pixel, rod, left, right, row);
        // Nothing where expected: this screen may be a different shape, so look for the reel (Normal rod only so far).
        if (found == null && rod == 1 && image.getTimestamp() - sought > 300_000_000) {
            sought = image.getTimestamp();
            int[] track = Reel.track(pixel, image.getWidth(), image.getHeight());
            // Move there once two looks in a row agree.
            if (track != null && seen != null && Math.abs(track[0] - seen[0]) < 8 && Math.abs(track[2] - seen[2]) < 8) {
                left = track[0];
                right = track[1];
                row = track[2];
            }
            seen = track;
        }
        if (rod == 3) timing(Reel.tapMarker(pixel, image.getWidth(), image.getHeight()), image);
        long now = image.getTimestamp();
        if (found == null) {
            if (now - lastTime > 250_000_000) idle(image, now); // ignore brief flickers
            if (now - lastTime > 1_000_000_000) forceUntil = nextForce = 0; // next fish
        } else {
            menu.setStatus("Reeling");
            nextCast = now + 2_500_000_000L; // after this fish
            castEnd = 0;
            // Holding moves the bar right. Aim slightly ahead so it doesn't overshoot.
            int width = right - left;
            int target = rod == 6 ? aim(pixel, found, image.getHeight(), now) : found[0];
            float error = target - found[1];
            float seconds = Math.max((now - lastTime) / 1e9f, .001f);
            speed = seconds > .2f || Math.abs(error - lastError) > width * .08f ? 0 // 0 if the target jumped
                    : (speed + (error - lastError) / seconds) / 2;
            // Allow for touches that haven't moved the bar yet, or it swings past the fish.
            push += ((hold ? 1 : -1) - push) * Math.min(seconds / .28f, 1);
            float ahead = error + .6f * (speed - .3f * width * push);
            // The bar can't be centred on a fish this close to an edge, so rest it there.
            // Elsewhere keep the fish in the middle of the bar.
            float at = (target - left) / (float) width, half = found[2] / 2f / width;
            boolean want = at < half ? false : at > 1 - half ? true
                    : ahead > 0;
            // A note the bar doesn't cover yet has little time left: brake much later than for fish.
            if (rod == 6 && now < noteUntil && Math.abs(noteX - found[1]) > .3f * found[2])
                want = noteX - found[1] + .45f * (speed - .2f * width * push) > 0;
            boolean force3 = rod == 3 && force;
            // A bonus must show for half a second, because scenery can fake one for a moment.
            if (force3 && !Reel.bonus(pixel, left, right, row)) plain = now;
            if (force3 && forcing(now, now - plain > 500_000_000 ? 0 : Reel.progress(pixel, left, right, row)))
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

    // Pinion's Aria: get under the falling note, staying as near the fish as that allows.
    private int aim(IntBinaryOperator pixel, int[] found, int height, long now) {
        float s = (right - left) / 1009f;
        int[] note = reel.falling(pixel, left, right, row, height, now);
        if (note != null && (now > noteUntil || Math.abs(note[0] - noteX) < 40 * s)) {
            noteX = note[0]; // keep aiming here until it lands, even once it's hidden by the fish icon
            noteUntil = now + (long) ((row - note[1]) / (800 * s) * 1e9f) + 100_000_000; // notes fall about this fast
        }
        int reach = (int) (found[2] * .15f); // keeps the note well inside the bar, even if it wobbles
        return now < noteUntil ? Math.max(noteX - reach, Math.min(noteX + reach, found[0])) : found[0];
    }

    // No reel on screen: press SHAKE when it shows, and cast again when nothing is happening.
    private void idle(Image image, long now) {
        hold = now < castEnd; // a cast is a one second hold on the red circle
        menu.setStatus(hold ? "Casting" : "Waiting");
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
            menu.setStatus("Shake!");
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
                tap(image.getWidth() * .5f, image.getHeight() * (image.getWidth() > image.getHeight() * 1.7f ? .278f : .206f));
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
