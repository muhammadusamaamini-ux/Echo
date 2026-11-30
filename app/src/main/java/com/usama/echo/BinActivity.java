package com.usama.echo;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.ContentUris;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.util.Size;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Echo's Bin: videos and photos you deleted (Android keeps them about 30 days, then removes them for good).
 * Restore puts them back where they were; "Delete forever" removes them now.
 */
public class BinActivity extends Activity {
    private static final int REQ_RESTORE = 91, REQ_DELETE = 92;

    static final class Item {
        Uri uri;
        String name;
        boolean video;
        long size, duration, expires;
    }

    private final List<Item> items = new ArrayList<>();
    private BaseAdapter adapter;
    private TextView status;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = Ui.column(this);
        root.setBackgroundResource(R.drawable.bg_app);
        LinearLayout bar = Ui.topBar(this, "Bin", R.drawable.ic_back);
        root.addView(bar);
        LinearLayout actions = Ui.row(this);
        actions.setPadding(Ui.dp(this, 14), 0, Ui.dp(this, 14), Ui.dp(this, 6));
        TextView restoreAll = Ui.pill(this, "Restore all", false);
        restoreAll.setOnClickListener(v -> { if (!items.isEmpty()) restore(new ArrayList<>(items)); });
        TextView empty = Ui.pill(this, "Empty the bin", false);
        empty.setOnClickListener(v -> { if (!items.isEmpty()) deleteForever(new ArrayList<>(items)); });
        actions.addView(restoreAll);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Ui.dp(this, 8);
        actions.addView(empty, lp);
        root.addView(actions);
        status = Ui.text(this, "", 14, Ui.SUB, false);
        status.setPadding(Ui.dp(this, 20), Ui.dp(this, 2), Ui.dp(this, 20), Ui.dp(this, 8));
        root.addView(status);
        ListView list = new ListView(this);
        list.setDivider(null);
        list.setSelector(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        adapter = new BaseAdapter() {
            @Override public int getCount() { return items.size(); }
            @Override public Object getItem(int i) { return items.get(i); }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int i, View convert, ViewGroup parent) { return row(items.get(i)); }
        };
        list.setAdapter(adapter);
        root.addView(list, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
        if (Build.VERSION.SDK_INT < 30) {
            status.setText("This Android version has no bin, so deleted videos and photos are removed straight away.");
            actions.setVisibility(View.GONE);
            return;
        }
        load();
    }

