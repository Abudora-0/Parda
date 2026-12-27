package tvcast;

import android.app.Activity;
import android.os.Bundle;
import android.os.Process;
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
public final class TvActivity extends Activity implements Receiver.Screen, SurfaceHolder.Callback {
    private Stage stage;
    private SurfaceView video;
    private Receiver receiver;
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
    }

    @Override
    protected void onStart() {
        super.onStart();
        receiver = new Receiver(this, this);
        try {
            receiver.start();
            showWaiting();
        } catch (IOException e) {
            stage.show("Could not start", "Close Parda and open it again", null);
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        receiver.stop();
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
        final String heading = "Ready to cast";
        final String detail = receiver.name() + "  " + address();
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                stage.show(heading, detail, null);
            }
        });
    }

    @Override
    public void showCode(final String code) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                stage.show("Allow this device?", "", code);
            }
        });
    }

    @Override
    public void showConnected(final String client) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                stage.show("Connected to " + client, "Start casting on it", null);
            }
        });
    }

    @Override
    public Surface showVideo() throws InterruptedException {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                stage.open();
            }
        });
        return surfaceReady.await(3, TimeUnit.SECONDS) ? video.getHolder().getSurface() : null;
    }

    @Override
    public void hideVideo() {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                stage.show("Cast stopped", "", null);
            }
        });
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
