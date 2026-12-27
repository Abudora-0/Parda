package app.parda.phone;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;
import java.util.List;

/**
 * The stage on the Cast page: a curtain that is closed until the phone is on the TV, with the
 * delay, frame rate and bit rate behind it.
 */
final class CurtainView extends View {
    private static final int FOLDS = 5;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fold = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix placed = new Matrix();
    private final Path frame = new Path();
    private final RectF screen = new RectF();
    private LinearGradient shading;
    private float open;
    private float target;
    private ValueAnimator animator;

    private boolean casting;
    private boolean connected;
    private Caster.Stats stats;
    private List<Integer> delays;

    CurtainView(Context context) {
        super(context);
    }

    void show(boolean casting, boolean connected, Caster.Stats stats, List<Integer> delays) {
        this.casting = casting;
        this.connected = connected;
        this.stats = stats;
        this.delays = delays;
        setContentDescription(casting && connected ? "This phone is on the TV" : "Not on the TV");
        float next = casting && connected ? 1 : 0;
        if (next != target) {
            target = next;
            if (animator != null) animator.cancel();
            animator = ValueAnimator.ofFloat(open, target).setDuration(700);
            animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(ValueAnimator animation) {
                    open = (Float) animation.getAnimatedValue();
                    invalidate();
                }
            });
            animator.start();
        }
        invalidate();
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        setMeasuredDimension(width, width * 10 / 16);
    }

    private float px(float dp) {
        return dp * getResources().getDisplayMetrics().density;
    }

    @Override
    protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        screen.set(0, 0, width, height);
        frame.rewind();
        frame.addRoundRect(screen, px(16), px(16), Path.Direction.CW);
        shading = new LinearGradient(0, 0, 1, 0,
                new int[] {Theme.VELVET_DARK, Theme.VELVET_LIGHT, Theme.VELVET_DARK},
                new float[] {0, 0.55f, 1}, Shader.TileMode.CLAMP);
        fold.setShader(shading);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float width = getWidth();
        float height = getHeight();
        canvas.save();
        canvas.clipPath(frame);
        canvas.drawColor(0xff25151c);
        if (casting && connected) {
            drawStats(canvas, width, height);
        } else if (casting) {
            text(canvas, "Waiting for the TV", width / 2, height / 2, 16, Theme.IVORY, Paint.Align.CENTER);
        }
        float half = width / 2;
        float side = half + (width * 0.06f - half) * open;
        pleats(canvas, 0, side, height);
        pleats(canvas, width - side, side, height);
        if (open < 0.02f) {
            paint.setColor(0xff2a0810);
            canvas.drawRect(half - px(1.5f), 0, half + px(1.5f), height, paint);
        }
        // Scalloped valance across the top.
        paint.setColor(Theme.VELVET_DARK);
        canvas.drawRect(0, 0, width, px(14), paint);
        float scallop = width / 10;
        for (int i = 0; i < 10; i++) canvas.drawCircle((i + 0.5f) * scallop, px(10), scallop * 0.52f, paint);
        paint.setColor(0xff3f0d19);
        canvas.drawRect(0, 0, width, px(6), paint);
        canvas.restore();
    }

    private void pleats(Canvas canvas, float left, float width, float height) {
        float each = width / FOLDS;
        for (int i = 0; i < FOLDS; i++) {
            placed.setScale(each, 1);
            placed.postTranslate(left + i * each, 0);
            shading.setLocalMatrix(placed);
            // Overlap by a hair so no seam shows between folds.
            canvas.drawRect(left + i * each, 0, left + (i + 1) * each + 1, height, fold);
        }
    }

    private void drawStats(Canvas canvas, float width, float height) {
        float left = width * 0.12f;
        float right = width * 0.88f;
        String delay = stats.latencyMs > 0 ? String.valueOf(stats.latencyMs) : "--";
        paint.setTypeface(Theme.LIGHT);
        paint.setTextSize(px(46));
        float after = left + paint.measureText(delay) + px(6);
        text(canvas, delay, left, height * 0.42f, 46, Theme.IVORY, Paint.Align.LEFT);
        paint.setTypeface(null);
        text(canvas, "ms delay", after, height * 0.42f, 12, Theme.MUTED, Paint.Align.LEFT);
        text(canvas, stats.fps + " fps", right, height * 0.32f, 16, Theme.IVORY, Paint.Align.RIGHT);
        text(canvas, String.format("%.1f Mbit/s", stats.kbps / 1000.0), right, height * 0.44f, 14, Theme.MUTED,
                Paint.Align.RIGHT);

        float bottom = height * 0.78f;
        float top = height * 0.54f;
        paint.setColor(Theme.HOVER);
        canvas.drawRect(left, bottom, right, bottom + px(1), paint);
        if (delays.size() > 1) {
            float highest = 100;
            for (int ms : delays) highest = Math.max(highest, ms * 1.15f);
            float step = (right - left) / 59;
            paint.setColor(Theme.MARIGOLD);
            paint.setStrokeWidth(px(2));
            for (int i = 1; i < delays.size(); i++) {
                canvas.drawLine(left + (i - 1) * step, bottom - (bottom - top) * delays.get(i - 1) / highest,
                        left + i * step, bottom - (bottom - top) * delays.get(i) / highest, paint);
            }
        }
        text(canvas, stats.fps == 0 && stats.latencyMs == 0 ? "The picture is still"
                : "Delay over the last two minutes", left, height * 0.89f, 11, Theme.MUTED, Paint.Align.LEFT);
    }

    private void text(Canvas canvas, String value, float x, float y, float sp, int color, Paint.Align align) {
        paint.setColor(color);
        paint.setTextSize(px(sp));
        paint.setTextAlign(align);
        canvas.drawText(value, x, y, paint);
    }
}
