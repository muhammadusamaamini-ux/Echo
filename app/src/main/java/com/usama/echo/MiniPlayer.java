package com.usama.echo;

import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.Player;
import androidx.media3.session.MediaController;

import java.util.Arrays;

/** The small "now playing" bar at the bottom of a screen. */
final class MiniPlayer implements Player.Listener {
    private final Activity a;
    private final Runnable onTrackChanged;
    final LinearLayout view;
    private final ProgressBar progress;
    private final ImageView art;
    private final TextView title, artist;
    private final ImageButton playBtn;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private MediaController controller;
    private byte[] artData;
    private boolean alive = true;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            updateProgress();
            if (alive) handler.postDelayed(this, 500);
        }
    };

    MiniPlayer(Activity a, Runnable onTrackChanged) {
        this.a = a;
        this.onTrackChanged = onTrackChanged;
        view = Ui.column(a);
        view.setPadding(Ui.dp(a, 10), Ui.dp(a, 4), Ui.dp(a, 10), Ui.dp(a, 6));
        LinearLayout card = Ui.column(a);
        android.graphics.drawable.GradientDrawable bg = Ui.round(Ui.PANEL, Ui.dp(a, 20));
        bg.setStroke(Ui.dp(a, 1), 0x26FFFFFF);
        card.setBackground(bg);
        card.setClipToOutline(true);
        card.setElevation(Ui.dp(a, 6));
        view.addView(card);
        progress = new ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(1000);
        progress.setProgressTintList(ColorStateList.valueOf(Ui.ACCENT));
        progress.setProgressBackgroundTintList(ColorStateList.valueOf(0x26FFFFFF));

        LinearLayout row = Ui.row(a);
        row.setPadding(Ui.dp(a, 10), Ui.dp(a, 10), Ui.dp(a, 6), Ui.dp(a, 8));
        art = new ImageView(a);
        art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        art.setClipToOutline(true);
        art.setBackground(Ui.accentGrad(Ui.dp(a, 12)));
        row.addView(art, new LinearLayout.LayoutParams(Ui.dp(a, 48), Ui.dp(a, 48)));
        LinearLayout col = Ui.column(a);
        col.setPadding(Ui.dp(a, 12), 0, Ui.dp(a, 6), 0);
        title = Ui.line(a, "", 15, Ui.TEXT, true);
        artist = Ui.line(a, "", 13, Ui.SUB, false);
        col.addView(title);
        col.addView(artist);
        row.addView(col, Ui.weight());
        playBtn = Ui.icon(a, R.drawable.ic_play, 46, 0xFF1A1446);
        playBtn.setBackground(new android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x33000000),
                Ui.round(Ui.TEXT, Ui.dp(a, 23)), null));
        row.addView(SkipButton.make(a, false, 38, () -> controller)); // back 10 s
        row.addView(playBtn);
        row.addView(SkipButton.make(a, true, 38, () -> controller)); // forward 10 s
        ImageButton next = Ui.icon(a, R.drawable.ic_next, 44, Ui.TEXT);
        row.addView(next);
        ImageButton close = Ui.icon(a, R.drawable.ic_close, 40, Ui.SUB);
        close.setOnClickListener(v -> {
            if (controller == null) return;
            controller.stop();
            controller.clearMediaItems(); // closes the player and its notification
            view.setVisibility(View.GONE);
        });
        row.addView(close);
        card.addView(row);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(a, 3));
        plp.leftMargin = Ui.dp(a, 14);
        plp.rightMargin = Ui.dp(a, 14);
        plp.bottomMargin = Ui.dp(a, 4);
        card.addView(progress, plp);
        view.setVisibility(View.GONE);

        playBtn.setOnClickListener(v -> { if (controller != null) Hub.togglePlay(controller); });
        next.setOnClickListener(v -> { if (controller != null && controller.hasNextMediaItem()) controller.seekToNextMediaItem(); });
        row.setOnClickListener(v -> a.startActivity(new Intent(a, NowPlayingActivity.class)));

        Hub.with(a, c -> {
            if (!alive) return;
            controller = c;
            c.addListener(this);
            update();
        });
        handler.post(tick);
    }

    String currentId() {
        if (controller == null) return null;
        MediaItem m = controller.getCurrentMediaItem();
        return m == null ? null : m.mediaId;
    }

    void release() {
        alive = false;
        handler.removeCallbacksAndMessages(null);
        if (controller != null) controller.removeListener(this);
    }

    @Override
    public void onEvents(Player player, Player.Events events) {
        update();
    }

    private void update() {
        if (controller == null) return;
        MediaItem item = controller.getCurrentMediaItem();
        if (item == null) {
            view.setVisibility(View.GONE);
            onTrackChanged.run();
            return;
        }
        view.setVisibility(View.VISIBLE);
        MediaMetadata md = controller.getMediaMetadata();
        CharSequence t = md.title != null ? md.title : item.mediaMetadata.title;
        CharSequence ar = md.artist != null ? md.artist : item.mediaMetadata.artist;
        title.setText(t == null ? "" : t);
        artist.setText(ar == null ? "" : ar);
        playBtn.setImageResource(controller.isPlaying() ? R.drawable.ic_pause : R.drawable.ic_play);
        setArt(art, md.artworkData, artData);
        artData = md.artworkData;
        updateProgress();
        onTrackChanged.run();
    }

    static void setArt(ImageView iv, byte[] data, byte[] previous) {
        if (data != null && previous != null && Arrays.equals(data, previous) && iv.getDrawable() != null) return;
        if (data != null) {
            Bitmap b = BitmapFactory.decodeByteArray(data, 0, data.length);
            if (b != null) {
                iv.setImageBitmap(b);
                iv.setColorFilter(null);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                iv.setPadding(0, 0, 0, 0);
                return;
            }
        }
        iv.setImageResource(R.drawable.ic_music);
        iv.setColorFilter(Ui.TEXT);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int pad = Math.max(Ui.dp(iv.getContext(), 10), iv.getLayoutParams() == null ? 0 : iv.getLayoutParams().width / 4);
        iv.setPadding(pad, pad, pad, pad);
    }

    private void updateProgress() {
        if (controller == null) return;
        long d = controller.getDuration();
        long p = controller.getCurrentPosition();
        progress.setProgress(d > 0 ? (int) (p * 1000 / d) : 0);
    }
}
