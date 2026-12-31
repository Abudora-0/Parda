package app.parda.phone;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** The one screen: a header naming the TV, four pages and the bar that switches between them. */
public final class MainActivity extends Activity implements Controls.Keys {
    private static final int REMOTE = 0;
    private static final int CAST = 1;
    private static final int APPS = 2;
    private static final int SETTINGS = 3;
    private static final int ASK_CAPTURE = 1;
    private static final int ASK_SOUND = 2;
    private static final int ASK_SOUND_THEN_CAST = 3;
    private static final String[] TITLES = {"Remote", "Cast", "Apps", "Settings"};
    private static final int[] ICONS = {R.drawable.ic_remote, R.drawable.ic_tv, R.drawable.ic_apps,
            R.drawable.ic_settings};
    private static final long REPEAT_DELAY_MS = 400;
    private static final long REPEAT_MS = 200;

    private final Handler main = new Handler(Looper.getMainLooper());
    private PardaApp app;
    private Ui.Page[] pages;
    private SettingsPage settings;
    private final LinearLayout[] tabs = new LinearLayout[TITLES.length];
    private int page;
    private View root;
    private TextView title;
    private View dot;
    private TextView tvName;
    private TextView tvStatus;
    private String shownStatus;
    private LinearLayout banner;
    private TextView bannerText;
    private TextView bannerButton;
    private TextView toast;
    private Dialogs.Code codeDialog;
    // A key down without a full remote is sent as presses, repeated while it is held.
    private int repeating;
    private int pressed;

