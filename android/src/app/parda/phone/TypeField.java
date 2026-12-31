package app.parda.phone;

import android.content.Context;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.KeyEvent;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.TextView;

/** Text typed here appears on the TV as it is typed. */
final class TypeField extends EditText {
    private final Link link;
    private String sent = "";
    private boolean clearing;

    TypeField(Context context, Link link) {
        super(context);
        this.link = link;
        Ui.style(this, "Tap here, then type");
        setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        setImeOptions(EditorInfo.IME_ACTION_SEND | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence text, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence text, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable text) {
                if (!clearing) sendChange(text.toString());
            }
        });
        setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView view, int action, KeyEvent event) {
                if (event != null && event.getAction() != KeyEvent.ACTION_DOWN) return true;
                TypeField.this.link.press(Key.ENTER);
                forget();
                return true;
            }
        });
    }

    /** Empties the box and leaves the TV's text as it is. */
    void forget() {
        clearing = true;
        setText("");
        sent = "";
        clearing = false;
    }

    // Keyboards rewrite words as well as adding letters, so send whatever differs from last time.
    // Only what was typed here can be deleted: more would mean Back to some TV apps.
    private void sendChange(String typed) {
        // A leading space would pause the video.
        String now = typed.replaceFirst("^ +", "");
        int same = 0;
        while (same < sent.length() && same < now.length() && sent.charAt(same) == now.charAt(same)) same++;
        if (same > 0 && Character.isHighSurrogate(sent.charAt(same - 1))) same--;
        for (int i = sent.codePointCount(same, sent.length()); i > 0; i--) link.press(Key.DELETE);
        if (now.length() > same) link.text(now.substring(same));
        sent = now;
    }
}
