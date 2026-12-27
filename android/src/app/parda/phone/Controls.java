package app.parda.phone;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** The drawn controls, so nothing on screen is a stock Android widget. */
final class Controls {
    /** Where remote keys go: down when a finger lands, up when it lifts, so holding one repeats. */
    interface Keys {
        void down(int code);
        void up(int code);
    }

    interface Pick {
        void picked(int index);
    }

    /** A view made of one or more remote keys, told apart by where the finger lands. */
    abstract static class KeyView extends View {
        final Keys keys;
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        int held;

        KeyView(Context context, Keys keys) {
            super(context);
            this.keys = keys;
            setClickable(true);
        }

        /** The key under the point, or 0. */
        abstract int keyAt(float x, float y);

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    int code = keyAt(event.getX(), event.getY());
                    if (code == 0) return false;
                    held = code;
                    // A held key must not turn into a scroll when the finger drifts.
                    getParent().requestDisallowInterceptTouchEvent(true);
                    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                    keys.down(code);
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    release();
                    break;
                default:
                    return true;
            }
            invalidate();
            return true;
        }

        private void release() {
            if (held != 0) keys.up(held);
            held = 0;
        }

        @Override
        protected void onDetachedFromWindow() {
            release();
            super.onDetachedFromWindow();
        }

        void icon(Canvas canvas, int resource, float x, float y, float sizeDp, int tint) {
            Drawable drawable = Theme.icon(getContext(), resource, tint);
            int half = Theme.dp(getContext(), sizeDp) / 2;
            drawable.setBounds((int) x - half, (int) y - half, (int) x + half, (int) y + half);
            drawable.draw(canvas);
        }

        float px(float dp) {
            return dp * getResources().getDisplayMetrics().density;
        }
    }

    /** A round remote button with a caption under it. */
    static final class Round extends KeyView {
        private final int code;
        private final int resource;
        private final String caption;

        Round(Context context, Keys keys, int code, int resource, String caption) {
            super(context, keys);
            this.code = code;
            this.resource = resource;
            this.caption = caption;
            setContentDescription(caption);
        }

        @Override
        int keyAt(float x, float y) {
            return y <= px(66) && Math.abs(x - getWidth() / 2f) <= px(40) ? code : 0;
        }

        @Override
        public boolean performClick() {
            keys.down(code);
            keys.up(code);
            return super.performClick();
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            setMeasuredDimension(resolveSize((int) px(84), widthSpec), (int) px(86));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float x = getWidth() / 2f;
            paint.setColor(held != 0 ? Theme.VELVET : Theme.RAISED);
            canvas.drawCircle(x, px(32), px(30), paint);
            icon(canvas, resource, x, px(32), 24, Theme.IVORY);
            paint.setColor(Theme.MUTED);
            paint.setTextSize(px(12));
            paint.setTextAlign(Paint.Align.CENTER);
            canvas.drawText(caption, x, px(79), paint);
        }
    }

    /** The round pad: four arrows in a ring around OK. */
    static final class Pad extends KeyView {
        private static final int[] CODES = {Key.RIGHT, Key.DOWN, Key.LEFT, Key.UP};
        private static final int[] ICONS = {R.drawable.ic_right, R.drawable.ic_down, R.drawable.ic_left,
                R.drawable.ic_up};
        private final Path slice = new Path();
        private final RectF outer = new RectF();
        private final RectF inner = new RectF();

        Pad(Context context, Keys keys) {
            super(context, keys);
            setContentDescription("Direction pad");
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            int size = Math.min(MeasureSpec.getSize(widthSpec), (int) px(264));
            setMeasuredDimension(MeasureSpec.getSize(widthSpec), size);
        }

        private float radius() {
            return Math.min(getWidth(), getHeight()) / 2f;
        }

        @Override
        int keyAt(float x, float y) {
            float dx = x - getWidth() / 2f;
            float dy = y - getHeight() / 2f;
            double distance = Math.hypot(dx, dy);
            if (distance <= radius() * 0.44f) return Key.OK;
            if (distance > radius() * 1.04f) return 0;
            double degrees = (Math.toDegrees(Math.atan2(dy, dx)) + 405) % 360;
            return CODES[(int) (degrees / 90)];
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float cx = getWidth() / 2f;
            float cy = getHeight() / 2f;
            float big = radius();
            float small = big * 0.48f;
            outer.set(cx - big, cy - big, cx + big, cy + big);
            inner.set(cx - small, cy - small, cx + small, cy + small);
            for (int i = 0; i < CODES.length; i++) {
                float from = i * 90 - 43.5f;
                slice.rewind();
                slice.arcTo(outer, from, 87, true);
                slice.arcTo(inner, from + 87, -87);
                slice.close();
                paint.setColor(held == CODES[i] ? Theme.VELVET : Theme.RAISED);
                canvas.drawPath(slice, paint);
                double angle = Math.toRadians(i * 90);
                float at = big * 0.74f;
                icon(canvas, ICONS[i], cx + (float) Math.cos(angle) * at, cy + (float) Math.sin(angle) * at, 26,
                        Theme.IVORY);
            }
            paint.setColor(held == Key.OK ? Theme.MARIGOLD_DOWN : Theme.MARIGOLD);
            canvas.drawCircle(cx, cy, big * 0.41f, paint);
            paint.setColor(Theme.INK);
            paint.setTypeface(Theme.MEDIUM);
            paint.setTextSize(px(20));
            paint.setTextAlign(Paint.Align.CENTER);
            canvas.drawText("OK", cx, cy - (paint.ascent() + paint.descent()) / 2, paint);
        }
    }

    /** Volume: the two halves of one pill. */
    static final class Rocker extends KeyView {
        private final RectF pill = new RectF();

        Rocker(Context context, Keys keys) {
            super(context, keys);
            setContentDescription("Volume");
        }

        @Override
        int keyAt(float x, float y) {
            if (y > px(64)) return 0;
            if (x < getWidth() * 0.4f) return Key.VOLUME_DOWN;
            return x > getWidth() * 0.6f ? Key.VOLUME_UP : 0;
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            setMeasuredDimension(resolveSize((int) px(180), widthSpec), (int) px(86));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float width = getWidth();
            pill.set(px(4), px(5), width - px(4), px(59));
            paint.setColor(Theme.RAISED);
            canvas.drawRoundRect(pill, px(27), px(27), paint);
            if (held != 0) {
                canvas.save();
                canvas.clipRect(held == Key.VOLUME_DOWN ? 0 : width * 0.6f, 0,
                        held == Key.VOLUME_DOWN ? width * 0.4f : width, getHeight());
                paint.setColor(Theme.VELVET);
                canvas.drawRoundRect(pill, px(27), px(27), paint);
                canvas.restore();
            }
            icon(canvas, R.drawable.ic_minus, width * 0.2f, px(32), 24, Theme.IVORY);
            icon(canvas, R.drawable.ic_plus, width * 0.8f, px(32), 24, Theme.IVORY);
            icon(canvas, R.drawable.ic_volume, width / 2, px(32), 22, Theme.MUTED);
            paint.setColor(Theme.MUTED);
            paint.setTextSize(px(12));
            paint.setTextAlign(Paint.Align.CENTER);
            canvas.drawText("Volume", width / 2, px(79), paint);
        }
    }

    /** A row of choices with one lit. */
    static final class Segmented extends LinearLayout {
        private final TextView[] options;

        Segmented(Context context, final Pick pick, String... labels) {
            super(context);
            int inset = Theme.dp(context, 3);
            setPadding(inset, inset, inset, inset);
            setBackground(Theme.round(Theme.PLUM, Theme.dp(context, 12)));
            options = new TextView[labels.length];
            for (int i = 0; i < labels.length; i++) {
                final int index = i;
                TextView option = Theme.text(context, labels[i], 13, Theme.MUTED);
                option.setGravity(Gravity.CENTER);
                option.setOnClickListener(new OnClickListener() {
                    @Override
                    public void onClick(View view) {
                        pick.picked(index);
                    }
                });
                options[i] = option;
                addView(option, new LayoutParams(0, Theme.dp(context, 40), 1));
            }
        }

        void choose(int chosen) {
            for (int i = 0; i < options.length; i++) {
                options[i].setTextColor(i == chosen ? Theme.IVORY : Theme.MUTED);
                options[i].setSelected(i == chosen);
                options[i].setBackground(i == chosen ? Theme.round(Theme.VELVET, Theme.dp(getContext(), 9)) : null);
            }
        }
    }

    /** A labelled on/off switch; the whole row is the target. */
    static final class Toggle extends LinearLayout {
        private boolean on;
        private final View track;

        Toggle(Context context, String label) {
            super(context);
            setGravity(Gravity.CENTER_VERTICAL);
            setMinimumHeight(Theme.dp(context, 48));
            setClickable(true);
            setFocusable(true);
            addView(Theme.text(context, label, 15, Theme.IVORY), new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
            track = new View(context) {
                private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
                private final RectF bounds = new RectF();

                @Override
                protected void onDraw(Canvas canvas) {
                    float half = getHeight() / 2f;
                    bounds.set(0, 0, getWidth(), getHeight());
                    paint.setColor(on ? Theme.MARIGOLD : Theme.RAISED);
                    canvas.drawRoundRect(bounds, half, half, paint);
                    paint.setColor(on ? Theme.INK : Theme.MUTED);
                    canvas.drawCircle(on ? getWidth() - half : half, half, half * 0.64f, paint);
                }
            };
            addView(track, new LayoutParams(Theme.dp(context, 48), Theme.dp(context, 26)));
        }

        void set(boolean value) {
            on = value;
            setContentDescription(value ? "On" : "Off");
            track.invalidate();
        }
    }

    private Controls() {
    }
}
