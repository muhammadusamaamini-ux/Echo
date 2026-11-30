package com.usama.echo;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.PopupMenu;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** The videos in one folder, with thumbnails. */
public class VideoListActivity extends Activity {
    private List<Videos.Video> videos = new ArrayList<>();
    private List<Videos.Video> all = null; // before filtering
    private android.widget.ImageButton filterBtn;
    private ListGrid grid;
    private BaseAdapter adapter;
    private TextView status;
    private String folder;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        folder = getIntent().getStringExtra("folder");
        LinearLayout root = Ui.column(this);
        LinearLayout bar = Ui.topBar(this, folder == null ? "Videos" : folder, R.drawable.ic_back);
        bar.addView(Sorter.button(this, "v:" + (folder == null ? "*" : folder), Sorter.VIDEO_CODES, Sorter.VIDEO_LABELS, "newest", this::show));
        filterBtn = Ui.icon(this, R.drawable.ic_filter, 44, VideoFilter.active() ? Ui.ACCENT : Ui.TEXT);
        filterBtn.setContentDescription("Filter");
        filterBtn.setOnClickListener(v -> VideoFilter.show(this, this::show));
        bar.addView(filterBtn);
        bar.addView(ListGrid.toggleButton(this, () -> grid.apply()));
        root.addView(bar);
        status = Ui.text(this, "Loading…", 14, Ui.SUB, false);
        status.setPadding(Ui.dp(this, 20), 0, Ui.dp(this, 20), Ui.dp(this, 8));
        status.setOnClickListener(v -> { if (VideoFilter.active()) VideoFilter.show(this, this::show); });
        root.addView(status);

