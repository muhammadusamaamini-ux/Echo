package com.usama.echo;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;

import java.util.ArrayList;
import java.util.List;

/**
 * "Last played": what was playing, where in the song, and the rest of the queue. Saved every few seconds, so when
 * Android closes Echo in the background (e.g. while you watch Instagram reels), Echo opens with it ready to carry on.
 */
final class Resume {
    private Resume() {}
    private static boolean restored, hadItems;

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences("resume", Context.MODE_PRIVATE);
    }

    static void save(Context c, Player p) {
        int n = p.getMediaItemCount();
        if (n == 0) { // the queue was there and now it's gone: you closed the player yourself
            if (hadItems) prefs(c).edit().clear().apply();
            hadItems = false;
            return;
        }
        hadItems = true;
        StringBuilder ids = new StringBuilder();
        int from = Math.max(0, p.getCurrentMediaItemIndex() - 200), to = Math.min(n, from + 500);
        for (int i = from; i < to; i++) {
            if (ids.length() > 0) ids.append('\n');
            ids.append(p.getMediaItemAt(i).mediaId);
        }
        MediaItem cur = p.getCurrentMediaItem();
        prefs(c).edit()
                .putString("ids", ids.toString())
                .putInt("index", p.getCurrentMediaItemIndex() - from)
                .putLong("pos", Math.max(0, p.getCurrentPosition()))
                .putBoolean("shuffle", p.getShuffleModeEnabled())
                .putInt("repeat", p.getRepeatMode())
                .putString("title", cur != null && cur.mediaMetadata.title != null ? cur.mediaMetadata.title.toString() : "")
                .putLong("when", System.currentTimeMillis())
                .apply();
    }

    /** The last song (title and where you were), or null. */
    static String[] last(Context c) {
        SharedPreferences s = prefs(c);
        if (!s.contains("ids")) return null;
        return new String[]{s.getString("title", ""), Ui.time(s.getLong("pos", 0))};
    }

    /** Puts the last queue back in the player, paused at the same spot (only if the player is empty). */
    static void restore(Context c, Player p, boolean play) {
        if (p.getMediaItemCount() > 0) { restored = true; if (play) p.play(); return; }
        SharedPreferences s = prefs(c);
        String ids = s.getString("ids", null);
        if (ids == null) return;
        Library lib = Library.get(c);
        List<MediaItem> items = new ArrayList<>();
        int index = s.getInt("index", 0), start = 0;
        String[] parts = ids.split("\n");
        for (int i = 0; i < parts.length; i++) {
            Library.Song song = lib.song(parts[i]);
            if (song == null) continue;
            if (i == index) start = items.size();
            items.add(Library.item(song));
        }
        if (items.isEmpty()) return;
        restored = true;
        p.setShuffleModeEnabled(s.getBoolean("shuffle", false));
        p.setRepeatMode(s.getInt("repeat", Player.REPEAT_MODE_OFF));
        p.setMediaItems(items, start, s.getLong("pos", 0));
        p.prepare();
        if (play) p.play();
    }

    /** Once per launch: bring the last song back into the mini player, paused. */
    static void restoreOnce(Context c, Player p) {
        if (restored) return;
        restored = true;
        restore(c, p, false);
    }
}
