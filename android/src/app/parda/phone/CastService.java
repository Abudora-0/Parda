package app.parda.phone;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

/** Keeps casting going while other apps are on screen, with a notification to stop it. */
public final class CastService extends Service {
    private static final String STOP = "app.parda.phone.STOP";
    private static final String RESULT = "result";
    private static final String DATA = "data";
    private static final String CHANNEL = "cast";

    private PardaApp app;
    private WifiManager.WifiLock wifi;
    private Caster caster;

    /** Takes the answer to the system's screen capture question. */
    static void start(Context context, int result, Intent data) {
        context.startForegroundService(new Intent(context, CastService.class)
                .putExtra(RESULT, result)
                .putExtra(DATA, data));
    }

    static void stop(Context context) {
        context.stopService(new Intent(context, CastService.class));
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        app = PardaApp.get(this);
        if (intent == null || STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        // Must come before getting the projection.
        startForeground(1, notification());
        if (caster != null) return START_NOT_STICKY;

        MediaProjectionManager manager = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
        MediaProjection projection = manager.getMediaProjection(intent.getIntExtra(RESULT, Activity.RESULT_CANCELED),
                (Intent) intent.getParcelableExtra(DATA));
        if (projection == null) {
            stopSelf();
            return START_NOT_STICKY;
        }
        projection.registerCallback(new MediaProjection.Callback() {
            @Override
            public void onStop() {
                stopSelf();
            }
        }, new Handler(Looper.getMainLooper()));

        // Stops the Wi-Fi radio dozing between frames. 4 is the low latency mode of Android 10.
        WifiManager radio = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
        wifi = radio.createWifiLock(Build.VERSION.SDK_INT >= 29 ? 4 : WifiManager.WIFI_MODE_FULL_HIGH_PERF,
                "parda:cast");
        wifi.acquire();

        caster = new Caster(projection, app.link, app.store, new Runnable() {
            @Override
            public void run() {
                app.changed();
            }
        });
        app.caster = caster;
        caster.start();
        app.changed();
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        if (caster != null) {
            caster.stop();
            app.caster = null;
            app.changed();
        }
        if (wifi != null) wifi.release();
    }

    private Notification notification() {
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(
                new NotificationChannel(CHANNEL, "Casting", NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, CastService.class).setAction(STOP),
                PendingIntent.FLAG_IMMUTABLE);
        Tv tv = app.link.tv();
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setColor(Theme.VELVET)
                .setContentTitle("Casting to " + (tv == null ? "the TV" : tv.name))
                .setContentText("This phone's screen is on the TV")
                .setContentIntent(open)
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(null, "Stop casting", stop).build())
                .build();
    }
}
