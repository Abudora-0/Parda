package app.parda.phone;

import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.projection.MediaProjection;
import android.os.Build;
import android.os.Process;
import android.util.Log;
import android.view.Surface;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Sends the phone's screen and sound to the TV. The screen is mirrored into a 1280x720 virtual
 * display whose surface feeds the hardware H.264 encoder, so frames are never touched by the CPU.
 */
final class Caster {
    static final class Stats {
        int fps;
        int kbps;
        int latencyMs;
    }

    private static final int WIDTH = 1280;
    private static final int HEIGHT = 720;
    private static final int MAX_IN_FLIGHT = 3;
    private static final int SAMPLE_RATE = 48000;
    private static final int AUDIO_CHUNK = SAMPLE_RATE / 100 * 4;  // 10 ms of 16-bit stereo

    private final MediaProjection projection;
    private final Link link;
    private final Store store;
    private final Runnable report;
    private volatile boolean running = true;
    private volatile Stats stats = new Stats();
    private final List<Integer> delays = new ArrayList<Integer>();

    Caster(MediaProjection projection, Link link, Store store, Runnable report) {
        this.projection = projection;
        this.link = link;
        this.store = store;
        this.report = report;
    }

    void start() {
        link.keepAlive(true);
        new Thread("cast video") {
            @Override
            public void run() {
                video();
            }
        }.start();
        if (Build.VERSION.SDK_INT >= 29) {
            new Thread("cast audio") {
                @Override
                public void run() {
                    audio();
                }
            }.start();
        }
    }

    /** Returns at once; the threads wind down on their own. */
    void stop() {
        running = false;
    }

    Stats stats() {
        return stats;
    }

    /** Recent delays in milliseconds, one every two seconds. */
    List<Integer> delays() {
        synchronized (delays) {
            return new ArrayList<Integer>(delays);
        }
    }

