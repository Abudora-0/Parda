package app.parda.phone;

import android.app.Application;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;

/** Holds what the screen and the casting service share. */
public final class PardaApp extends Application {
    Store store;
    Link link;
    /** The running cast, or null. Main thread only. */
    Caster caster;

    private final Handler main = new Handler(Looper.getMainLooper());
    private Runnable watcher;
    private final Runnable changed = new Runnable() {
        @Override
        public void run() {
            // The connection may have learned the TV's name or a new address.
            if (link.state() == Link.State.CONNECTED) store.save();
            if (watcher != null) watcher.run();
        }
    };

    static PardaApp get(Context context) {
        return (PardaApp) context.getApplicationContext();
    }

    @Override
    public void onCreate() {
        super.onCreate();
        store = new Store(this);
        link = new Link(asset("parda.jar"), new File(getFilesDir(), "adbkey"), new File(getCacheDir(), "icons"),
                store.clientId(), Build.MODEL, new Link.Listener() {
                    @Override
                    public void linkChanged() {
                        changed();
                    }
                });
        link.setIdleMinutes(store.idleMinutes());
        link.select(store.current());
    }

    /** The screen's redraw, run on the main thread after anything changes. */
    void watch(Runnable redraw) {
        watcher = redraw;
    }

    void changed() {
        main.removeCallbacks(changed);
        main.post(changed);
    }

    byte[] asset(String name) {
        try (InputStream in = getAssets().open(name)) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            for (int count; (count = in.read(buffer)) > 0; ) bytes.write(buffer, 0, count);
            return bytes.toByteArray();
        } catch (IOException e) {
            // Only possible with a broken build; what needs the file then fails on the TV.
            Log.e("parda", name + " is missing", e);
            return new byte[0];
        }
    }
}
