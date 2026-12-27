package tvcast;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.Build;
import java.util.Arrays;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Plays 16-bit PCM. The queue is short and drops old audio, so sound never drifts behind the picture. */
final class Audio {
    private static final int MAX_QUEUED_MS = 60;

    private final LinkedBlockingQueue<byte[]> queue = new LinkedBlockingQueue<byte[]>();
    private final AtomicInteger queuedBytes = new AtomicInteger();
    private int maxQueuedBytes;
    private AudioTrack track;
    private Thread writer;
    private volatile boolean running;

    void start(int sampleRate, int channels) {
        stop();
        int mask = channels == 1 ? AudioFormat.CHANNEL_OUT_MONO : AudioFormat.CHANNEL_OUT_STEREO;
        int minimum = AudioTrack.getMinBufferSize(sampleRate, mask, AudioFormat.ENCODING_PCM_16BIT);
        AudioTrack.Builder builder = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                        .build())
                .setAudioFormat(new AudioFormat.Builder()
                        .setSampleRate(sampleRate)
                        .setChannelMask(mask)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .build())
                .setBufferSizeInBytes(minimum)
                .setTransferMode(AudioTrack.MODE_STREAM);
        if (Build.VERSION.SDK_INT >= 26) builder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY);
        track = builder.build();
        track.play();
        maxQueuedBytes = sampleRate * channels * 2 * MAX_QUEUED_MS / 1000;
        running = true;
        writer = new Thread() {
            @Override
            public void run() {
                write();
            }
        };
        writer.start();
    }

    void data(byte[] buffer, int length) {
        if (!running) return;
        queue.add(Arrays.copyOf(buffer, length));
        int queued = queuedBytes.addAndGet(length);
        while (queued > maxQueuedBytes && queue.size() > 1) {
            byte[] old = queue.poll();
            if (old == null) break;
            queued = queuedBytes.addAndGet(-old.length);
        }
    }

    void stop() {
        running = false;
        if (writer != null) {
            try {
                writer.join(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            writer = null;
        }
        if (track != null) {
            track.release();
            track = null;
        }
        queue.clear();
        queuedBytes.set(0);
    }

    private void write() {
        try {
            while (running) {
                byte[] chunk = queue.poll(100, TimeUnit.MILLISECONDS);
                if (chunk == null) continue;
                queuedBytes.addAndGet(-chunk.length);
                track.write(chunk, 0, chunk.length);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
