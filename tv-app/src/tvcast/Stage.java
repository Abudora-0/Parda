package tvcast;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.View;

/**
 * Everything the TV app shows while nothing is cast: a closed curtain with the name, how to connect
 * and the pairing code. When a cast starts the curtain parts and the view gets out of the way.
 */
final class Stage extends View {
    private static final int VELVET_DARK = 0xff5e1526;
    private static final int VELVET_LIGHT = 0xffa22d45;
    private static final int INK = 0xff1c1216;
    private static final int IVORY = 0xfff6ecdd;
    private static final int MUTED = 0xffd2b9bf;
    private static final int MARIGOLD = 0xfff2a93b;
    private static final long OPEN_MS = 600;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fold = new Paint();
    private final Typeface condensed = Typeface.create("sans-serif-condensed", Typeface.BOLD);
    private final Typeface regular = Typeface.create("sans-serif", Typeface.NORMAL);
    private String heading = "";
    private String detail = "";
    private String code;
    private long openedAt;

    Stage(Context context) {
        super(context);
    }

    void show(String heading, String detail, String code) {
        this.heading = heading;
        this.detail = detail;
        this.code = code;
        openedAt = 0;
        setVisibility(VISIBLE);
        invalidate();
    }

    void open() {
        openedAt = SystemClock.uptimeMillis();
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int width = getWidth(), height = getHeight();
        float open = 0;
        if (openedAt != 0) {
            open = Math.min(1f, (SystemClock.uptimeMillis() - openedAt) / (float) OPEN_MS);
            open = open * open * (3 - 2 * open);
            if (open >= 1) {
                setVisibility(GONE);
                return;
            }
            postInvalidateOnAnimation();
        }

        float half = width / 2f;
        curtain(canvas, -half * open, half, height);
        curtain(canvas, half + half * open, half, height);
        if (open > 0) return;

        float unit = height / 20f;
        paint.setColor(INK);
        RectF panel = new RectF(half - unit * 9, unit * 3, half + unit * 9, unit * 17);
        canvas.drawRoundRect(panel, unit, unit, paint);

        mark(canvas, half - unit * 1.6f, unit * 4.2f, unit * 3.2f);
        text(canvas, "Parda", half, unit * 9.4f, unit * 1.7f, IVORY, condensed);
        text(canvas, heading, half, unit * 11.4f, unit * 1.0f, MARIGOLD, condensed);
        if (code == null) {
            text(canvas, detail, half, unit * 13.6f, unit * 0.72f, MUTED, regular);
            text(canvas, "Open Parda on your laptop or phone and pick this TV", half, unit * 15.2f,
                    unit * 0.62f, MUTED, regular);
        } else {
            text(canvas, code, half, unit * 14.4f, unit * 2.6f, IVORY, condensed);
            text(canvas, "Type this code on the device you are connecting", half, unit * 16,
                    unit * 0.62f, MUTED, regular);
        }
    }

    private void curtain(Canvas canvas, float left, float width, float height) {
        float step = width / 8;
        for (int i = 0; i < 8; i++) {
            float x = left + i * step;
            fold.setShader(new LinearGradient(x, 0, x + step, 0, new int[] {VELVET_DARK, VELVET_LIGHT, VELVET_DARK},
                    null, Shader.TileMode.CLAMP));
            canvas.drawRect(x, 0, x + step + 1, height, fold);
        }
    }

    private void mark(Canvas canvas, float x, float y, float size) {
        float s = size / 160f;
        paint.setColor(IVORY);
        canvas.drawRoundRect(new RectF(x + 4 * s, y, x + 44 * s, y + 160 * s), 12 * s, 12 * s, paint);
        canvas.drawRoundRect(new RectF(x + 4 * s, y, x + 156 * s, y + 112 * s), 30 * s, 30 * s, paint);
        paint.setColor(MARIGOLD);
        canvas.drawRoundRect(new RectF(x + 44 * s, y + 30 * s, x + 126 * s, y + 82 * s), 10 * s, 10 * s, paint);
    }

    private void text(Canvas canvas, String value, float x, float y, float size, int color, Typeface face) {
        paint.setTypeface(face);
        paint.setTextSize(size);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setColor(color);
        canvas.drawText(value, x, y, paint);
    }
}
