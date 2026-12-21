package com.usama.echo;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.DateFormat;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;

/**
 * The gallery tabs on the main screen: Photos (everything by day, like a phone's gallery), Albums (folders of
 * photos and videos) and More (editors, collage, Bin, settings). Music is the existing Echo screen.
 */
final class GalleryPages {
    static final int REQ_MEDIA = 77, REQ_PICK_PHOTO = 78;
    private static final int COLS = 4;

    interface Host {
        void openMusic(int chip);   // the Music tab (and one of its chips)
        void showSettingsMenu(View anchor);
    }

    private final Activity a;
    private final Host host;
    private List<Photos.Folder> folders = new ArrayList<>();
    private List<Photos.Photo> all = new ArrayList<>();
    private boolean cameraOnly;
    private long loadedAt;
    private boolean loading;

    // Photos tab
    private final List<Object> rows = new ArrayList<>(); // a day's title (String) or a row of up to 4 items (Photo[])
    private List<Photos.Photo> shownList = new ArrayList<>();
    private BaseAdapter timelineAdapter;
    private TextView photosStatus;
    private TextView chipCamera, chipAll;
    // Albums tab
    private BaseAdapter albumsAdapter;
    private TextView albumsStatus;

    GalleryPages(Activity a, Host host) {
        this.a = a;
        this.host = host;
        cameraOnly = prefs().getBoolean("cameraOnly", true);
    }

    private SharedPreferences prefs() { return a.getSharedPreferences("gallery", Activity.MODE_PRIVATE); }

    /** Which tab Echo opens on: 0 Photos, 1 Albums, 2 Music. */
    static int startTab(Activity a) { return a.getSharedPreferences("gallery", Activity.MODE_PRIVATE).getInt("startTab", 0); }

    // ---------- loading ----------
    void load(boolean force) {
        if (loading || (!force && System.currentTimeMillis() - loadedAt < 20_000)) return;
        String[] perms = Build.VERSION.SDK_INT >= 33 ? new String[]{Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO}
                : new String[]{Manifest.permission.READ_EXTERNAL_STORAGE};
        for (String p : perms) if (a.checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) {
            setStatus("Echo needs permission to show your photos and videos. Tap here to allow.");
            View.OnClickListener ask = v -> a.requestPermissions(perms, REQ_MEDIA);
            photosStatus.setOnClickListener(ask);
            albumsStatus.setOnClickListener(ask);
            a.requestPermissions(perms, REQ_MEDIA);
            return;
        }
        photosStatus.setOnClickListener(null);
        albumsStatus.setOnClickListener(null);
        loading = true;
        if (all.isEmpty()) setStatus("Looking for photos and videos…");
        new Thread(() -> {
            List<Photos.Folder> found = Photos.scan(a);
            a.runOnUiThread(() -> {
                loading = false;
                loadedAt = System.currentTimeMillis();
                folders = found;
                all = Photos.all(found);
                buildTimeline();
                sortAlbums();
                albumsAdapter.notifyDataSetChanged();
                int nv = Photos.countVideos(all);
                albumsStatus.setText(folders.isEmpty() ? "No photos or videos found." : folders.size() + (folders.size() == 1 ? " album" : " albums")
                        + " · " + (all.size() - nv) + " photos · " + nv + " videos");
            });
        }).start();
    }

    void permissionResult(int[] res) {
        boolean ok = res.length > 0;
        for (int r : res) ok &= r == PackageManager.PERMISSION_GRANTED;
        if (ok) load(true);
    }

    private void setStatus(String s) {
        photosStatus.setText(s);
        albumsStatus.setText(s);
    }

