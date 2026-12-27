package app.parda.phone;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;

/** A scrolling page and the themed text box, shared by the screens. */
final class Ui {
    abstract static class Page {
        final ScrollView view;
        final LinearLayout body;
        final MainActivity activity;
        final PardaApp app;

        Page(MainActivity activity) {
            this.activity = activity;
            app = PardaApp.get(activity);
            view = new ScrollView(activity);
            view.setVerticalScrollBarEnabled(false);
            view.setFillViewport(true);
            body = Theme.column(activity);
            int side = Theme.dp(activity, 20);
            body.setPadding(side, Theme.dp(activity, 4), side, side);
            view.addView(body);
        }

        /** Brings what is shown up to date; called after anything changes. */
        abstract void update();
    }

    static void style(EditText field, String hint) {
        Context context = field.getContext();
        float radius = Theme.dp(context, 12);
        GradientDrawable focused = Theme.round(Theme.PLUM, radius);
        focused.setStroke(Theme.dp(context, 1.5f), Theme.MARIGOLD);
        StateListDrawable box = new StateListDrawable();
        box.addState(new int[] {android.R.attr.state_focused}, focused);
        box.addState(new int[0], Theme.round(Theme.PLUM, radius));
        field.setBackground(box);
        field.setHint(hint);
        field.setHintTextColor(Theme.MUTED);
        field.setTextColor(Theme.IVORY);
        field.setTextSize(15);
        field.setSingleLine();
        field.setMinHeight(Theme.dp(context, 50));
        field.setPadding(Theme.dp(context, 14), 0, Theme.dp(context, 14), 0);
    }

    private Ui() {
    }
}