    private void video() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY);
        VirtualDisplay display = null;
        try {
            while (running) {
                if (link.state() != Link.State.CONNECTED) {
                    pause(100);
                    continue;
                }
                int fps = store.fps();
                MediaCodec codec = null;
                Surface surface = null;
                try {
                    codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
                    configure(codec, fps);
                    surface = codec.createInputSurface();
                    codec.start();
                    if (display == null) {
                        display = projection.createVirtualDisplay("Parda", WIDTH, HEIGHT, 240,
                                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, surface, null, null);
                    } else {
                        display.setSurface(surface);
                    }
                    stream(codec, fps);
                } catch (IOException e) {
                    Log.e("parda", "encoder", e);
                } catch (IllegalStateException e) {
                    Log.e("parda", "encoder", e);
                } finally {
                    if (display != null) display.setSurface(null);
                    if (codec != null) codec.release();
                    if (surface != null) surface.release();
                }
                if (running) pause(300);
            }
        } catch (RuntimeException e) {
            // Android took the projection away, or the phone has no usable encoder.
            Log.e("parda", "cast", e);
        } finally {
            link.send(Protocol.VIDEO_STOP, new byte[0]);
            link.keepAlive(false);
            if (display != null) display.release();
            projection.stop();
        }
    }

    private static void configure(MediaCodec codec, int fps) {
        MediaFormat format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, WIDTH, HEIGHT);
        format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
        format.setInteger(MediaFormat.KEY_BIT_RATE, fps == 60 ? 8000000 : 5000000);
        format.setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR);
        format.setInteger(MediaFormat.KEY_FRAME_RATE, fps);
        format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 10);
        format.setInteger(MediaFormat.KEY_PRIORITY, 0);  // real time
        format.setInteger("latency", 1);
        format.setInteger("max-bframes", 0);
        // A screen that stops changing gets a few more frames, which sharpens the picture.
        format.setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, 100000);
        // Without this a 90 or 120 Hz screen is encoded at its own rate. Ignored before Android 10.
        format.setFloat("max-fps-to-encoder", fps);
        format.setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709);
        format.setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED);
        format.setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO);

        MediaFormat high = new MediaFormat();
        copy(format, high);
        high.setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AVCProfileHigh);
        high.setInteger(MediaFormat.KEY_LEVEL, MediaCodecInfo.CodecProfileLevel.AVCLevel42);
        try {
            codec.configure(high, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        } catch (RuntimeException e) {
            // Some encoders refuse an explicit profile; the default still plays.
            codec.reset();
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        }
    }

    // MediaFormat has no copy constructor before Android 10.
    private static void copy(MediaFormat from, MediaFormat to) {
        to.setString(MediaFormat.KEY_MIME, from.getString(MediaFormat.KEY_MIME));
        for (String key : new String[] {MediaFormat.KEY_WIDTH, MediaFormat.KEY_HEIGHT,
                MediaFormat.KEY_COLOR_FORMAT, MediaFormat.KEY_BIT_RATE, MediaFormat.KEY_BITRATE_MODE,
                MediaFormat.KEY_FRAME_RATE, MediaFormat.KEY_I_FRAME_INTERVAL, MediaFormat.KEY_PRIORITY, "latency",
                "max-bframes", MediaFormat.KEY_COLOR_STANDARD, MediaFormat.KEY_COLOR_RANGE,
                MediaFormat.KEY_COLOR_TRANSFER}) {
            to.setInteger(key, from.getInteger(key));
        }
        to.setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER,
                from.getLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER));
        to.setFloat("max-fps-to-encoder", from.getFloat("max-fps-to-encoder"));
    }

    // Runs until the connection, the frame rate or the encoder changes.
    private void stream(MediaCodec codec, int fps) {
        int generation = link.generation();
        int errors = link.tvErrors();
        link.send(Protocol.VIDEO_START,
                ByteBuffer.allocate(4).putShort((short) WIDTH).putShort((short) HEIGHT).array());

        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        ArrayDeque<Long> inFlight = new ArrayDeque<Long>();
        ByteBuffer message = ByteBuffer.allocate(256 * 1024);
        byte[] config = new byte[0];
        long last = 0;
        long waiting = 0;
        long since = Link.now();
        int frames = 0;
        long bytes = 0;
        link.takeLatencies();

        while (running && link.generation() == generation && link.tvErrors() == errors && store.fps() == fps) {
            long now = Link.now();
            if (now - since >= 2000) {
                publish(frames, bytes, now - since);
                frames = 0;
                bytes = 0;
                since = now;
            }
            while (!inFlight.isEmpty() && inFlight.peek() <= link.shownPts()) inFlight.poll();
            // Not taking the next frame stalls the encoder, which then skips captures.
            if (inFlight.size() >= MAX_IN_FLIGHT) {
                if (waiting == 0) waiting = now;
                if (now - waiting > 2000) return;
                pause(2);
                continue;
            }
            waiting = 0;

            int index = codec.dequeueOutputBuffer(info, 10000);
            if (index < 0) continue;
            ByteBuffer output = codec.getOutputBuffer(index);
            output.position(info.offset).limit(info.offset + info.size);
            if ((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                config = new byte[info.size];
                output.get(config);
            } else if (info.size > 0) {
                boolean keyFrame = (info.flags & MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0;
                int length = 8 + (keyFrame ? config.length : 0) + info.size;
                if (length > message.capacity()) message = ByteBuffer.allocate(length * 2);

                // Capture time, so the delay includes encoding. Some encoders use another clock.
                long clock = System.nanoTime() / 1000;
                long captured = Math.abs(clock - info.presentationTimeUs) < 1000000 ? info.presentationTimeUs : clock;
                last = Math.max(captured, last + 1);

                message.clear();
                message.putLong(last);
                if (keyFrame) message.put(config);
                message.put(output);
                if (!link.send(Protocol.VIDEO_FRAME, message.array(), length)) {
                    codec.releaseOutputBuffer(index, false);
                    return;
                }
                inFlight.add(last);
                frames++;
                bytes += info.size;
            }
            codec.releaseOutputBuffer(index, false);
        }
    }

    private void publish(int frames, long bytes, long ms) {
        Stats next = new Stats();
        next.fps = (int) (frames * 1000L / ms);
        next.kbps = (int) (bytes * 8 / ms);
        List<Integer> latencies = link.takeLatencies();
        if (!latencies.isEmpty()) {
            Collections.sort(latencies);
            next.latencyMs = latencies.get(latencies.size() / 2);
            synchronized (delays) {
                delays.add(next.latencyMs);
                if (delays.size() > 60) delays.remove(0);
            }
            Log.i("parda", "cast: " + next.fps + " fps, " + next.kbps + " kbps, delay median " + next.latencyMs
                    + " ms, 95% " + latencies.get(latencies.size() * 95 / 100) + " ms");
        }
        stats = next;
        report.run();
    }

    // Android 10 and later only; follows the switch and the connection while casting.
    private void audio() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO);
        AudioRecord record = null;
        int generation = -1;
        byte[] chunk = new byte[AUDIO_CHUNK];
        try {
            while (running) {
                if (!store.sound() || link.state() != Link.State.CONNECTED) {
                    if (record != null) {
                        record.release();
                        record = null;
                        link.send(Protocol.AUDIO_STOP, new byte[0]);
                    }
                    generation = -1;
                    pause(100);
                    continue;
                }
                if (record == null) {
                    record = openRecord();
                    record.startRecording();
                }
                if (generation != link.generation()) {
                    generation = link.generation();
                    link.send(Protocol.AUDIO_START,
                            ByteBuffer.allocate(5).putInt(SAMPLE_RATE).put((byte) 2).array());
                }
                int count = record.read(chunk, 0, chunk.length);
                if (count < 0) break;
                if (count > 0) link.send(Protocol.AUDIO_DATA, chunk, count);
            }
        } catch (Exception e) {
            // No permission, or the phone does not allow capturing sound: cast the picture alone.
            Log.e("parda", "sound", e);
        } finally {
            if (record != null) record.release();
            link.send(Protocol.AUDIO_STOP, new byte[0]);
        }
    }

    // AudioPlaybackCapture is newer than the SDK this is built with, hence the reflection.
    private AudioRecord openRecord() throws ReflectiveOperationException {
        Class<?> builderType = Class.forName("android.media.AudioPlaybackCaptureConfiguration$Builder");
        Object capture = builderType.getConstructor(MediaProjection.class).newInstance(projection);
        for (int usage : new int[] {AudioAttributes.USAGE_MEDIA, AudioAttributes.USAGE_GAME,
                AudioAttributes.USAGE_UNKNOWN}) {
            builderType.getMethod("addMatchingUsage", int.class).invoke(capture, usage);
        }
        Object config = builderType.getMethod("build").invoke(capture);

        AudioFormat format = new AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(SAMPLE_RATE)
                .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
                .build();
        int minimum = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_STEREO,
                AudioFormat.ENCODING_PCM_16BIT);
        AudioRecord.Builder builder = new AudioRecord.Builder()
                .setAudioFormat(format)
                .setBufferSizeInBytes(Math.max(minimum, AUDIO_CHUNK * 4));
        AudioRecord.Builder.class
                .getMethod("setAudioPlaybackCaptureConfig",
                        Class.forName("android.media.AudioPlaybackCaptureConfiguration"))
                .invoke(builder, config);
        return builder.build();
    }

    private static void pause(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
