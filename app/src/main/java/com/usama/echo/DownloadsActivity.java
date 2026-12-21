package com.usama.echo;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/** Echo's Downloads: what's downloading (with progress), what finished, and what failed (tap to try again). */
public class DownloadsActivity extends Activity {
    private List<Downloads.D> items = new ArrayList<>();
    private BaseAdapter adapter;
    private TextView status;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            reload();
            handler.postDelayed(this, 700);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = Ui.column(this);
        root.setBackgroundResource(R.drawable.bg_app);
        root.addView(Ui.topBar(this, "Downloads", R.drawable.ic_back));
        LinearLayout actions = Ui.row(this);
        actions.setPadding(Ui.dp(this, 14), 0, Ui.dp(this, 14), Ui.dp(this, 6));
        TextView add = Ui.pill(this, "+ Download from YouTube link", false);
        add.setOnClickListener(v -> Saver.askLink(this, null));
        TextView clear = Ui.pill(this, "Clear finished", false);
        clear.setOnClickListener(v -> { Downloads.clearFinished(this); reload(); });
        actions.addView(add);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Ui.dp(this, 8);
        actions.addView(clear, lp);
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
    }

    @Override protected void onResume() { super.onResume(); handler.post(tick); }
    @Override protected void onPause() { super.onPause(); handler.removeCallbacks(tick); }

    private void reload() {
        items = Downloads.all(this);
        int act = 0, fail = 0;
        for (Downloads.D d : items) { if (d.state <= Downloads.RUNNING) act++; else if (d.state == Downloads.FAILED) fail++; }
        status.setText(items.isEmpty() ? "Nothing downloaded yet. Download a YouTube video or song and it shows here."
                : (act > 0 ? act + " downloading" : "Nothing downloading right now") + (fail > 0 ? " · " + fail + " failed (tap to try again)" : ""));
        adapter.notifyDataSetChanged();
    }

    private static String mb(long b) { return String.format(java.util.Locale.US, "%.1f MB", b / 1048576.0); }

    private View row(Downloads.D d) {
        LinearLayout r = Ui.column(this);
        int p = Ui.dp(this, 14);
        r.setPadding(p, Ui.dp(this, 10), p, Ui.dp(this, 10));
        LinearLayout.LayoutParams card = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        r.setBackground(Ui.glass(this, 14));
        LinearLayout wrap = Ui.column(this);
        wrap.setPadding(Ui.dp(this, 12), Ui.dp(this, 4), Ui.dp(this, 12), Ui.dp(this, 4));
        r.addView(Ui.line(this, (d.audio ? "🎵 " : "🎬 ") + d.title, 15, Ui.TEXT, true));
        String line;
        int color = Ui.SUB;
        if (d.state == Downloads.WAITING) line = "Waiting…";
        else if (d.state == Downloads.RUNNING) line = d.step + (d.total > 0 ? "  " + (d.done * 100 / d.total) + "%  ·  " + mb(d.done) + " of " + mb(d.total) : "");
        else if (d.state == Downloads.DONE) { line = "✓ Saved · " + (d.audio ? "in your Echo songs · tap to play" : "in Movies › Echo · tap to watch"); color = Ui.GLOW; }
        else { line = "✕ " + (d.error == null ? "Failed" : d.error) + (d.videoId != null ? " · tap to try again" : ""); color = 0xFFFF8A80; }
        TextView info = Ui.text(this, line, 13, color, false);
        info.setPadding(0, Ui.dp(this, 4), 0, 0);
        r.addView(info);
        if (d.state <= Downloads.RUNNING) {
            ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
            bar.setProgressTintList(ColorStateList.valueOf(Ui.ACCENT));
            if (d.state == Downloads.RUNNING && d.total > 0) { bar.setIndeterminate(false); bar.setMax(1000); bar.setProgress((int) (d.done * 1000 / d.total)); }
            else bar.setIndeterminate(true);
            r.addView(bar, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 10)));
        }
        r.setOnClickListener(v -> tap(d));
        r.setOnLongClickListener(v -> { menu(d); return true; });
        wrap.addView(r, card);
        return wrap;
    }

    private void tap(Downloads.D d) {
        if (d.state == Downloads.DONE && d.uri != null) open(d);
        else if (d.state == Downloads.FAILED && d.videoId != null) { Downloads.remove(this, d); Saver.start(this, d.videoId); }
        else menu(d);
    }

    private void open(Downloads.D d) {
        if (d.audio) {
            for (Library.Song s : Library.get(this).sortedSongs()) {
                if (d.uri.equals(s.uri)) { List<Library.Song> one = new ArrayList<>(); one.add(s); Hub.play(this, one, 0, false); Toast.makeText(this, "Playing " + s.title, Toast.LENGTH_SHORT).show(); return; }
            }
        }
        try {
            startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(d.uri), d.audio ? "audio/*" : "video/mp4")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
        } catch (Exception e) { Toast.makeText(this, "Couldn't open it (was it deleted?)", Toast.LENGTH_SHORT).show(); }
    }

    private void menu(Downloads.D d) {
        List<String> opts = new ArrayList<>();
        List<Runnable> acts = new ArrayList<>();
        if (d.state <= Downloads.RUNNING) { opts.add("Cancel download"); acts.add(() -> { d.cancel = true; Toast.makeText(this, "Cancelling…", Toast.LENGTH_SHORT).show(); }); }
        if (d.state == Downloads.DONE && d.uri != null) { opts.add(d.audio ? "Play" : "Watch"); acts.add(() -> open(d)); }
        if (d.state == Downloads.FAILED && d.videoId != null) { opts.add("Try again"); acts.add(() -> { Downloads.remove(this, d); Saver.start(this, d.videoId); }); }
        if (d.state > Downloads.RUNNING) { opts.add("Remove from this list (the file stays)"); acts.add(() -> { Downloads.remove(this, d); reload(); }); }
        new AlertDialog.Builder(this).setTitle(d.title).setItems(opts.toArray(new String[0]), (x, w) -> acts.get(w).run()).show();
    }
}