    private final Runnable redraw = new Runnable() {
        @Override
        public void run() {
            update();
        }
    };
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            updateStatus();
            main.postDelayed(this, 1000);
        }
    };
    private final Runnable repeat = new Runnable() {
        @Override
        public void run() {
            app.link.press(repeating);
            main.postDelayed(this, REPEAT_MS);
        }
    };
    private final Runnable hideToast = new Runnable() {
        @Override
        public void run() {
            toast.setVisibility(View.GONE);
        }
    };

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        app = PardaApp.get(this);
        codeDialog = new Dialogs.Code(this, app.link);
        settings = new SettingsPage(this);
        pages = new Ui.Page[] {new RemotePage(this), new CastPage(this), new AppsPage(this), settings};

        LinearLayout column = Theme.column(this);
        column.addView(header(), Theme.fill());
        column.addView(banner(), Theme.fill());
        FrameLayout content = new FrameLayout(this);
        for (Ui.Page each : pages) content.addView(each.view);
        column.addView(content, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        column.addView(navigation(), Theme.fill());

        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(Theme.INK);
        frame.addView(column);
        root = frame;
        toast = Theme.text(this, "", 14, Theme.INK);
        toast.setTypeface(Theme.MEDIUM);
        toast.setBackground(Theme.round(Theme.IVORY, Theme.dp(this, 22)));
        toast.setPadding(Theme.dp(this, 18), Theme.dp(this, 10), Theme.dp(this, 18), Theme.dp(this, 10));
        toast.setVisibility(View.GONE);
        FrameLayout.LayoutParams above = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        above.bottomMargin = Theme.dp(this, 84);
        frame.addView(toast, above);
        setContentView(root);
        // Keeps the keyboard closed until a text box is tapped.
        root.setFocusableInTouchMode(true);
        root.requestFocus();

        show(saved != null ? saved.getInt("page") : app.store.tvs.isEmpty() ? SETTINGS : REMOTE);
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("page", page);
    }

    @Override
    protected void onStart() {
        super.onStart();
        app.watch(redraw);
        app.link.setForeground(true);
        settings.findIfEmpty();
        update();
        tick.run();
    }

    @Override
    protected void onStop() {
        super.onStop();
        releaseKeys();
        main.removeCallbacks(tick);
        app.watch(null);
        app.link.setForeground(false);
        codeDialog.dismiss();
    }

    @Override
    public void onBackPressed() {
        if (page != REMOTE && !app.store.tvs.isEmpty()) show(REMOTE);
        else super.onBackPressed();
    }

    // The phone's volume buttons drive the TV while the remote is on screen.
    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        int code = event.getKeyCode();
        boolean volume = code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN;
        if (!volume || page != REMOTE || app.link.tv() == null) return super.dispatchKeyEvent(event);
        if (event.getAction() == KeyEvent.ACTION_UP) up(code);
        else if (event.getRepeatCount() == 0) down(code);
        return true;
    }

    @Override
    public void down(int code) {
        if (code == Key.OK || code == Key.BACK || code == Key.HOME) ((RemotePage) pages[REMOTE]).forgetTyped();
        if (app.link.tv() == null) {
            toast("Add a TV first");
            show(SETTINGS);
        } else if ((app.link.features() & Protocol.FEATURE_REMOTE) != 0) {
            pressed = code;
            app.link.key(Protocol.KEY_DOWN, code);
        } else {
            releaseKeys();
            app.link.press(code);
            if (code == Key.VOLUME_UP || code == Key.VOLUME_DOWN) {
                repeating = code;
                main.postDelayed(repeat, REPEAT_DELAY_MS);
            }
        }
    }

    @Override
    public void up(int code) {
        if (pressed == code) {
            pressed = 0;
            app.link.key(Protocol.KEY_UP, code);
        } else if (repeating == code) {
            releaseKeys();
        }
    }

    // Also covers leaving the page or the app while a key is still held.
    private void releaseKeys() {
        if (pressed != 0) app.link.key(Protocol.KEY_UP, pressed);
        pressed = 0;
        repeating = 0;
        main.removeCallbacks(repeat);
    }

    void use(Tv tv) {
        app.link.select(app.store.use(tv));
        update();
    }

    void forget(final Tv tv) {
        Dialogs.confirm(this, "Forget " + tv.name + "?", "You can find it and add it again later.", "Forget",
                new Runnable() {
                    @Override
                    public void run() {
                        boolean inUse = app.store.current() == tv;
                        app.store.remove(tv);
                        if (inUse) app.link.select(app.store.current());
                        update();
                    }
                });
    }

    void toast(String text) {
        toast.setText(text);
        toast.setVisibility(View.VISIBLE);
        main.removeCallbacks(hideToast);
        main.postDelayed(hideToast, 2500);
    }

    void toggleCast() {
        if (app.caster != null) {
            CastService.stop(this);
        } else if (app.link.tv() == null) {
            toast("Add a TV first");
            show(SETTINGS);
        } else if (app.store.sound() && needsSoundPermission()) {
            requestPermissions(new String[] {Manifest.permission.RECORD_AUDIO}, ASK_SOUND_THEN_CAST);
        } else {
            askToCapture();
        }
    }

    void toggleSound() {
        boolean on = !app.store.sound();
        app.store.setSound(on);
        if (on && needsSoundPermission()) requestPermissions(new String[] {Manifest.permission.RECORD_AUDIO}, ASK_SOUND);
        update();
    }

    private boolean needsSoundPermission() {
        return Build.VERSION.SDK_INT >= 29
                && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        if (results.length > 0 && results[0] != PackageManager.PERMISSION_GRANTED) {
            app.store.setSound(false);
            toast("Casting without sound: the permission was not given");
        }
        if (request == ASK_SOUND_THEN_CAST) askToCapture();
        update();
    }

    private void askToCapture() {
        MediaProjectionManager manager = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
        try {
            startActivityForResult(manager.createScreenCaptureIntent(), ASK_CAPTURE);
        } catch (ActivityNotFoundException e) {
            toast("This phone cannot share its screen");
        }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        if (request == ASK_CAPTURE && result == RESULT_OK && data != null) CastService.start(this, result, data);
    }

    private View header() {
        LinearLayout header = Theme.row(this);
        header.setPadding(Theme.dp(this, 20), Theme.dp(this, 12), Theme.dp(this, 14), Theme.dp(this, 10));
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.logo);
        header.addView(logo, new LinearLayout.LayoutParams(Theme.dp(this, 32), Theme.dp(this, 32)));
        title = Theme.text(this, "", 24, Theme.IVORY);
        title.setTypeface(Theme.CONDENSED_BOLD);
        title.setPadding(Theme.dp(this, 10), 0, 0, 0);
        header.addView(title, Theme.share());

        LinearLayout chip = Theme.row(this);
        chip.setBackground(Theme.pressable(Theme.PLUM, Theme.VELVET, Theme.dp(this, 14)));
        chip.setPadding(Theme.dp(this, 12), Theme.dp(this, 6), Theme.dp(this, 14), Theme.dp(this, 6));
        chip.setMinimumHeight(Theme.dp(this, 48));
        dot = new View(this);
        chip.addView(dot, new LinearLayout.LayoutParams(Theme.dp(this, 10), Theme.dp(this, 10)));
        LinearLayout words = Theme.column(this);
        words.setPadding(Theme.dp(this, 10), 0, 0, 0);
        tvName = Theme.text(this, "", 13, Theme.IVORY);
        tvName.setTypeface(Theme.MEDIUM);
        tvName.setSingleLine();
        tvName.setMaxWidth(Theme.dp(this, 140));
        tvName.setEllipsize(TextUtils.TruncateAt.END);
        tvStatus = Theme.text(this, "", 11, Theme.MUTED);
        words.addView(tvName);
        words.addView(tvStatus);
        chip.addView(words);
        chip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                app.link.use();
                show(SETTINGS);
            }
        });
        header.addView(chip);
        return header;
    }

    private View banner() {
        banner = Theme.row(this);
        banner.setBackground(Theme.round(Theme.VELVET_DARK, Theme.dp(this, 12)));
        banner.setPadding(Theme.dp(this, 14), Theme.dp(this, 8), Theme.dp(this, 8), Theme.dp(this, 8));
        bannerText = Theme.text(this, "", 13, Theme.IVORY);
        banner.addView(bannerText, Theme.share());
        bannerButton = Theme.plainButton(this, "");
        bannerButton.setMinHeight(Theme.dp(this, 40));
        banner.addView(bannerButton);
        LinearLayout holder = Theme.column(this);
        holder.setPadding(Theme.dp(this, 20), 0, Theme.dp(this, 20), 0);
        LinearLayout.LayoutParams params = Theme.fill();
        params.bottomMargin = Theme.dp(this, 8);
        holder.addView(banner, params);
        return holder;
    }

    private View navigation() {
        LinearLayout bar = Theme.row(this);
        bar.setBackgroundColor(Theme.PLUM);
        int gap = Theme.dp(this, 6);
        bar.setPadding(gap, gap, gap, gap);
        for (int i = 0; i < TITLES.length; i++) {
            final int index = i;
            LinearLayout tab = Theme.column(this);
            tab.setGravity(Gravity.CENTER);
            tab.setClickable(true);
            tab.setFocusable(true);
            ImageView icon = new ImageView(this);
            tab.addView(icon, new LinearLayout.LayoutParams(Theme.dp(this, 22), Theme.dp(this, 22)));
            TextView label = Theme.text(this, TITLES[i], 11, Theme.MUTED);
            label.setGravity(Gravity.CENTER);
            tab.addView(label);
            tab.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    show(index);
                }
            });
            tabs[i] = tab;
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, Theme.dp(this, 54), 1);
            params.leftMargin = params.rightMargin = Theme.dp(this, 3);
            bar.addView(tab, params);
        }
        return bar;
    }

    private void show(int next) {
        page = next;
        releaseKeys();
        hideKeyboard();
        for (int i = 0; i < pages.length; i++) pages[i].view.setVisibility(i == page ? View.VISIBLE : View.GONE);
        update();
    }

    void hideKeyboard() {
        View focused = getCurrentFocus();
        if (focused instanceof EditText) {
            getSystemService(InputMethodManager.class).hideSoftInputFromWindow(focused.getWindowToken(), 0);
            // Focus has to go somewhere, or the next text box takes it and opens the keyboard.
            root.requestFocus();
        }
    }

    private void update() {
        Link.State state = app.link.state();
        boolean hasApps = app.link.tv() == null || (app.link.features() & Protocol.FEATURE_APPS) != 0;
        if (page == APPS && !hasApps) {
            show(REMOTE);
            return;
        }
        title.setText(TITLES[page]);
        for (int i = 0; i < tabs.length; i++) {
            boolean current = i == page;
            tabs[i].setSelected(current);
            tabs[i].setBackground(Theme.pressable(current ? Theme.VELVET : 0, Theme.RAISED, Theme.dp(this, 14)));
            int tint = i == CAST && app.caster != null ? Theme.MARIGOLD : current ? Theme.IVORY : Theme.MUTED;
            ((ImageView) tabs[i].getChildAt(0)).setImageDrawable(Theme.icon(this, ICONS[i], tint));
            ((TextView) tabs[i].getChildAt(1)).setTextColor(current ? Theme.IVORY : Theme.MUTED);
        }
        tabs[APPS].setVisibility(hasApps ? View.VISIBLE : View.GONE);

        pages[page].update();
        updateStatus();
        updateBanner(state);
        if (state == Link.State.CODE && !isFinishing()) codeDialog.ask(app.link.codeRequests());
        else codeDialog.dismiss();
    }

    private void updateStatus() {
        Tv tv = app.link.tv();
        Link.State state = app.link.state();
        String status;
        int color = Theme.MUTED;
        if (tv == null) {
            status = "Tap to add one";
        } else if (state == Link.State.CONNECTED) {
            status = "Connected, ping " + app.link.pingMs() + " ms";
            color = Theme.GOOD;
        } else if (state == Link.State.FAILED) {
            status = "Not connected";
            color = Theme.BAD;
        } else if (state == Link.State.IDLE) {
            status = "Resting";
        } else {
            status = state == Link.State.ALLOW ? "Allow it on the TV"
                    : state == Link.State.CODE ? "Waiting for the code" : "Connecting";
            color = Theme.MARIGOLD;
        }
        String name = tv == null ? "No TV yet" : tv.name;
        // This runs every second; redrawing only on change lets an idle screen stay idle.
        if ((name + status + color).equals(shownStatus)) return;
        shownStatus = name + status + color;
        tvName.setText(name);
        tvStatus.setText(status);
        dot.setBackground(Theme.round(color, Theme.dp(this, 5)));
    }

    private void updateBanner(Link.State state) {
        final Tv tv = app.link.tv();
        if (tv != null && state == Link.State.ALLOW) {
            bannerText.setText("Tap Allow on the TV, and tick Always allow.");
            bannerButton.setVisibility(View.GONE);
        } else if (tv != null && state == Link.State.FAILED) {
            final boolean refused = !app.link.error().isEmpty();
            bannerText.setText(refused ? app.link.error()
                    : tv.kind == Tv.APP ? "TV not reachable. Is Parda open on it?"
                    : "TV not reachable. Is it on and on this Wi-Fi?");
            bannerButton.setVisibility(View.VISIBLE);
            bannerButton.setText(refused ? "Try again" : "Find TV");
            bannerButton.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    if (refused) {
                        app.link.use();
                    } else {
                        show(SETTINGS);
                        settings.find();
                    }
                }
            });
        } else {
            banner.setVisibility(View.GONE);
            return;
        }
        banner.setVisibility(View.VISIBLE);
    }
}
