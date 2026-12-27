package app.parda.phone;

import android.content.Context;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.KeyEvent;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputConnectionWrapper;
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
                clearing = true;
                setText("");
                sent = "";
                clearing = false;
                return true;
            }
        });
    }

    // Keyboards rewrite words as well as adding letters, so send whatever differs from last time.
    private void sendChange(String now) {
        int same = 0;
        while (same < sent.length() && same < now.length() && sent.charAt(same) == now.charAt(same)) same++;
        if (same > 0 && Character.isHighSurrogate(sent.charAt(same - 1))) same--;
        for (int i = sent.codePointCount(same, sent.length()); i > 0; i--) link.press(Key.DELETE);
        if (now.length() > same) link.text(now.substring(same));
        sent = now;
    }

    // With nothing left in the box, backspace still has to reach the TV.
    @Override
    public boolean onKeyDown(int code, KeyEvent event) {
        if (code == KeyEvent.KEYCODE_DEL && length() == 0) {
            link.press(Key.DELETE);
            return true;
        }
        return super.onKeyDown(code, event);
    }

    @Override
    public InputConnection onCreateInputConnection(EditorInfo attributes) {
        InputConnection connection = super.onCreateInputConnection(attributes);
        if (connection == null) return null;
        return new InputConnectionWrapper(connection, true) {
            @Override
            public boolean deleteSurroundingText(int before, int after) {
                if (before > 0 && length() == 0) link.press(Key.DELETE);
                return super.deleteSurroundingText(before, after);
            }
        };
    }
}
