package tvcast;

import android.content.ClipData;
import android.os.IBinder;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;

/** Key and text injection. Works because the process runs as the ADB shell user. */
final class Input {
    private static final int ACTION_PRESS = 2;
    private static final int ASYNC = 0;
    private static final int WAIT_FOR_FINISH = 2;
    private static final long AWAKE_INTERVAL_MS = 30000;

    private final Object manager;
    private final Method inject;
    private final Map<Integer, Long> held = new HashMap<Integer, Long>();
    private final StringBuilder typed = new StringBuilder();  // what is in the TV's text box
    private boolean searched;
    private long lastAwake;

    Input() throws Exception {
        Class<?> type = Class.forName("android.hardware.input.InputManager");
        manager = type.getMethod("getInstance").invoke(null);
        inject = type.getMethod("injectInputEvent", InputEvent.class, int.class);
    }

    // A key from the client. Enter after typing on YouTube opens the results instead, because
    // YouTube keeps its highlight on the mic and Enter there would start voice search.
    void remoteKey(int action, int code) throws Exception {
        if (code == KeyEvent.KEYCODE_ENTER) {
            if (action != KeyEvent.ACTION_UP) searched = Apps.searchYouTube(typed.toString().trim());
            typed.setLength(0);
            if (searched) return;
        } else if (code == KeyEvent.KEYCODE_DEL) {
            if (typed.length() > 0) typed.setLength(typed.offsetByCodePoints(typed.length(), -1));
        } else if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_BACK
                || code == KeyEvent.KEYCODE_HOME || code == KeyEvent.KEYCODE_SEARCH) {
            typed.setLength(0);
        }
        key(action, code);
    }

    synchronized void key(int action, int code) throws Exception {
        if (action == ACTION_PRESS) {
            key(KeyEvent.ACTION_DOWN, code);
            key(KeyEvent.ACTION_UP, code);
            return;
        }
        long now = SystemClock.uptimeMillis();
        long downTime = now;
        if (action == KeyEvent.ACTION_DOWN) {
            held.put(code, now);
        } else {
            Long down = held.remove(code);
            if (down != null) downTime = down;
        }
        send(new KeyEvent(downTime, now, action, code, 0, 0,
                KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD));
    }

    synchronized void releaseAll() {
        for (Integer code : held.keySet().toArray(new Integer[0])) {
            try {
                key(KeyEvent.ACTION_UP, code);
            } catch (Exception e) {
                e.printStackTrace();
            }
        }
    }

    void text(String text) throws Exception {
        typed.append(text);
        KeyEvent[] events = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD)
                .getEvents(text.toCharArray());
        if (events == null) {
            paste(text);
            return;
        }
        for (KeyEvent event : events) send(event);
    }

    // Stops the screensaver while casting, since video from us does not count as user activity.
    void keepAwake() throws Exception {
        long now = SystemClock.uptimeMillis();
        if (now - lastAwake < AWAKE_INTERVAL_MS) return;
        lastAwake = now;
        key(ACTION_PRESS, KeyEvent.KEYCODE_UNKNOWN);
    }

    // Characters outside the virtual keyboard (Urdu, emoji) go through the clipboard.
    private void paste(String text) throws Exception {
        IBinder binder = (IBinder) Class.forName("android.os.ServiceManager")
                .getMethod("getService", String.class).invoke(null, "clipboard");
        Object clipboard = Class.forName("android.content.IClipboard$Stub")
                .getMethod("asInterface", IBinder.class).invoke(null, binder);
        for (Method method : clipboard.getClass().getMethods()) {
            if (!method.getName().equals("setPrimaryClip")) continue;
            Class<?>[] types = method.getParameterTypes();
            Object[] args = new Object[types.length];
            args[0] = ClipData.newPlainText(null, text);
            for (int i = 1; i < types.length; i++) {
                args[i] = types[i] == String.class ? "com.android.shell" : (Object) 0;
            }
            method.invoke(clipboard, args);
            // Wait for the app to take it, or the next character replaces the clipboard first.
            long now = SystemClock.uptimeMillis();
            for (int action = KeyEvent.ACTION_DOWN; action <= KeyEvent.ACTION_UP; action++) {
                inject.invoke(manager, new KeyEvent(now, now, action, KeyEvent.KEYCODE_PASTE, 0, 0,
                        KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD), WAIT_FOR_FINISH);
            }
            return;
        }
        throw new IllegalStateException("clipboard not available");
    }

    private void send(KeyEvent event) throws Exception {
        inject.invoke(manager, event, ASYNC);
    }
}
