package com.fischmacro;

import android.content.ContentValues;
import android.content.Context;
import android.graphics.*;
import android.media.*;
import android.media.projection.MediaProjection;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.view.Surface;
import java.nio.ByteBuffer;

/** Saves the macro's own screen capture (picture only) to Movies/FischMacro. */
class Recorder {
    private final MediaCodec video;
    private final MediaMuxer muxer;
    private final Surface surface;
    private final Thread thread;
    private final int width, height;
    private volatile boolean on = true;
    private ByteBuffer copy;
    private Bitmap bitmap;
    private long drawn;
    Recorder(Context context, MediaProjection projection, int screenWidth, int screenHeight, Runnable ended) throws Exception {
        // 720p: the short side is 720, and encoders like multiples of 16.
        float scale = Math.min(1, 720f / Math.min(screenWidth, screenHeight));
        width = Math.round(screenWidth * scale) / 16 * 16;
        height = Math.round(screenHeight * scale) / 16 * 16;
        MediaFormat format = MediaFormat.createVideoFormat("video/avc", width, height);
        format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
        format.setInteger(MediaFormat.KEY_BIT_RATE, 2_000_000);
        format.setInteger(MediaFormat.KEY_FRAME_RATE, 30);
        format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2);
        video = MediaCodec.createEncoderByType("video/avc");
        video.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        surface = video.createInputSurface();
        ContentValues values = new ContentValues();
        values.put(MediaStore.Video.Media.DISPLAY_NAME, "fisch-" + System.currentTimeMillis() + ".mp4");
        values.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
        values.put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/FischMacro");
        values.put(MediaStore.Video.Media.IS_PENDING, 1);
        Uri file = context.getContentResolver().insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values);
        ParcelFileDescriptor out = context.getContentResolver().openFileDescriptor(file, "rw");
        muxer = new MediaMuxer(out.getFileDescriptor(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        video.start();
        thread = new Thread(() -> {
            try {
                MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
                int track = -1;
                while (on) {
                    int i = video.dequeueOutputBuffer(info, 10_000);
                    if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        track = muxer.addTrack(video.getOutputFormat());
                        muxer.start();
                    } else if (i >= 0) {
                        if (track >= 0 && info.size > 0 && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0)
                            muxer.writeSampleData(track, video.getOutputBuffer(i), info);
                        video.releaseOutputBuffer(i, false);
                    }
                }
            } catch (Exception e) { // for example, storage full
                android.util.Log.e("fisch", "recording", e);
            }
            values.clear();
            values.put(MediaStore.Video.Media.IS_PENDING, 0);
            try {
                muxer.stop();
                context.getContentResolver().update(file, values, null, null);
            } catch (Exception e) { // nothing usable was written
                context.getContentResolver().delete(file, null, null);
            }
            muxer.release();
            video.release();
            surface.release();
            try { out.close(); } catch (Exception ignored) {}
            context.getMainExecutor().execute(ended);
        });
        thread.start();
    }

    // Main thread only, like stop(), so nothing is drawn after stopping.
    void frame(Image image) {
        long now = image.getTimestamp();
        if (!on || now - drawn < 32_000_000) return; // about 30 a second
        drawn = now;
        Image.Plane plane = image.getPlanes()[0];
        if (bitmap == null) {
            bitmap = Bitmap.createBitmap(plane.getRowStride() / plane.getPixelStride(), image.getHeight(), Bitmap.Config.ARGB_8888);
            copy = ByteBuffer.allocateDirect(bitmap.getByteCount()); // the last row may arrive short
        }
        ByteBuffer pixels = plane.getBuffer().duplicate();
        pixels.rewind();
        copy.clear();
        copy.put(pixels).rewind();
        bitmap.copyPixelsFromBuffer(copy);
        Canvas canvas = surface.lockHardwareCanvas();
        canvas.drawBitmap(bitmap, new Rect(0, 0, image.getWidth(), image.getHeight()),
                new Rect(0, 0, width, height), new Paint(Paint.FILTER_BITMAP_FLAG));
        surface.unlockCanvasAndPost(canvas);
    }

    void stop() {
        on = false;
    }
}
