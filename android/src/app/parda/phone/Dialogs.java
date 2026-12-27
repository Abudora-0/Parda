package app.parda.phone;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.drawable.ColorDrawable;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/** The two questions the app asks, in its own colours. */
final class Dialogs {
    /** The 4 digit code shown by the TV app. */
    static final class Code {
        private final Dialog dialog;
        private final TextView message;
        private final EditText field;
        private int asked;

        Code(Activity activity, final Link link) {
            LinearLayout panel = panel(activity);
            panel.addView(title(activity, "Type the code on your TV"));
            message = Theme.text(activity, "", 13, Theme.MUTED);
            panel.addView(message, Theme.below(panel, 6));
            field = new EditText(activity);
            Ui.style(field, "");
            field.setInputType(InputType.TYPE_CLASS_NUMBER);
            field.setFilters(new InputFilter[] {new InputFilter.LengthFilter(4)});
            field.setTextSize(30);
            field.setTypeface(Theme.CONDENSED);
            field.setLetterSpacing(0.5f);
            field.setGravity(Gravity.CENTER);
            field.addTextChangedListener(new TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence text, int start, int count, int after) {
                }

                @Override
                public void onTextChanged(CharSequence text, int start, int before, int count) {
                }

                @Override
                public void afterTextChanged(Editable text) {
                    if (text.length() == 4) link.submitCode(text.toString());
                }
            });
            panel.addView(field, Theme.below(panel, 14));
            TextView cancel = Theme.plainButton(activity, "Cancel");
            panel.addView(cancel, Theme.below(panel, 12));

            dialog = dialog(activity, panel);
            View.OnClickListener giveUp = new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    link.cancel();
                    dialog.dismiss();
                }
            };
            cancel.setOnClickListener(giveUp);
            dialog.setCancelable(false);
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        }

        /** Shows it, saying so if the last code was wrong. */
        void ask(int request) {
            if (dialog.isShowing() && request == asked) return;
            asked = request;
            message.setText(request > 1 ? "That was not the code. Try again." : "4 digits, shown on the TV screen.");
            message.setTextColor(request > 1 ? Theme.BAD : Theme.MUTED);
            field.setText("");
            if (!dialog.isShowing()) {
                dialog.show();
                field.requestFocus();
            }
        }

        void dismiss() {
            if (dialog.isShowing()) dialog.dismiss();
        }
    }

    static void confirm(Activity activity, String question, String detail, String yes, final Runnable action) {
        LinearLayout panel = panel(activity);
        panel.addView(title(activity, question));
        panel.addView(Theme.text(activity, detail, 13, Theme.MUTED), Theme.below(panel, 6));
        LinearLayout buttons = Theme.row(activity);
        TextView keep = Theme.plainButton(activity, "Cancel");
        TextView confirm = Theme.button(activity, yes, Theme.VELVET, Theme.VELVET_DARK, Theme.IVORY);
        buttons.addView(keep, Theme.share());
        LinearLayout.LayoutParams second = Theme.share();
        second.leftMargin = Theme.dp(activity, 8);
        buttons.addView(confirm, second);
        panel.addView(buttons, Theme.below(panel, 18));
        final Dialog dialog = dialog(activity, panel);
        keep.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                dialog.dismiss();
            }
        });
        confirm.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                dialog.dismiss();
                action.run();
            }
        });
        dialog.show();
    }

    private static LinearLayout panel(Activity activity) {
        LinearLayout panel = Theme.column(activity);
        panel.setBackground(Theme.round(Theme.PLUM, Theme.dp(activity, 20)));
        int inset = Theme.dp(activity, 20);
        panel.setPadding(inset, inset, inset, inset);
        return panel;
    }

    private static TextView title(Activity activity, String text) {
        TextView title = Theme.text(activity, text, 18, Theme.IVORY);
        title.setTypeface(Theme.MEDIUM);
        return title;
    }

    private static Dialog dialog(Activity activity, View content) {
        Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(content, new ViewGroup.LayoutParams(Theme.dp(activity, 300),
                ViewGroup.LayoutParams.WRAP_CONTENT));
        dialog.getWindow().setBackgroundDrawable(new ColorDrawable(0));
        return dialog;
    }

    private Dialogs() {
    }
}
