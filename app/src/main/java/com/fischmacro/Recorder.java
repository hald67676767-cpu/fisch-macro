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

/** Saves the macro's own screen capture, plus game sound, to Movies/FischMacro. */
class Recorder {
    private final MediaCodec video, sound;
    private final AudioRecord audio;
    private final MediaMuxer muxer;
    private final Surface surface;
    private final Thread thread;
    private final int width, height;
    private volatile boolean on = true;
    private ByteBuffer copy;
    private Bitmap bitmap;
    private long drawn;
    private int videoTrack = -1, soundTrack = -1;
    private volatile int peak, bytes;
    private volatile boolean silenced;

    // For finding out why a recording has no sound.
    String report() {
        return "heard " + peak + ", read " + bytes / 1000 + "k, blocked " + (silenced ? "yes" : "no");
    }

    @android.annotation.SuppressLint("MissingPermission")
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
        format = MediaFormat.createAudioFormat("audio/mp4a-latm", 44100, 2);
        format.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
        format.setInteger(MediaFormat.KEY_BIT_RATE, 128_000);
        format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384);
        sound = MediaCodec.createEncoderByType("audio/mp4a-latm");
        sound.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        audio = new AudioRecord.Builder()
                .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(44100).setChannelMask(AudioFormat.CHANNEL_IN_STEREO).build())
                .setBufferSizeInBytes(65536)
                .setAudioPlaybackCaptureConfig(new AudioPlaybackCaptureConfiguration.Builder(projection)
                        .addMatchingUsage(AudioAttributes.USAGE_GAME)
                        .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                        .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN).build())
                .build();
        ContentValues values = new ContentValues();
        values.put(MediaStore.Video.Media.DISPLAY_NAME, "fisch-" + System.currentTimeMillis() + ".mp4");
        values.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
        values.put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/FischMacro");
        values.put(MediaStore.Video.Media.IS_PENDING, 1);
        Uri file = context.getContentResolver().insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values);
        ParcelFileDescriptor out = context.getContentResolver().openFileDescriptor(file, "rw");
        muxer = new MediaMuxer(out.getFileDescriptor(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        video.start();
        sound.start();
        audio.startRecording();
        thread = new Thread(() -> {
            try {
                byte[] pcm = new byte[8192];
                MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
                while (on) {
                    int in = sound.dequeueInputBuffer(5_000);
                    if (in >= 0) {
                        int read = Math.max(0, audio.read(pcm, 0, pcm.length, AudioRecord.READ_NON_BLOCKING));
                        sound.getInputBuffer(in).put(pcm, 0, read);
                        bytes += read;
                        for (int i = 1; i < read; i += 2) peak = Math.max(peak, Math.abs(pcm[i])); // loudest sample, 0-128
                        AudioRecordingConfiguration state = audio.getActiveRecordingConfiguration();
                        if (state != null) silenced |= state.isClientSilenced();
                        // Same clock as the video frames, so sound and picture stay in step.
                        sound.queueInputBuffer(in, 0, read, System.nanoTime() / 1000, 0);
                    }
                    drain(sound, info, false);
                    if (soundTrack >= 0) drain(video, info, true);
                    Thread.sleep(5);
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
            audio.release();
            sound.release();
            video.release();
            surface.release();
            try { out.close(); } catch (Exception ignored) {}
            context.getMainExecutor().execute(ended);
        });
        thread.start();
    }

    private void drain(MediaCodec codec, MediaCodec.BufferInfo info, boolean isVideo) {
        for (int i; (i = codec.dequeueOutputBuffer(info, 0)) != MediaCodec.INFO_TRY_AGAIN_LATER; ) {
            if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                int track = muxer.addTrack(codec.getOutputFormat());
                if (isVideo) videoTrack = track;
                else soundTrack = track;
                if (videoTrack >= 0 && soundTrack >= 0) muxer.start();
            } else if (i >= 0) {
                if (videoTrack >= 0 && soundTrack >= 0 && info.size > 0
                        && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0)
                    muxer.writeSampleData(isVideo ? videoTrack : soundTrack, codec.getOutputBuffer(i), info);
                codec.releaseOutputBuffer(i, false);
            }
        }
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