    private void load() {
        status.setText("Looking in the bin…");
        new Thread(() -> {
            List<Item> found = new ArrayList<>();
            query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, found);
            query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, false, found);
            Collections.sort(found, (x, y) -> Long.compare(y.expires, x.expires)); // most recently deleted first
            runOnUiThread(() -> {
                items.clear();
                items.addAll(found);
                adapter.notifyDataSetChanged();
                status.setText(items.isEmpty() ? "The bin is empty. Videos and photos you delete in Echo go here for 30 days."
                        : items.size() + (items.size() == 1 ? " item" : " items") + " · removed for good after 30 days · tap one to restore it");
            });
        }).start();
    }

    private void query(Uri table, boolean video, List<Item> out) {
        if (Build.VERSION.SDK_INT < 30) return;
        Bundle q = new Bundle();
        q.putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_ONLY);
        String[] cols = video
                ? new String[]{MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DATE_EXPIRES, MediaStore.Video.Media.DURATION}
                : new String[]{MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DATE_EXPIRES};
        try (Cursor c = getContentResolver().query(table, cols, q, null)) {
            if (c != null) while (c.moveToNext()) {
                Item it = new Item();
                it.uri = ContentUris.withAppendedId(table, c.getLong(0));
                it.name = c.getString(1);
                if (it.name == null) it.name = video ? "Video" : "Photo";
                it.name = it.name.replaceFirst("^\\.trashed-\\d+-", "");
                it.size = c.getLong(2);
                it.expires = c.getLong(3) * 1000;
                it.video = video;
                if (video) it.duration = c.getLong(4);
                out.add(it);
            }
        } catch (Exception ignored) {
        }
    }

    private View row(Item it) {
        LinearLayout r = Ui.row(this);
        r.setPadding(Ui.dp(this, 16), Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8));
        r.setGravity(Gravity.CENTER_VERTICAL);
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setBackground(Ui.round(Ui.SURFACE, Ui.dp(this, 10)));
        iv.setClipToOutline(true);
        r.addView(iv, new LinearLayout.LayoutParams(Ui.dp(this, 96), Ui.dp(this, 60)));
        final Uri u = it.uri;
        iv.setTag(u);
        new Thread(() -> {
            Bitmap bmp = null;
            try { bmp = getContentResolver().loadThumbnail(u, new Size(240, 160), null); } catch (Exception ignored) { }
            final Bitmap res = bmp;
            runOnUiThread(() -> { if (res != null && u.equals(iv.getTag())) iv.setImageBitmap(res); });
        }).start();
        LinearLayout t = Ui.column(this);
        t.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 8), 0);
        t.addView(Ui.line(this, it.name, 15, Ui.TEXT, true));
        long days = Math.max(0, (it.expires - System.currentTimeMillis()) / 86_400_000L);
        String info = (it.video ? "Video" + (it.duration > 0 ? " · " + Ui.time(it.duration) : "") : "Photo")
                + String.format(java.util.Locale.US, " · %.1f MB", it.size / 1048576.0)
                + (it.expires > 0 ? " · " + days + (days == 1 ? " day" : " days") + " left" : "");
        t.addView(Ui.line(this, info, 12, Ui.SUB, false));
        r.addView(t, Ui.weight());
        TextView restore = Ui.pill(this, "Restore", true);
        restore.setOnClickListener(v -> restore(Collections.singletonList(it)));
        r.addView(restore);
        TextView del = Ui.pill(this, "✕", false);
        del.setContentDescription("Delete forever");
        del.setOnClickListener(v -> deleteForever(Collections.singletonList(it)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Ui.dp(this, 6);
        r.addView(del, lp);
        r.setOnClickListener(v -> restore(Collections.singletonList(it)));
        return r;
    }

    private List<Uri> uris(List<Item> list) {
        List<Uri> u = new ArrayList<>();
        for (Item it : list) u.add(it.uri);
        return u;
    }

    /** Puts them back where they were (Android asks you to confirm). */
    private void restore(List<Item> list) {
        if (Build.VERSION.SDK_INT < 30) return;
        try {
            PendingIntent pi = MediaStore.createTrashRequest(getContentResolver(), uris(list), false);
            startIntentSenderForResult(pi.getIntentSender(), REQ_RESTORE, null, 0, 0, 0);
        } catch (Exception e) {
            Toast.makeText(this, "Couldn't restore", Toast.LENGTH_SHORT).show();
        }
    }

    /** Removes them now, for good (Android asks you to confirm). */
    private void deleteForever(List<Item> list) {
        if (Build.VERSION.SDK_INT < 30) return;
        new AlertDialog.Builder(this).setTitle(list.size() == 1 ? "Delete forever?" : "Delete " + list.size() + " items forever?")
                .setMessage("They can't be restored after this.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete forever", (d, w) -> {
                    try {
                        PendingIntent pi = MediaStore.createDeleteRequest(getContentResolver(), uris(list));
                        startIntentSenderForResult(pi.getIntentSender(), REQ_DELETE, null, 0, 0, 0);
                    } catch (Exception e) {
                        Toast.makeText(this, "Couldn't delete", Toast.LENGTH_SHORT).show();
                    }
                }).show();
    }

    @Override
    protected void onActivityResult(int req, int res, android.content.Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK) return;
        Toast.makeText(this, req == REQ_RESTORE ? "Restored to where it was" : "Deleted forever", Toast.LENGTH_SHORT).show();
        load();
    }
}
