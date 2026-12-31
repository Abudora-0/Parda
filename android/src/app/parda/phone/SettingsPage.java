package app.parda.phone;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.Log;
import android.view.KeyEvent;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.List;

/** Saved TVs, finding new ones and the little there is to set. */
final class SettingsPage extends Ui.Page {
    private static final String SETUP_GUIDE = "https://pardacast.vercel.app/setup";

    private final LinearLayout saved;
    private final TextView install;
    private final LinearLayout found;
    private final TextView find;
    private final Controls.Segmented idle;
    private final List<Tv> results = new ArrayList<Tv>();
    private final Handler main = new Handler(Looper.getMainLooper());
    private int searching;
    private boolean searched;
    private boolean installing;
    private String shown = "?";

    SettingsPage(final MainActivity activity) {
        super(activity);
        body.addView(Theme.heading(activity, "Your TVs"));
        saved = Theme.column(activity);
        body.addView(saved, Theme.below(body, 8));
        install = Theme.plainButton(activity, "");
        install.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                installOnTv();
            }
        });
        body.addView(install, Theme.below(body, 8));

        find = Theme.primaryButton(activity, "Find TVs");
        find.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                find();
            }
        });
        body.addView(find, Theme.below(body, 12));
        found = Theme.column(activity);
        body.addView(found, Theme.below(body, 8));
        body.addView(Theme.text(activity, "Open Parda on the TV, or turn on ADB debugging there for the full "
                + "remote. The TV and this phone must be on the same Wi-Fi.", 12, Theme.MUTED),
                Theme.below(body, 8));

        LinearLayout manual = Theme.row(activity);
        final EditText address = new EditText(activity);
        Ui.style(address, "TV's IP address");
        address.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        address.setImeOptions(EditorInfo.IME_ACTION_DONE);
        manual.addView(address, Theme.share());
        TextView connect = Theme.plainButton(activity, "Connect");
        final View.OnClickListener typed = new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                if (connectTo(address.getText().toString().trim())) {
                    address.setText("");
                    activity.hideKeyboard();
                }
            }
        };
        connect.setOnClickListener(typed);
        address.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView view, int action, KeyEvent event) {
                if (event == null || event.getAction() == KeyEvent.ACTION_DOWN) typed.onClick(view);
                return true;
            }
        });
        LinearLayout.LayoutParams beside = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
                Theme.dp(activity, 50));
        beside.leftMargin = Theme.dp(activity, 8);
        manual.addView(connect, beside);
        body.addView(manual, Theme.below(body, 16));
        TextView help = Theme.plainButton(activity, "How to set up a TV");
        help.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                openGuide();
            }
        });
        body.addView(help, Theme.below(body, 8));

        body.addView(Theme.heading(activity, "Free the TV's memory after"), Theme.below(body, 28));
        idle = new Controls.Segmented(activity, new Controls.Pick() {
            @Override
            public void picked(int index) {
                int minutes = index == 0 ? 1 : index == 2 ? 15 : 5;
                app.store.setIdleMinutes(minutes);
                app.link.setIdleMinutes(minutes);
                update();
            }
        }, "1 min", "5 min", "15 min");
        body.addView(idle, Theme.below(body, 10));

        LinearLayout about = Theme.row(activity);
        ImageView logo = new ImageView(activity);
        logo.setImageResource(R.drawable.logo);
        about.addView(logo, new LinearLayout.LayoutParams(Theme.dp(activity, 48), Theme.dp(activity, 48)));
        LinearLayout words = Theme.column(activity);
        words.setPadding(Theme.dp(activity, 14), 0, 0, 0);
        ImageView name = new ImageView(activity);
        name.setImageResource(R.drawable.wordmark);
        name.setContentDescription("Parda");
        words.addView(name, new LinearLayout.LayoutParams(Theme.dp(activity, 84), Theme.dp(activity, 32)));
        words.addView(Theme.text(activity, "Version " + version() + ", remote and screen casting", 12, Theme.MUTED));
        about.addView(words);
        body.addView(about, Theme.below(body, 32));
    }

    private String version() {
        try {
            return activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException e) {
            return "";
        }
    }

    private void openGuide() {
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(SETUP_GUIDE)));
        } catch (ActivityNotFoundException e) {
            activity.toast("Open pardacast.vercel.app/setup in a browser");
        }
    }

    private void installOnTv() {
        final Tv tv = app.store.current();
        if (tv == null || installing) return;
        installing = true;
        update();
        new Thread("install") {
            @Override
            public void run() {
                boolean done = false;
                try {
                    done = app.link.install(tv, app.asset("parda-tv.apk"));
                } catch (IOException e) {
                    Log.w("parda", "install", e);
                } catch (GeneralSecurityException e) {
                    Log.w("parda", "install", e);
                }
                final String result = done ? "Installed. Open Parda on the TV." : "Could not install on the TV";
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        installing = false;
                        activity.toast(result);
                        update();
                    }
                });
            }
        }.start();
    }

    // A typed address is always an ADB TV: the TV app is found by searching.
    private boolean connectTo(String text) {
        if (!text.matches("[A-Za-z0-9.\\-]+(:\\d{1,5})?")) {
            activity.toast("Type the TV's address, such as 192.168.1.20");
            return false;
        }
        int colon = text.indexOf(':');
        String host = colon < 0 ? text : text.substring(0, colon);
        int port = colon < 0 ? Tv.ADB_PORT : Integer.parseInt(text.substring(colon + 1));
        if (port > 65535) return false;
        activity.use(new Tv(Tv.ADB, "", host, host, port));
        return true;
    }

    void findIfEmpty() {
        if (app.store.tvs.isEmpty() && !searched) find();
    }

    void find() {
        if (searching > 0) return;
        searched = true;
        searching = 2;
        results.clear();
        shown = "?";
        final Discovery.Found add = new Discovery.Found() {
            @Override
            public void found(final Tv tv) {
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        results.add(tv);
                        update();
                    }
                });
            }
        };
        search(new Search() {
            @Override
            public void run() throws IOException {
                Discovery.findApps(add);
            }
        });
        search(new Search() {
            @Override
            public void run() throws IOException {
                Discovery.findAdb(add);
            }
        });
        update();
    }

    private interface Search {
        void run() throws IOException;
    }

    private void search(final Search search) {
        new Thread("find") {
            @Override
            public void run() {
                try {
                    search.run();
                } catch (IOException e) {
                    Log.w("parda", "search", e);
                }
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        searching--;
                        update();
                    }
                });
            }
        }.start();
    }

    @Override
    void update() {
        find.setText(searching > 0 ? "Looking on your network..." : "Find TVs");
        find.setEnabled(searching == 0);
        find.setAlpha(searching == 0 ? 1 : 0.6f);
        int minutes = app.store.idleMinutes();
        idle.choose(minutes == 1 ? 0 : minutes == 15 ? 2 : 1);

        Tv current = app.store.current();
        boolean canInstall = current != null && current.kind == Tv.ADB && app.link.state() == Link.State.CONNECTED;
        install.setVisibility(canInstall || installing ? View.VISIBLE : View.GONE);
        install.setText(installing ? "Installing on the TV..." : "Put Parda on TV");
        install.setEnabled(!installing);
        install.setAlpha(installing ? 0.6f : 1);

        // Rows are only rebuilt when they would look different.
        StringBuilder signature = new StringBuilder();
        for (Tv tv : app.store.tvs) signature.append(tv.name).append(tv.address()).append(tv == current);
        List<Tv> listed = onePerTv(results);
        for (Tv tv : listed) signature.append(tv.name).append(tv.address()).append(tv.kind);
        signature.append(searching);
        if (signature.toString().equals(shown)) return;
        shown = signature.toString();

        saved.removeAllViews();
        for (Tv tv : app.store.tvs) saved.addView(savedRow(tv, tv == current), Theme.below(saved, 8));
        if (app.store.tvs.isEmpty()) saved.addView(Theme.text(activity, "No TV yet.", 14, Theme.MUTED));

        found.removeAllViews();
        for (Tv tv : listed) {
            if (!app.store.knows(tv)) found.addView(foundRow(tv), Theme.below(found, 8));
        }
        if (searched && searching == 0 && results.isEmpty()) {
            found.addView(Theme.text(activity, "Nothing found. Check the TV is on, on this Wi-Fi.", 13,
                    Theme.BAD));
        } else if (searched && searching == 0 && found.getChildCount() == 0) {
            found.addView(Theme.text(activity, "No other TVs found.", 13, Theme.MUTED));
        }
    }

    // A TV with both is listed once, by its app's name but reached through debugging.
    private static List<Tv> onePerTv(List<Tv> results) {
        List<Tv> listed = new ArrayList<Tv>(results);
        for (Tv parda : results) {
            if (parda.kind != Tv.APP) continue;
            for (Tv adb : results) {
                if (adb.kind != Tv.ADB || !adb.host.equals(parda.host)) continue;
                adb.name = parda.name;
                listed.remove(parda);
            }
        }
        return listed;
    }

    private LinearLayout row(Tv tv, boolean current) {
        LinearLayout row = Theme.row(activity);
        row.setBackground(Theme.pressable(current ? Theme.VELVET_DARK : Theme.PLUM, Theme.VELVET,
                Theme.dp(activity, 14)));
        row.setPadding(Theme.dp(activity, 14), Theme.dp(activity, 6), Theme.dp(activity, 6), Theme.dp(activity, 6));
        row.setMinimumHeight(Theme.dp(activity, 60));
        LinearLayout words = Theme.column(activity);
        words.addView(Theme.heading(activity, tv.name));
        String where = tv.name.equals(tv.host) ? "" : " at " + tv.host;
        words.addView(Theme.text(activity, tv.kindLabel() + where, 12, Theme.MUTED));
        row.addView(words, Theme.share());
        return row;
    }

    private View savedRow(final Tv tv, final boolean current) {
        LinearLayout row = row(tv, current);
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                if (current) app.link.use();
                else activity.use(tv);
            }
        });
        if (current) {
            ImageView check = new ImageView(activity);
            check.setImageDrawable(Theme.icon(activity, R.drawable.ic_check, Theme.GOOD));
            row.addView(check, new LinearLayout.LayoutParams(Theme.dp(activity, 20), Theme.dp(activity, 20)));
        }
        ImageView forget = new ImageView(activity);
        forget.setImageDrawable(Theme.icon(activity, R.drawable.ic_close, Theme.MUTED));
        forget.setContentDescription("Forget " + tv.name);
        int inset = Theme.dp(activity, 16);
        forget.setPadding(inset, inset, inset, inset);
        forget.setBackground(Theme.pressable(0, Theme.HOVER, Theme.dp(activity, 12)));
        forget.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                activity.forget(tv);
            }
        });
        row.addView(forget, new LinearLayout.LayoutParams(Theme.dp(activity, 48), Theme.dp(activity, 48)));
        return row;
    }

    private View foundRow(final Tv tv) {
        LinearLayout row = row(tv, false);
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                activity.use(tv);
            }
        });
        TextView add = Theme.text(activity, "Add", 14, Theme.MARIGOLD);
        add.setTypeface(Theme.MEDIUM);
        add.setGravity(Gravity.CENTER);
        row.addView(add, new LinearLayout.LayoutParams(Theme.dp(activity, 56), Theme.dp(activity, 48)));
        return row;
    }
}
