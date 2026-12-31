package tvcast;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Process;
import android.view.KeyEvent;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.WindowManager;
import android.widget.FrameLayout;
import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Collections;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** The TV app. Nothing runs once it leaves the screen: no service, no start at boot. */
public final class TvActivity extends Activity
        implements Receiver.Screen, Player.Screen, SurfaceHolder.Callback {
    // Screen mirroring receivers that TV makers ship. Parda cannot be one itself: Android keeps
    // that for system apps.
    private static final String[] MIRRORING = {"com.hisilicon.miracast", "com.ecloud.eshare.server"};

    private Stage stage;
    private SurfaceView video;
    private Receiver receiver;
    private Player player;
    private Dlna dlna;
    private Intent mirroring;
    private boolean waiting;
    private volatile boolean casting;
    private volatile CountDownLatch surfaceReady = new CountDownLatch(1);

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        video = new SurfaceView(this);
        video.getHolder().addCallback(this);
        stage = new Stage(this);
        FrameLayout layout = new FrameLayout(this);
        layout.addView(video);
        layout.addView(stage);
        setContentView(layout);
        player = new Player(this, layout, this);
    }

    @Override
    protected void onStart() {
        super.onStart();
        mirroring = mirroringApp();
        receiver = new Receiver(this, this);
        try {
            receiver.start();
            String address = address();
            if (address.length() > 0) {
                dlna = new Dlna(this, player, receiver.name(), receiver.id(), address);
                dlna.start();
            }
            showWaiting();
        } catch (IOException e) {
            stage.show("Could not start", "Close Parda and open it again", null);
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        receiver.stop();
        if (dlna != null) dlna.stop();
        player.release();
        finish();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        // Android would keep the empty process cached, and a TV has little RAM to spare.
        if (isFinishing()) Process.killProcess(Process.myPid());
    }

    @Override
    public void showWaiting() {
        final String name = receiver.name();
        final String[] ways = {
            "Parda on a laptop or phone: pick " + name + "  " + address(),
            "Videos and photos from other apps: cast to \"Parda " + name + "\"",
        };
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                waiting = true;
                stage.waiting(ways, mirroring != null);
            }
        });
    }

    @Override
    public void showCode(final String code) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                waiting = false;
                player.release();
                stage.show("Allow this device?", "", code);
            }
        });
    }

    @Override
    public void showConnected(final String client) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                waiting = false;
                stage.show("Connected to " + client, "Start casting on it", null);
            }
        });
    }

    @Override
    public Surface showVideo() throws InterruptedException {
        casting = true;
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                waiting = false;
                player.release();
                stage.open();
            }
        });
        return surfaceReady.await(3, TimeUnit.SECONDS) ? video.getHolder().getSurface() : null;
    }

    @Override
    public void hideVideo() {
        casting = false;
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                stage.show("Cast stopped", "", null);
            }
        });
    }

    @Override
    public boolean isCasting() {
        return casting;
    }

    @Override
    public void playingSound(String title) {
        waiting = false;
        stage.show("Playing", title, null);
    }

    @Override
    public void playbackEnded(boolean failed) {
        if (casting) return;
        if (!failed) {
            showWaiting();
            return;
        }
        waiting = false;
        stage.show("Could not play that", "This TV cannot open that file", null);
        stage.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (!casting && !player.active()) showWaiting();
            }
        }, 4000);
    }

    @Override
    public void playbackState(String state) {
        if (state.equals("PLAYING")) waiting = false;
        if (dlna != null) dlna.stateChanged(state);
    }

    @Override
    public boolean onKeyDown(int key, KeyEvent event) {
        boolean ok = key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER;
        if (player.active()) {
            if (key == KeyEvent.KEYCODE_BACK || key == KeyEvent.KEYCODE_MEDIA_STOP) {
                player.stop();
            } else if (ok || key == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) {
                player.toggle();
            } else if (key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_MEDIA_REWIND) {
                player.seek(player.position() - 10000);
            } else if (key == KeyEvent.KEYCODE_DPAD_RIGHT || key == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD) {
                player.seek(player.position() + 10000);
            } else {
                return super.onKeyDown(key, event);
            }
            return true;
        }
        if (ok && waiting && mirroring != null) {
            startActivity(mirroring);
            return true;
        }
        return super.onKeyDown(key, event);
    }

    private Intent mirroringApp() {
        for (String name : MIRRORING) {
            Intent open = getPackageManager().getLeanbackLaunchIntentForPackage(name);
            if (open == null) open = getPackageManager().getLaunchIntentForPackage(name);
            if (open != null) return open;
        }
        return null;
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        surfaceReady.countDown();
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        surfaceReady = new CountDownLatch(1);
    }

    private static String address() {
        try {
            for (NetworkInterface network : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                for (InetAddress address : Collections.list(network.getInetAddresses())) {
                    if (address instanceof Inet4Address && address.isSiteLocalAddress()) {
                        return address.getHostAddress();
                    }
                }
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
        return "";
    }
}