    // ---------- Photos: everything by day ----------
    View photosPage() {
        LinearLayout col = Ui.column(a);
        LinearLayout head = Ui.row(a);
        head.setPadding(Ui.dp(a, 20), Ui.dp(a, 18), Ui.dp(a, 8), Ui.dp(a, 4));
        TextView title = Ui.line(a, "Photos", 26, Ui.TEXT, true);
        Ui.gradientText(title);
        head.addView(title, Ui.weight());
        android.widget.ImageButton more = Ui.icon(a, R.drawable.ic_more, 44, Ui.TEXT);
        more.setOnClickListener(host::showSettingsMenu);
        head.addView(more);
        col.addView(head);
        LinearLayout chips = Ui.row(a);
        chips.setPadding(Ui.dp(a, 16), Ui.dp(a, 4), Ui.dp(a, 16), Ui.dp(a, 4));
        chipCamera = Ui.pill(a, "Camera", cameraOnly);
        chipAll = Ui.pill(a, "All photos & videos", !cameraOnly);
        chipCamera.setOnClickListener(v -> setCamera(true));
        chipAll.setOnClickListener(v -> setCamera(false));
        chips.addView(chipCamera);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Ui.dp(a, 8);
        chips.addView(chipAll, lp);
        HorizontalScrollView hs = new HorizontalScrollView(a);
        hs.setHorizontalScrollBarEnabled(false);
        hs.addView(chips);
        col.addView(hs);
        photosStatus = Ui.text(a, "", 13, Ui.SUB, false);
        photosStatus.setPadding(Ui.dp(a, 20), Ui.dp(a, 4), Ui.dp(a, 20), Ui.dp(a, 6));
        col.addView(photosStatus);
        ListView list = new ListView(a);
        list.setDivider(null);
        list.setSelector(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        list.setPadding(Ui.dp(a, 4), 0, Ui.dp(a, 4), Ui.dp(a, 12));
        list.setClipToPadding(false);
        timelineAdapter = new BaseAdapter() {
            @Override public int getCount() { return rows.size(); }
            @Override public Object getItem(int i) { return rows.get(i); }
            @Override public long getItemId(int i) { return i; }
            @Override public int getViewTypeCount() { return 2; }
            @Override public int getItemViewType(int i) { return rows.get(i) instanceof String ? 0 : 1; }

            @Override
            public View getView(int i, View convert, ViewGroup parent) {
                Object r = rows.get(i);
                if (r instanceof String) {
                    TextView t = Ui.text(a, (String) r, 15, Ui.TEXT, true);
                    t.setPadding(Ui.dp(a, 14), Ui.dp(a, 16), Ui.dp(a, 14), Ui.dp(a, 6));
                    return t;
                }
                return thumbRow((Photos.Photo[]) r);
            }
        };
        list.setAdapter(timelineAdapter);
        col.addView(list, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        return col;
    }

    private void setCamera(boolean on) {
        cameraOnly = on;
        prefs().edit().putBoolean("cameraOnly", on).apply();
        chipCamera.setTextColor(on ? Ui.TEXT : Ui.SUB);
        chipCamera.setBackground(on ? Ui.accentGrad(Ui.dp(a, 20)) : Ui.glass(a, 20));
        chipAll.setTextColor(!on ? Ui.TEXT : Ui.SUB);
        chipAll.setBackground(!on ? Ui.accentGrad(Ui.dp(a, 20)) : Ui.glass(a, 20));
        buildTimeline();
    }

    private void buildTimeline() {
        List<Photos.Photo> list = new ArrayList<>();
        for (Photos.Photo p : all) if (!cameraOnly || Photos.isCamera(p)) list.add(p);
        shownList = list;
        rows.clear();
        String day = null;
        List<Photos.Photo> cur = new ArrayList<>();
        for (Photos.Photo p : list) {
            String d = dayLabel(p.date);
            if (!d.equals(day)) {
                flush(cur);
                rows.add(d);
                day = d;
            }
            cur.add(p);
            if (cur.size() == COLS) flush(cur);
        }
        flush(cur);
        timelineAdapter.notifyDataSetChanged();
        int nv = Photos.countVideos(list);
        photosStatus.setText(list.isEmpty()
                ? (cameraOnly ? "No camera photos or videos yet. Tap \"All photos & videos\" to see everything." : "No photos or videos found.")
                : (list.size() - nv) + " photos · " + nv + " videos" + (cameraOnly ? " taken with this phone" : ""));
    }

    private void flush(List<Photos.Photo> cur) {
        if (cur.isEmpty()) return;
        rows.add(cur.toArray(new Photos.Photo[0]));
        cur.clear();
    }

    private static String dayLabel(long ms) {
        Calendar c = Calendar.getInstance(), t = Calendar.getInstance();
        t.setTimeInMillis(ms);
        if (c.get(Calendar.YEAR) == t.get(Calendar.YEAR) && c.get(Calendar.DAY_OF_YEAR) == t.get(Calendar.DAY_OF_YEAR)) return "Today";
        c.add(Calendar.DAY_OF_YEAR, -1);
        if (c.get(Calendar.YEAR) == t.get(Calendar.YEAR) && c.get(Calendar.DAY_OF_YEAR) == t.get(Calendar.DAY_OF_YEAR)) return "Yesterday";
        return DateFormat.getDateInstance(DateFormat.FULL).format(ms);
    }

    private View thumbRow(Photos.Photo[] items) {
        LinearLayout r = Ui.row(a);
        int gap = Ui.dp(a, 2);
        int size = (a.getResources().getDisplayMetrics().widthPixels - Ui.dp(a, 8)) / COLS - gap;
        for (int i = 0; i < COLS; i++) {
            FrameLayout cell = new FrameLayout(a);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, size, 1f);
            lp.setMargins(gap / 2, gap / 2, gap / 2, gap / 2);
            if (i < items.length) {
                final Photos.Photo p = items[i];
                cell.addView(thumbCell(p));
                cell.setOnClickListener(v -> open(p));
            }
            r.addView(cell, lp);
        }
        return r;
    }

    private View thumbCell(Photos.Photo p) {
        FrameLayout box = new FrameLayout(a);
        ImageView iv = new ImageView(a);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setBackgroundColor(Ui.SURFACE);
        box.addView(iv, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        Photos.thumb(a, p, iv);
        if (p.video) {
            TextView d = Ui.text(a, "▶ " + Ui.time(p.duration), 10, Color.WHITE, true);
            d.setBackground(Ui.round(0x99000000, Ui.dp(a, 6)));
            d.setPadding(Ui.dp(a, 4), Ui.dp(a, 1), Ui.dp(a, 4), Ui.dp(a, 1));
            FrameLayout.LayoutParams dl = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.END);
            dl.setMargins(0, 0, Ui.dp(a, 4), Ui.dp(a, 4));
            box.addView(d, dl);
        }
        return box;
    }

    private void open(Photos.Photo p) {
        Photos.shown = new ArrayList<>(shownList);
        a.startActivity(new Intent(a, PhotoViewerActivity.class).putExtra("i", Math.max(0, shownList.indexOf(p))));
    }

    // ---------- Albums ----------
    View albumsPage() {
        LinearLayout col = Ui.column(a);
        LinearLayout head = Ui.row(a);
        head.setPadding(Ui.dp(a, 20), Ui.dp(a, 18), Ui.dp(a, 8), Ui.dp(a, 4));
        TextView title = Ui.line(a, "Albums", 26, Ui.TEXT, true);
        Ui.gradientText(title);
        head.addView(title, Ui.weight());
        head.addView(Sorter.button(a, "pfolders", PhotosActivity.FOLDER_CODES, PhotosActivity.FOLDER_LABELS, "name", () -> { sortAlbums(); albumsAdapter.notifyDataSetChanged(); }));
        android.widget.ImageButton more = Ui.icon(a, R.drawable.ic_more, 44, Ui.TEXT);
        more.setOnClickListener(host::showSettingsMenu);
        head.addView(more);
        col.addView(head);
        LinearLayout actions = Ui.row(a);
        actions.setPadding(Ui.dp(a, 16), Ui.dp(a, 4), Ui.dp(a, 16), Ui.dp(a, 4));
        addPill(actions, "▦ Collage", true, v -> a.startActivity(new Intent(a, CollageActivity.class)));
        addPill(actions, "✏ Edit a photo", false, v -> pickPhoto());
        addPill(actions, "🗑 Bin", false, v -> a.startActivity(new Intent(a, BinActivity.class)));
        addPill(actions, "Videos by folder", false, v -> host.openMusic(1));
        addPill(actions, "− Remove album", false, v -> chooseAlbumToRemove());
        addPill(actions, "Removed albums", false, v -> removedAlbums());
        HorizontalScrollView hs = new HorizontalScrollView(a);
        hs.setHorizontalScrollBarEnabled(false);
        hs.addView(actions);
        col.addView(hs);
        albumsStatus = Ui.text(a, "", 13, Ui.SUB, false);
        albumsStatus.setPadding(Ui.dp(a, 20), Ui.dp(a, 4), Ui.dp(a, 20), Ui.dp(a, 6));
        col.addView(albumsStatus);
        GridView grid = new GridView(a);
        grid.setNumColumns(2);
        grid.setHorizontalSpacing(Ui.dp(a, 10));
        grid.setVerticalSpacing(Ui.dp(a, 10));
        grid.setPadding(Ui.dp(a, 12), 0, Ui.dp(a, 12), Ui.dp(a, 16));
        grid.setClipToPadding(false);
        grid.setSelector(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        albumsAdapter = new BaseAdapter() {
            @Override public int getCount() { return folders.size(); }
            @Override public Object getItem(int i) { return folders.get(i); }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int i, View convert, ViewGroup parent) { return albumTile(folders.get(i)); }
        };
        grid.setAdapter(albumsAdapter);
        grid.setOnItemClickListener((p, v, pos, id) -> a.startActivity(new Intent(a, PhotosActivity.class).putExtra("folder", folders.get(pos).name)));
        grid.setOnItemLongClickListener((p, v, pos, id) -> { confirmRemoveAlbum(folders.get(pos).name); return true; });
        col.addView(grid, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        return col;
    }

    /** Long-press an album, or "− Remove album": takes it out of Echo only. */
    private void confirmRemoveAlbum(String name) {
        new AlertDialog.Builder(a).setTitle("Remove \"" + name + "\" from Echo?")
                .setMessage("It only disappears from Echo. Nothing is deleted or moved on your phone, and you can bring it back from \"Removed albums\".")
                .setPositiveButton("Remove", (d, w) -> {
                    java.util.Set<String> h = Photos.hiddenAlbums(a);
                    h.add(name);
                    Photos.setHiddenAlbums(a, h);
                    android.widget.Toast.makeText(a, "Removed " + name + " from Echo · your files are untouched", android.widget.Toast.LENGTH_SHORT).show();
                    load(true);
                })
                .setNegativeButton("Cancel", null).show();
    }

    private void chooseAlbumToRemove() {
        if (folders.isEmpty()) return;
        String[] names = new String[folders.size()];
        for (int i = 0; i < names.length; i++) names[i] = folders.get(i).name;
        new AlertDialog.Builder(a).setTitle("Remove which album from Echo?")
                .setItems(names, (d, w) -> confirmRemoveAlbum(names[w])).show();
    }

    void removedAlbums() {
        java.util.List<String> h = new ArrayList<>(Photos.hiddenAlbums(a));
        if (h.isEmpty()) { android.widget.Toast.makeText(a, "No removed albums", android.widget.Toast.LENGTH_SHORT).show(); return; }
        Collections.sort(h);
        String[] names = h.toArray(new String[0]);
        boolean[] back = new boolean[names.length];
        new AlertDialog.Builder(a).setTitle("Bring back to Echo")
                .setMultiChoiceItems(names, back, (d, w, on) -> back[w] = on)
                .setPositiveButton("Bring back", (d, w) -> {
                    java.util.Set<String> keep = new java.util.HashSet<>();
                    for (int i = 0; i < names.length; i++) if (!back[i]) keep.add(names[i]);
                    Photos.setHiddenAlbums(a, keep);
                    load(true);
                })
                .setNegativeButton("Cancel", null).show();
    }

    private void sortAlbums() {
        final Collator col = Collator.getInstance();
        col.setStrength(Collator.PRIMARY);
        String mode = Sorter.get(a, "pfolders", "name");
        Collections.sort(folders, (x, y) -> {
            // Camera first, like a gallery
            boolean cx = "camera".equalsIgnoreCase(x.name), cy = "camera".equalsIgnoreCase(y.name);
            if (cx != cy) return cx ? -1 : 1;
            switch (mode) {
                case "nameDesc": return col.compare(y.name, x.name);
                case "most": return Integer.compare(y.photos.size(), x.photos.size());
                case "newest": return Long.compare(y.photos.isEmpty() ? 0 : y.photos.get(0).date, x.photos.isEmpty() ? 0 : x.photos.get(0).date);
                default: return col.compare(x.name, y.name);
            }
        });
    }

    private View albumTile(Photos.Folder f) {
        LinearLayout c = Ui.column(a);
        ImageView iv = new ImageView(a);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setBackground(Ui.round(Ui.SURFACE, Ui.dp(a, 14)));
        iv.setClipToOutline(true);
        int h = (a.getResources().getDisplayMetrics().widthPixels - Ui.dp(a, 40)) / 2;
        c.addView(iv, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, h));
        if (!f.photos.isEmpty()) Photos.thumb(a, f.photos.get(0), iv);
        c.addView(Ui.line(a, f.name, 15, Ui.TEXT, true));
        int nv = Photos.countVideos(f.photos), np = f.photos.size() - nv;
        c.addView(Ui.line(a, (np > 0 ? np + (np == 1 ? " photo" : " photos") : "") + (np > 0 && nv > 0 ? " · " : "")
                + (nv > 0 ? nv + (nv == 1 ? " video" : " videos") : ""), 13, Ui.SUB, false));
        c.setPadding(0, 0, 0, Ui.dp(a, 6));
        return c;
    }

    void pickPhoto() {
        a.startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).setType("image/*"), REQ_PICK_PHOTO);
    }

    private void addPill(LinearLayout row, String label, boolean on, View.OnClickListener l) {
        TextView p = Ui.pill(a, label, on);
        p.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = Ui.dp(a, 8);
        row.addView(p, lp);
    }

    // ---------- More ----------
    interface MoreActions {
        void importMusic();
        void youtubeLink();
        void syncWithPc();
        void hiddenFolders();
        void checkUpdates();
        void about();
    }

    View morePage(MoreActions act) {
        ScrollView sv = new ScrollView(a);
        LinearLayout col = Ui.column(a);
        col.setPadding(Ui.dp(a, 12), Ui.dp(a, 18), Ui.dp(a, 12), Ui.dp(a, 20));
        sv.addView(col);
        TextView title = Ui.line(a, "More", 26, Ui.TEXT, true);
        title.setPadding(Ui.dp(a, 8), 0, 0, Ui.dp(a, 8));
        Ui.gradientText(title);
        col.addView(title);
        section(col, "MAKE AND EDIT");
        item(col, "▦", "Collage", "2 to 9 photos, boxes and shapes", v -> a.startActivity(new Intent(a, CollageActivity.class)));
        item(col, "✏", "Photo editor", "Crop, filters, text, drawing", v -> pickPhoto());
        item(col, "🎬", "Video editor", "Trim, join, music, text, speed…", v -> a.startActivity(new Intent(a, EditorActivity.class)));
        item(col, "🎚", "Audio editor", "Cut, trim, join, fade", v -> a.startActivity(new Intent(a, AudioEditorActivity.class)));
        section(col, "PHOTOS AND VIDEOS");
        item(col, "🗑", "Bin", "Deleted photos and videos (30 days)", v -> a.startActivity(new Intent(a, BinActivity.class)));
        item(col, "⬇", "Downloads", "YouTube downloads: progress, finished and failed", v -> a.startActivity(new Intent(a, DownloadsActivity.class)));
        item(col, "🎞", "Videos by folder", "With sort and filter", v -> host.openMusic(1));
        item(col, "🗂", "Removed albums", "Albums you took out of Echo (files untouched)", v -> removedAlbums());
        section(col, "MUSIC");
        item(col, "＋", "Import music", "From this phone, Google Drive or YouTube", v -> act.importMusic());
        item(col, "⬇", "Download from YouTube link", "Save audio or video", v -> act.youtubeLink());
        item(col, "🙈", "Hidden folders", "Folders you hid from Music", v -> act.hiddenFolders());
        section(col, "ECHO");
        item(col, "🔁", "Sync with PC", Sync.on(a) ? Sync.status : "Off", v -> act.syncWithPc());
        String[] starts = {"Photos", "Albums", "Music"};
        item(col, "🏠", "Start screen", "Echo opens on: " + starts[startTab(a)], v -> new AlertDialog.Builder(a).setTitle("Echo opens on")
                .setSingleChoiceItems(starts, startTab(a), (d, w) -> {
                    prefs().edit().putInt("startTab", w).apply();
                    d.dismiss();
                    android.widget.Toast.makeText(a, "Echo will open on " + starts[w], android.widget.Toast.LENGTH_SHORT).show();
                }).show());
        item(col, "🔄", "Check for updates", "Build " + Updater.installedBuild(a), v -> act.checkUpdates());
        item(col, "ℹ", "About & features", "Everything Echo can do", v -> act.about());
        return sv;
    }

    private void section(LinearLayout col, String t) {
        TextView s = Ui.text(a, t, 12, Ui.DIM, true);
        s.setPadding(Ui.dp(a, 10), Ui.dp(a, 16), 0, Ui.dp(a, 6));
        col.addView(s);
    }

    private void item(LinearLayout col, String icon, String title, String sub, View.OnClickListener l) {
        LinearLayout r = Ui.row(a);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(Ui.dp(a, 12), Ui.dp(a, 10), Ui.dp(a, 12), Ui.dp(a, 10));
        TextView ic = Ui.text(a, icon, 20, Ui.TEXT, false);
        ic.setGravity(Gravity.CENTER);
        r.addView(ic, new LinearLayout.LayoutParams(Ui.dp(a, 36), Ui.dp(a, 36)));
        LinearLayout t = Ui.column(a);
        t.setPadding(Ui.dp(a, 12), 0, 0, 0);
        t.addView(Ui.line(a, title, 16, Ui.TEXT, true));
        t.addView(Ui.line(a, sub, 13, Ui.SUB, false));
        r.addView(t, Ui.weight());
        r.setOnClickListener(l);
        Ui.ripple(r, 0, Ui.dp(a, 14));
        col.addView(r);
    }
}
