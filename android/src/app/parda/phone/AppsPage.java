package app.parda.phone;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;

/** The TV's apps with their own pictures. */
final class AppsPage extends Ui.Page {
    private String shown = "?";

    AppsPage(MainActivity activity) {
        super(activity);
    }

    @Override
    void update() {
        List<Link.App> apps = new ArrayList<Link.App>();
        StringBuilder signature = new StringBuilder();
        for (Link.App item : app.link.apps()) {
            // The launcher is what the Home button already does.
            if (item.component.contains("projengmenu")) continue;
            apps.add(item);
            signature.append(item.component).append(app.link.icon(item.component).exists()).append('\n');
        }
        // Rebuilding decodes every picture, so only when something is different.
        if (signature.toString().equals(shown)) return;
        shown = signature.toString();
        body.removeAllViews();
        if (apps.isEmpty()) {
            TextView empty = Theme.text(activity, "Your TV's apps show up here once it is connected.", 14,
                    Theme.MUTED);
            empty.setGravity(Gravity.CENTER);
            body.addView(empty, Theme.below(body, 48));
            return;
        }
        LinearLayout row = null;
        for (int i = 0; i < apps.size(); i++) {
            if (i % 2 == 0) {
                row = Theme.row(activity);
                row.setGravity(Gravity.TOP);
                body.addView(row, Theme.below(body, 8));
            }
            row.addView(tile(apps.get(i)), Theme.share());
        }
        // An odd last tile keeps the width of the others.
        if (apps.size() % 2 == 1) row.addView(new View(activity), Theme.share());
    }

    private View tile(final Link.App item) {
        LinearLayout tile = Theme.column(activity);
        int gap = Theme.dp(activity, 4);
        tile.setPadding(gap, gap, gap, gap);
        tile.setClickable(true);
        tile.setFocusable(true);
        tile.setContentDescription(item.label);
        tile.setBackground(Theme.pressable(0, Theme.VELVET, Theme.dp(activity, 14)));

        FrameLayout picture = new FrameLayout(activity);
        picture.setBackground(Theme.round(Theme.RAISED, Theme.dp(activity, 10)));
        picture.setClipToOutline(true);
        Bitmap image = BitmapFactory.decodeFile(app.link.icon(item.component).getPath());
        if (image == null) {
            TextView letter = Theme.text(activity, item.label.isEmpty() ? "?" : item.label.substring(0, 1), 26,
                    Theme.MUTED);
            letter.setTypeface(Theme.CONDENSED);
            letter.setGravity(Gravity.CENTER);
            picture.addView(letter);
        } else {
            ImageView view = new ImageView(activity);
            view.setImageBitmap(image);
            if (image.getWidth() > image.getHeight() * 1.3f) {
                view.setScaleType(ImageView.ScaleType.CENTER_CROP);
                picture.addView(view);
            } else {
                int size = Theme.dp(activity, 56);
                picture.addView(view, new FrameLayout.LayoutParams(size, size, Gravity.CENTER));
            }
        }
        tile.addView(picture, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                Theme.dp(activity, 92)));

        TextView label = Theme.text(activity, item.label, 12, Theme.MUTED);
        label.setGravity(Gravity.CENTER);
        label.setSingleLine();
        label.setEllipsize(TextUtils.TruncateAt.END);
        tile.addView(label, Theme.below(tile, 4));
        tile.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                app.link.launch(item.component);
                activity.toast("Opening " + item.label + " on the TV");
            }
        });
        return tile;
    }
}
