package tvcast;

import android.media.MediaCodec;
import android.media.MediaFormat;
import android.view.Surface;
import java.io.IOException;
import java.nio.ByteBuffer;

/** Hardware H.264 decode straight onto a surface. Each shown frame is acknowledged so the client can pace itself. */
final class Video {
    private static final long INPUT_TIMEOUT_US = 500000;

    private final Link link;
    private MediaCodec codec;
    private Thread drain;
    private volatile boolean running;

    Video(Link link) {
        this.link = link;
    }

    boolean running() {
        return running;
    }

    void start(int width, int height, Surface surface) throws Exception {
        stop();
        codec = MediaCodec.createDecoderByType("video/avc");
        MediaFormat format = MediaFormat.createVideoFormat("video/avc", width, height);
        format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, width * height);
        format.setInteger(MediaFormat.KEY_PRIORITY, 0);
        // HiSilicon key. Without it the decoder holds 4 frames back and cannot keep up with 60 fps.
        format.setInteger("fast-output-mode", 1);
        codec.configure(format, surface, null, 0);
        codec.start();
        running = true;
        drain = new Thread() {
            @Override
            public void run() {
                drain();
            }
        };
        drain.start();
    }

    void frame(byte[] data, int offset, int length, long pts) {
        if (!running) return;
        int index = codec.dequeueInputBuffer(INPUT_TIMEOUT_US);
        if (index < 0) throw new IllegalStateException("decoder is stuck");
        ByteBuffer input = codec.getInputBuffer(index);
        input.clear();
        input.put(data, offset, length);
        codec.queueInputBuffer(index, 0, length, pts, 0);
    }

    void stop() {
        running = false;
        if (drain != null) {
            try {
                drain.join(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            drain = null;
        }
        if (codec != null) {
            codec.release();
            codec = null;
        }
    }

    private void drain() {
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        ByteBuffer pts = ByteBuffer.allocate(8);
        try {
            while (running) {
                int index = codec.dequeueOutputBuffer(info, 10000);
                if (index < 0) continue;
                codec.releaseOutputBuffer(index, true);
                pts.clear();
                link.send(Proto.FRAME_DONE, pts.putLong(info.presentationTimeUs).array());
            }
        } catch (IllegalStateException e) {
            e.printStackTrace();
        } catch (IOException e) {
            e.printStackTrace();
        }
    }
}