        ListGrid list = new ListGrid(this);
        grid = list;
        adapter = new BaseAdapter() {
            @Override public int getViewTypeCount() { return 2; }
            @Override public int getItemViewType(int i) { return ListGrid.isGrid(VideoListActivity.this) ? 1 : 0; }
            @Override public int getCount() { return videos.size(); }
            @Override public Object getItem(int i) { return videos.get(i); }
            @Override public long getItemId(int i) { return i; }

            @Override
            public View getView(int i, View convert, ViewGroup parent) {
                Videos.Video v = videos.get(i);
                if (ListGrid.isGrid(VideoListActivity.this)) return tile(v, i);
                LinearLayout row = Ui.row(VideoListActivity.this);
                row.setPadding(Ui.dp(VideoListActivity.this, 14), Ui.dp(VideoListActivity.this, 8),
                        Ui.dp(VideoListActivity.this, 4), Ui.dp(VideoListActivity.this, 8));
                FrameLayout thumbBox = new FrameLayout(VideoListActivity.this);
                ImageView thumb = new ImageView(VideoListActivity.this);
                thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
                thumb.setBackground(Ui.gradFor(v.title, Ui.dp(VideoListActivity.this, 10)));
                thumb.setClipToOutline(true);
                thumbBox.addView(thumb, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT));
                TextView dur = Ui.text(VideoListActivity.this, Ui.time(v.duration), 11, Ui.TEXT, true);
                dur.setBackground(Ui.round(0xAA000000, Ui.dp(VideoListActivity.this, 4)));
                dur.setPadding(Ui.dp(VideoListActivity.this, 4), 0, Ui.dp(VideoListActivity.this, 4), 0);
                FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT, android.view.Gravity.END | android.view.Gravity.BOTTOM);
                dlp.setMargins(0, 0, Ui.dp(VideoListActivity.this, 4), Ui.dp(VideoListActivity.this, 4));
                thumbBox.addView(dur, dlp);
                row.addView(thumbBox, new LinearLayout.LayoutParams(Ui.dp(VideoListActivity.this, 128),
                        Ui.dp(VideoListActivity.this, 72)));
                Videos.thumb(VideoListActivity.this, v, thumb);
                LinearLayout col = Ui.column(VideoListActivity.this);
                col.setPadding(Ui.dp(VideoListActivity.this, 12), 0, Ui.dp(VideoListActivity.this, 4), 0);
                TextView t = Ui.text(VideoListActivity.this, v.title, 15, Ui.TEXT, false);
                t.setMaxLines(2);
                t.setEllipsize(android.text.TextUtils.TruncateAt.END);
                col.addView(t);
                col.addView(Ui.line(VideoListActivity.this, v.info(), 12, Ui.SUB, false));
                row.addView(col, Ui.weight());
                ImageButton more = Ui.icon(VideoListActivity.this, R.drawable.ic_more, 40, Ui.SUB);
                more.setOnClickListener(x -> menu(x, i));
                row.addView(more);
                return row;
            }
        };
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, pos, id) -> VideoPlayerActivity.play(this, videos, pos));
        root.addView(list, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
        load();
    }

    /** A tile (grid view) for a video: thumbnail, length, name. */
    private View tile(Videos.Video v, int i) {
        LinearLayout c = Ui.column(this);
        c.setPadding(Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 2), Ui.dp(this, 4));
        c.setBackground(Ui.glass(this, 14));
        FrameLayout box = new FrameLayout(this);
        ImageView thumb = new ImageView(this);
        thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        thumb.setBackground(Ui.gradFor(v.title, Ui.dp(this, 10)));
        thumb.setClipToOutline(true);
        box.addView(thumb, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        TextView dur = Ui.text(this, Ui.time(v.duration), 11, Ui.TEXT, true);
        dur.setBackground(Ui.round(0xAA000000, Ui.dp(this, 4)));
        dur.setPadding(Ui.dp(this, 4), 0, Ui.dp(this, 4), 0);
        FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, android.view.Gravity.END | android.view.Gravity.BOTTOM);
        dlp.setMargins(0, 0, Ui.dp(this, 4), Ui.dp(this, 4));
        box.addView(dur, dlp);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 92));
        blp.rightMargin = Ui.dp(this, 4);
        c.addView(box, blp);
        Videos.thumb(this, v, thumb);
        LinearLayout row = Ui.row(this);
        row.setPadding(0, Ui.dp(this, 4), 0, 0);
        TextView t = Ui.text(this, v.title, 13, Ui.TEXT, false);
        t.setMaxLines(2);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        row.addView(t, Ui.weight());
        ImageButton more = Ui.icon(this, R.drawable.ic_more, 32, Ui.SUB);
        more.setOnClickListener(x -> menu(x, i));
        row.addView(more);
        c.addView(row);
        return c;
    }

    private void load() {
        new Thread(() -> {
            List<Videos.Folder> folders = Videos.scan(this);
            List<Videos.Video> found = new ArrayList<>();
            for (Videos.Folder f : folders) if (folder == null || f.name.equals(folder)) found.addAll(f.videos);
            runOnUiThread(() -> {
                this.all = found;
                show();
                if (getIntent().getBooleanExtra("askFilter", false) && !VideoFilter.active()) VideoFilter.show(this, this::show);
            });
        }).start();
    }

    /** Applies this folder's sort and the filter. */
    private void show() {
        if (all == null) return;
        List<Videos.Video> list = VideoFilter.active() ? VideoFilter.apply(all) : all;
        videos = Sorter.videos(this, "v:" + (folder == null ? "*" : folder), list);
        adapter.notifyDataSetChanged();
        filterBtn.setColorFilter(VideoFilter.active() ? Ui.ACCENT : Ui.TEXT);
        String n = videos.size() + (videos.size() == 1 ? " video" : " videos");
        status.setText(VideoFilter.active() ? n + " match  ·  " + VideoFilter.summary() + "  (tap to change)" : n);
    }

    @Override
    protected void onResume() {
        super.onResume();
        show(); // the filter may have changed on another screen
    }

    // ---------- deleting a video (from the phone itself) ----------
    private static final int REQ_DELETE = 81;
    private Videos.Video pendingDelete;

    private void deleteVideo(Videos.Video v) {
        Uri u = Uri.parse(v.uri);
        pendingDelete = v;
        if (android.os.Build.VERSION.SDK_INT >= 30) { // Android asks "Allow Echo to move this video to the bin?"; it can be restored from the bin
            try {
                android.app.PendingIntent pi = android.provider.MediaStore.createTrashRequest(getContentResolver(), java.util.Collections.singletonList(u), true);
                startIntentSenderForResult(pi.getIntentSender(), REQ_DELETE, null, 0, 0, 0);
            } catch (Exception e) {
                android.widget.Toast.makeText(this, "Couldn't delete this video", android.widget.Toast.LENGTH_LONG).show();
            }
            return;
        }
        new AlertDialog.Builder(this).setTitle("Delete this video?")
                .setMessage(v.title + "\n\nThis Android version has no bin, so it will be deleted from your phone for good.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete", (d, w) -> {
                    try {
                        if (getContentResolver().delete(u, null, null) > 0) videoDeleted();
                        else android.widget.Toast.makeText(this, "Couldn't delete this video", android.widget.Toast.LENGTH_LONG).show();
                    } catch (SecurityException se) {
                        if (android.os.Build.VERSION.SDK_INT >= 29 && se instanceof android.app.RecoverableSecurityException) {
                            try {
                                startIntentSenderForResult(((android.app.RecoverableSecurityException) se).getUserAction().getActionIntent().getIntentSender(), REQ_DELETE + 1, null, 0, 0, 0);
                            } catch (Exception ignored) { }
                        } else android.widget.Toast.makeText(this, "Couldn't delete this video", android.widget.Toast.LENGTH_LONG).show();
                    }
                }).show();
    }

    private void videoDeleted() {
        if (pendingDelete == null) return;
        if (all != null) all.remove(pendingDelete);
        android.widget.Toast.makeText(this, android.os.Build.VERSION.SDK_INT >= 30
                ? "Moved to the Bin (Videos → 🗑 Bin, kept 30 days): " + pendingDelete.title : "Deleted: " + pendingDelete.title, android.widget.Toast.LENGTH_LONG).show();
        pendingDelete = null;
        show();
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_DELETE && res == RESULT_OK) videoDeleted(); // Android deleted it
        else if (req == REQ_DELETE + 1 && res == RESULT_OK && pendingDelete != null) { // allowed now: delete it
            try { getContentResolver().delete(Uri.parse(pendingDelete.uri), null, null); videoDeleted(); } catch (Exception ignored) { }
        }
    }

    private void menu(View anchor, int i) {
        Videos.Video v = videos.get(i);
        PopupMenu m = new PopupMenu(this, anchor);
        m.getMenu().add(0, 1, 0, "Play");
        m.getMenu().add(0, 2, 1, "Edit video");
        m.getMenu().add(0, 5, 2, "Phone-friendly copy (1080p)");
        m.getMenu().add(0, 6, 2, "For WhatsApp Status");
        m.getMenu().add(0, 3, 2, "Share");
        m.getMenu().add(0, 4, 3, "Details");
        m.getMenu().add(0, 7, 4, "Delete (move to Bin)");
        m.getMenu().add(0, 8, 5, "Open the Bin");
        m.setOnMenuItemClickListener(it -> {
            switch (it.getItemId()) {
                case 1: VideoPlayerActivity.play(this, videos, i); break;
                case 2: startActivity(new Intent(this, EditorActivity.class).setData(Uri.parse(v.uri))
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)); break;
                case 5: PhoneReady.phoneCopy(this, Uri.parse(v.uri), v.title); break;
                case 6: PhoneReady.status(this, Uri.parse(v.uri), v.title); break;
                case 3:
                    Intent s = new Intent(Intent.ACTION_SEND).setType("video/*")
                            .putExtra(Intent.EXTRA_STREAM, Uri.parse(v.uri))
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    startActivity(Intent.createChooser(s, "Share video"));
                    break;
                case 7: deleteVideo(v); break;
                case 8: startActivity(new Intent(this, BinActivity.class)); break;
                case 4:
                    new AlertDialog.Builder(this).setTitle(v.title)
                            .setMessage("Folder: " + v.folder + "\nLength: " + Ui.time(v.duration)
                                    + "\nSize: " + v.width + " × " + v.height
                                    + String.format(java.util.Locale.US, "\nFile size: %.1f MB", v.size / 1048576.0))
                            .setPositiveButton("OK", null).show();
                    break;
            }
            return true;
        });
        m.show();
    }
}
