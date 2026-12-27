package app.parda.phone;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** The palette of windows\src\canvas.h and the few building blocks every screen uses. */
final class Theme {
    static final int INK = 0xff1c1216;       // window
    static final int PLUM = 0xff28191f;      // panels and fields
    static final int RAISED = 0xff36222b;    // buttons
    static final int HOVER = 0xff452c37;
    static final int VELVET = 0xff8e2339;    // curtain and selection
    static final int VELVET_DARK = 0xff5e1526;
    static final int VELVET_LIGHT = 0xffb0354f;
    static final int IVORY = 0xfff6ecdd;     // text
    static final int MUTED = 0xffab949a;
    static final int MARIGOLD = 0xfff2a93b;  // the main action and "lit" things
    static final int MARIGOLD_DOWN = 0xffd18f2c;
    static final int GOOD = 0xff7cc68d;
    static final int BAD = 0xffec7a6d;

    // The nearest Android has to the desktop's Bahnschrift.
    static final Typeface CONDENSED = Typeface.create("sans-serif-condensed", Typeface.NORMAL);
    static final Typeface CONDENSED_BOLD = Typeface.create("sans-serif-condensed", Typeface.BOLD);
    static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    static final Typeface LIGHT = Typeface.create("sans-serif-light", Typeface.NORMAL);

    static int dp(Context context, float value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    static GradientDrawable round(int color, float radiusPx) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(radiusPx);
        return shape;
    }

    static Drawable pressable(int normal, int pressed, float radiusPx) {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[] {android.R.attr.state_pressed}, round(pressed, radiusPx));
        states.addState(new int[0], round(normal, radiusPx));
        return states;
    }

    static Drawable icon(Context context, int resource, int tint) {
        Drawable drawable = context.getDrawable(resource).mutate();
        drawable.setTint(tint);
        return drawable;
    }

    static TextView text(Context context, CharSequence value, float sp, int color) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTextSize(sp);
        view.setTextColor(color);
        return view;
    }

    static TextView heading(Context context, String value) {
        TextView view = text(context, value, 16, IVORY);
        view.setTypeface(MEDIUM);
        return view;
    }

    static TextView button(Context context, String label, int fill, int pressed, int ink) {
        TextView view = text(context, label, 15, ink);
        view.setTypeface(MEDIUM);
        view.setGravity(Gravity.CENTER);
        view.setBackground(pressable(fill, pressed, dp(context, 12)));
        view.setMinHeight(dp(context, 48));
        view.setPadding(dp(context, 18), 0, dp(context, 18), 0);
        view.setClickable(true);
        view.setFocusable(true);
        return view;
    }

    static TextView primaryButton(Context context, String label) {
        return button(context, label, MARIGOLD, MARIGOLD_DOWN, INK);
    }

    static TextView plainButton(Context context, String label) {
        return button(context, label, RAISED, VELVET, IVORY);
    }

    static LinearLayout column(Context context) {
        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        return column;
    }

    static LinearLayout row(Context context) {
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }

    static LinearLayout.LayoutParams fill() {
        return new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    /** Full width, with a gap above. */
    static LinearLayout.LayoutParams below(View view, float gapDp) {
        LinearLayout.LayoutParams params = fill();
        params.topMargin = dp(view.getContext(), gapDp);
        return params;
    }

    /** Shares a row equally. */
    static LinearLayout.LayoutParams share() {
        return new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1);
    }

    private Theme() {
    }
}
