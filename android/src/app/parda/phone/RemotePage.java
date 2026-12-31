package app.parda.phone;

import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

final class RemotePage extends Ui.Page {
    private final View pad;
    private final View navigation;
    private final View typing;
    private final TypeField field;
    private final TextView limited;

    RemotePage(MainActivity activity) {
        super(activity);
        LinearLayout panel = Theme.column(activity);
        panel.setBackground(Theme.round(Theme.PLUM, Theme.dp(activity, 28)));
        int inset = Theme.dp(activity, 16);
        panel.setPadding(inset, inset, inset, Theme.dp(activity, 8));

        pad = new Controls.Pad(activity, activity);
        panel.addView(pad);
        navigation = keys(
                new Controls.Round(activity, activity, Key.BACK, R.drawable.ic_back, "Back"),
                new Controls.Round(activity, activity, Key.HOME, R.drawable.ic_home, "Home"),
                new Controls.Round(activity, activity, Key.MENU, R.drawable.ic_menu, "Menu"));
        panel.addView(navigation, Theme.below(panel, 14));
        panel.addView(keys(
                new Controls.Round(activity, activity, Key.REWIND, R.drawable.ic_rewind, "Rewind"),
                new Controls.Round(activity, activity, Key.PLAY_PAUSE, R.drawable.ic_play_pause, "Play or pause"),
                new Controls.Round(activity, activity, Key.FORWARD, R.drawable.ic_forward, "Forward")),
                Theme.below(panel, 8));

        LinearLayout sound = Theme.row(activity);
        sound.addView(new Controls.Rocker(activity, activity), new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 2));
        sound.addView(new Controls.Round(activity, activity, Key.MUTE, R.drawable.ic_mute, "Mute"), Theme.share());
        panel.addView(sound, Theme.below(panel, 8));
        body.addView(panel, Theme.fill());

        limited = Theme.text(activity, "The Parda TV app takes casting, playback and volume. For the full remote, "
                + "turn on ADB debugging on the TV and add it again from Settings.", 13, Theme.MUTED);
        body.addView(limited, Theme.below(body, 14));

        LinearLayout box = Theme.column(activity);
        box.addView(Theme.heading(activity, "Type on the TV"));
        field = new TypeField(activity, app.link);
        box.addView(field, Theme.below(box, 8));
        box.addView(Theme.text(activity, "Send on your keyboard presses Enter on the TV.", 12, Theme.MUTED),
                Theme.below(box, 6));
        typing = box;
        body.addView(typing, Theme.below(body, 20));
    }

    /** OK, Back or Home left the TV's text box, so what was typed is no longer there to edit. */
    void forgetTyped() {
        field.forget();
    }

    private LinearLayout keys(View... keys) {
        LinearLayout row = Theme.row(activity);
        row.setGravity(Gravity.CENTER);
        for (View key : keys) row.addView(key, Theme.share());
        return row;
    }

    @Override
    void update() {
        boolean full = (app.link.features() & Protocol.FEATURE_REMOTE) != 0 || app.link.tv() == null;
        int shown = full ? View.VISIBLE : View.GONE;
        pad.setVisibility(shown);
        navigation.setVisibility(shown);
        typing.setVisibility(shown);
        limited.setVisibility(full ? View.GONE : View.VISIBLE);
    }
}
