package com.usama.echo;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Every YouTube download and how it's going (like Chrome's Downloads). Kept after Echo closes. */
final class Downloads {
    static final int WAITING = 0, RUNNING = 1, DONE = 2, FAILED = 3;

    static final class D {
        String id, videoId, title, step = "Waiting…", uri, error;
        boolean audio;
        long done, total, time;
        int state;
        volatile boolean cancel;
    }

    /** True while the download service is alive; anything "running" without it was cut off. */
    static volatile boolean serviceAlive;
    private static List<D> list;
    private static long lastSave;

    private Downloads() {}

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences("downloads", Context.MODE_PRIVATE);
    }

    static synchronized List<D> all(Context c) {
        if (list == null) {
            list = new ArrayList<>();
            try {
                JSONArray a = new JSONArray(prefs(c).getString("list", "[]"));
                for (int i = 0; i < a.length(); i++) {
                    JSONObject o = a.getJSONObject(i);
                    D d = new D();
                    d.id = o.optString("id");
                    d.videoId = o.optString("videoId", null);
                    d.title = o.optString("title");
                    d.step = o.optString("step");
                    d.uri = o.optString("uri", null);
                    d.error = o.optString("error", null);
                    d.audio = o.optBoolean("audio");
                    d.done = o.optLong("done");
                    d.total = o.optLong("total");
                    d.time = o.optLong("time");
                    d.state = o.optInt("state");
                    list.add(d);
                }
            } catch (Exception e) { /* start fresh */ }
        }
        if (!serviceAlive) { // Echo or the phone stopped it part-way: say so instead of showing it stuck
            boolean changed = false;
            long now = System.currentTimeMillis();
            for (D d : list) {
                if (d.state == RUNNING || (d.state == WAITING && now - d.time > 15000)) {
                    d.state = FAILED;
                    d.error = "Stopped before it finished (the internet dropped or Android closed Echo). Tap to try again.";
                    changed = true;
                }
            }
            if (changed) save(c, true);
        }
        return new ArrayList<>(list);
    }

    static synchronized D add(Context c, String videoId, String title, boolean audio) {
        all(c);
        D d = new D();
        d.id = Long.toString(System.currentTimeMillis()) + (int) (Math.random() * 1000);
        d.videoId = videoId;
        d.title = title;
        d.audio = audio;
        d.time = System.currentTimeMillis();
        d.state = WAITING;
        list.add(0, d);
        while (list.size() > 100) list.remove(list.size() - 1);
        save(c, true);
        return d;
    }

    static synchronized D get(Context c, String id) {
        all(c);
        for (D d : list) if (d.id.equals(id)) return d;
        return null;
    }

    static synchronized void progress(Context c, String id, String step, long done, long total) {
        D d = get(c, id);
        if (d == null) return;
        d.state = RUNNING;
        d.step = step;
        d.done = done;
        d.total = total;
        save(c, false);
    }

    static synchronized void finish(Context c, String id, String uri, String error) {
        D d = get(c, id);
        if (d == null) return;
        d.state = error == null ? DONE : FAILED;
        d.uri = uri;
        d.error = error;
        save(c, true);
    }

    static synchronized void remove(Context c, D d) {
        all(c);
        list.removeIf(x -> x.id.equals(d.id));
        save(c, true);
    }

    static synchronized void clearFinished(Context c) {
        all(c);
        list.removeIf(x -> x.state == DONE || x.state == FAILED);
        save(c, true);
    }

    static synchronized int active(Context c) {
        int n = 0;
        for (D d : all(c)) if (d.state == WAITING || d.state == RUNNING) n++;
        return n;
    }

    private static void save(Context c, boolean now) {
        long t = System.currentTimeMillis();
        if (!now && t - lastSave < 3000) return;
        lastSave = t;
        JSONArray a = new JSONArray();
        try {
            for (D d : list) {
                JSONObject o = new JSONObject();
                o.put("id", d.id).put("videoId", d.videoId).put("title", d.title).put("step", d.step)
                        .put("uri", d.uri).put("error", d.error).put("audio", d.audio).put("done", d.done)
                        .put("total", d.total).put("time", d.time).put("state", d.state);
                a.put(o);
            }
        } catch (Exception e) { return; }
        prefs(c).edit().putString("list", a.toString()).apply();
    }
}
