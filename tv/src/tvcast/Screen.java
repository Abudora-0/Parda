package tvcast;

import android.graphics.Bitmap;
import android.graphics.Rect;
import java.io.ByteArrayOutputStream;
import java.util.concurrent.atomic.AtomicBoolean;

/** A small picture of what the TV shows now, through the hidden API behind the screencap tool. */
final class Screen {
    private static final AtomicBoolean busy = new AtomicBoolean();

    // Taken on its own thread so it never holds up key presses; requests made meanwhile are dropped.
    static void send(final Link link) {
        if (!busy.compareAndSet(false, true)) return;
        new Thread() {
            @Override
            public void run() {
                try {
                    link.send(Proto.PICTURE, capture());
                } catch (Exception e) {
                    e.printStackTrace();
                } finally {
                    busy.set(false);
                }
            }
        }.start();
    }

    private static byte[] capture() throws Exception {
        Bitmap bitmap = (Bitmap) Class.forName("android.view.SurfaceControl")
                .getMethod("screenshot", Rect.class, int.class, int.class, int.class)
                .invoke(null, new Rect(), 480, 270, 0);
        if (bitmap == null) throw new IllegalStateException("no picture");
        ByteArrayOutputStream jpeg = new ByteArrayOutputStream();
        bitmap.compress(Bitmap.CompressFormat.JPEG, 70, jpeg);
        bitmap.recycle();
        return jpeg.toByteArray();
    }
}
