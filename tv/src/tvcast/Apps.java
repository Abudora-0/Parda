package tvcast;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URLEncoder;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class Apps {
    private static final String YOUTUBE = "com.google.android.youtube.tv";

    private static PackageManager packages;

    /** One "package/activity TAB label" line per launchable app. */
    static String list() throws Exception {
        if (packages == null) {
            Class<?> type = Class.forName("android.app.ActivityThread");
            Object thread = type.getMethod("systemMain").invoke(null);
            packages = ((Context) type.getMethod("getSystemContext").invoke(thread)).getPackageManager();
        }
        StringBuilder out = new StringBuilder();
        Set<String> seen = new HashSet<String>();
        String[] categories = {Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER};
        for (String category : categories) {
            Intent intent = new Intent(Intent.ACTION_MAIN).addCategory(category);
            List<ResolveInfo> found = packages.queryIntentActivities(intent, 0);
            for (ResolveInfo info : found) {
                if (!seen.add(info.activityInfo.packageName)) continue;
                String label = String.valueOf(info.loadLabel(packages)).replace('\t', ' ').replace('\n', ' ');
                out.append(info.activityInfo.packageName).append('/').append(info.activityInfo.name)
                        .append('\t').append(label).append('\n');
            }
        }
        return out.toString();
    }

    // Each app's TV banner, or its icon, as PNG: u16 name length, name, image. Sent from its own
    // thread so drawing them never holds up key presses or video.
    static void sendIcons(final Link link, final String[] components) throws Exception {
        list();
        new Thread() {
            @Override
            public void run() {
                for (String component : components) {
                    try {
                        link.send(Proto.ICON, icon(component));
                    } catch (Exception e) {
                        e.printStackTrace();
                    }
                }
            }
        }.start();
    }

    private static byte[] icon(String component) throws Exception {
        ActivityInfo info = packages.getActivityInfo(ComponentName.unflattenFromString(component), 0);
        Drawable drawable = info.loadBanner(packages);
        int width = 320;
        int height = 180;
        // Some declare a square or a bare shape as the banner, which would come out stretched.
        if (drawable == null || drawable.getIntrinsicWidth() <= drawable.getIntrinsicHeight()) {
            drawable = info.loadIcon(packages);
            width = height = 128;
        }
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        drawable.setBounds(0, 0, width, height);
        drawable.draw(new Canvas(bitmap));
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, png);
        bitmap.recycle();
        byte[] name = component.getBytes(Charset.forName("UTF-8"));
        return ByteBuffer.allocate(2 + name.length + png.size())
                .putShort((short) name.length)
                .put(name)
                .put(png.toByteArray())
                .array();
    }

    static void open(String address) throws IOException {
        if (!address.startsWith("http://") && !address.startsWith("https://")) return;
        run("am", "start", "-a", "android.intent.action.VIEW", "-d", address);
    }

    // False when YouTube is not on screen or there is nothing to search for.
    static boolean searchYouTube(String query) throws IOException {
        if (query.isEmpty() || !inFront(YOUTUBE)) return false;
        run("am", "start", "-a", "android.intent.action.VIEW", "-p", YOUTUBE,
                "-d", "https://www.youtube.com/results?search_query=" + URLEncoder.encode(query, "UTF-8"));
        return true;
    }

    private static boolean inFront(String name) throws IOException {
        Process dump = new ProcessBuilder("dumpsys", "window").redirectErrorStream(true).start();
        BufferedReader lines = new BufferedReader(new InputStreamReader(dump.getInputStream()));
        try {
            String line;
            while ((line = lines.readLine()) != null) {
                if (line.contains("mCurrentFocus")) return line.contains(name + "/");
            }
            return false;
        } finally {
            lines.close();
            dump.destroy();
        }
    }

    static void launch(String component) throws IOException {
        // Passed as separate arguments, so no shell ever parses it.
        run("am", "start", "-n", component);
    }

    private static void run(String... command) throws IOException {
        new ProcessBuilder(command)
                .redirectErrorStream(true)
                .redirectOutput(new java.io.File("/dev/null"))
                .start();
    }
}
