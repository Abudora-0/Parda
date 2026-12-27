package app.parda.phone;

import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.widget.TextView;
import java.util.Collections;

final class CastPage extends Ui.Page {
    private final CurtainView curtain;
    private final TextView start;
    private final TextView stop;
    private final TextView caption;
    private final Controls.Segmented speed;
    private final Controls.Toggle sound;

    CastPage(final MainActivity activity) {
        super(activity);
        curtain = new CurtainView(activity);
        body.addView(curtain, Theme.fill());

        start = Theme.primaryButton(activity, "Start casting");
        stop = Theme.button(activity, "Stop casting", Theme.VELVET_DARK, Theme.VELVET, Theme.IVORY);
        View.OnClickListener toggle = new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                activity.toggleCast();
            }
        };
        start.setOnClickListener(toggle);
        stop.setOnClickListener(toggle);
        body.addView(start, Theme.below(body, 16));
        body.addView(stop, Theme.below(body, 16));
        caption = Theme.text(activity, "", 12, Theme.MUTED);
        caption.setGravity(Gravity.CENTER);
        body.addView(caption, Theme.below(body, 8));

        speed = new Controls.Segmented(activity, new Controls.Pick() {
            @Override
            public void picked(int index) {
                app.store.setFps(index == 0 ? 60 : 30);
                update();
            }
        }, "Smooth, 60 fps", "Light, 30 fps");
        body.addView(speed, Theme.below(body, 20));

        if (Build.VERSION.SDK_INT >= 29) {
            sound = new Controls.Toggle(activity, "Phone sound on the TV");
            sound.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    activity.toggleSound();
                }
            });
            body.addView(sound, Theme.below(body, 12));
        } else {
            sound = null;
            body.addView(Theme.text(activity, "Sending the phone's sound needs Android 10 or newer.", 13,
                    Theme.MUTED), Theme.below(body, 16));
        }

        body.addView(Theme.text(activity, "Turn the phone sideways to fill the TV. Videos from Netflix and similar "
                + "apps show black.", 12, Theme.MUTED), Theme.below(body, 16));
    }

    @Override
    void update() {
        Caster caster = app.caster;
        boolean casting = caster != null;
        curtain.show(casting, app.link.state() == Link.State.CONNECTED,
                casting ? caster.stats() : new Caster.Stats(),
                casting ? caster.delays() : Collections.<Integer>emptyList());
        start.setVisibility(casting ? View.GONE : View.VISIBLE);
        stop.setVisibility(casting ? View.VISIBLE : View.GONE);
        caption.setText(casting ? "The notification stops it from any app" : "Shows this phone's screen on the TV");
        speed.choose(app.store.fps() == 60 ? 0 : 1);
        if (sound != null) sound.set(app.store.sound());
    }
}
