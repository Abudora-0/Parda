package app.parda.phone;

import android.content.Context;
import android.content.SharedPreferences;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Saved TVs and settings. */
final class Store {
    private final SharedPreferences preferences;
    final List<Tv> tvs = new ArrayList<Tv>();
    private int current;

    Store(Context context) {
        preferences = context.getSharedPreferences("parda", Context.MODE_PRIVATE);
        current = preferences.getInt("current", 0);
        try {
            JSONArray saved = new JSONArray(preferences.getString("tvs", "[]"));
            for (int i = 0; i < saved.length(); i++) {
                JSONObject tv = saved.getJSONObject(i);
                tvs.add(new Tv(tv.getInt("kind"), tv.getString("id"), tv.getString("name"), tv.getString("host"),
                        tv.getInt("port")));
            }
        } catch (JSONException e) {
            tvs.clear();
        }
        mergeSameTv();
    }

    // Older versions could save one TV twice. Its debugging entry does more, so that one stays,
    // under the name the Parda app gave.
    private void mergeSameTv() {
        Tv chosen = current();
        for (int i = 0; i < tvs.size(); i++) {
            for (int j = tvs.size() - 1; j > i; j--) {
                Tv first = tvs.get(i);
                Tv second = tvs.get(j);
                if (!first.host.equals(second.host)) continue;
                Tv keep = first.kind == Tv.ADB ? first : second;
                Tv drop = keep == first ? second : first;
                if (drop.kind == Tv.APP) keep.name = drop.name;
                if (chosen == drop) chosen = keep;
                tvs.set(i, keep);
                tvs.remove(j);
            }
        }
        current = chosen == null ? 0 : tvs.indexOf(chosen);
    }

    Tv current() {
        return current >= 0 && current < tvs.size() ? tvs.get(current) : null;
    }

    /** Makes this the TV in use, adding it or updating the saved copy. */
    Tv use(Tv tv) {
        for (int i = 0; i < tvs.size(); i++) {
            Tv saved = tvs.get(i);
            if (saved.same(tv)) {
                saved.host = tv.host;
                saved.port = tv.port;
                current = i;
                save();
                return saved;
            }
            if (saved.host.equals(tv.host)) {
                // One entry for each TV: picking its other route replaces the saved one.
                if (tv.name.equals(tv.host)) tv.name = saved.name;
                tvs.set(i, tv);
                current = i;
                save();
                return tv;
            }
        }
        tvs.add(tv);
        current = tvs.size() - 1;
        save();
        return tv;
    }

    void remove(Tv tv) {
        Tv chosen = current();
        tvs.remove(tv);
        current = chosen == tv ? 0 : tvs.indexOf(chosen);
        save();
    }

    boolean knows(Tv tv) {
        for (Tv saved : tvs) {
            if (saved.same(tv)) return true;
            // A TV saved with debugging does not also need its Parda app entry.
            if (tv.kind == Tv.APP && saved.kind == Tv.ADB && saved.host.equals(tv.host)) return true;
        }
        return false;
    }

    /** Also keeps what the connection learned about a TV: its name or new address. */
    void save() {
        JSONArray saved = new JSONArray();
        try {
            for (Tv tv : tvs) {
                saved.put(new JSONObject()
                        .put("kind", tv.kind)
                        .put("id", tv.id)
                        .put("name", tv.name)
                        .put("host", tv.host)
                        .put("port", tv.port));
            }
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        preferences.edit().putString("tvs", saved.toString()).putInt("current", current).apply();
    }

    int fps() {
        return preferences.getInt("fps", 60);
    }

    void setFps(int fps) {
        preferences.edit().putInt("fps", fps).apply();
    }

    boolean sound() {
        return preferences.getBoolean("sound", true);
    }

    void setSound(boolean sound) {
        preferences.edit().putBoolean("sound", sound).apply();
    }

    int idleMinutes() {
        return preferences.getInt("idleMinutes", 5);
    }

    void setIdleMinutes(int minutes) {
        preferences.edit().putInt("idleMinutes", minutes).apply();
    }

    /** 32 hex characters a TV app remembers this phone by. */
    String clientId() {
        String id = preferences.getString("clientId", null);
        if (id == null) {
            byte[] random = new byte[16];
            new SecureRandom().nextBytes(random);
            StringBuilder hex = new StringBuilder();
            for (byte b : random) hex.append(String.format("%02x", b));
            id = hex.toString();
            preferences.edit().putString("clientId", id).apply();
        }
        return id;
    }
}
