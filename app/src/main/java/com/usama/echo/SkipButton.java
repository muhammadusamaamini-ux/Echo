package com.usama.echo;

import android.content.Context;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.media3.common.Player;

/** ⟲10 / 10⟳ buttons: jump back or forward 10 seconds in the song (hold for 30). */
final class SkipButton {
    private SkipButton() {}

    interface Ctl { Player get(); }

    static FrameLayout make(Context c, boolean forward, int sizeDp, Ctl ctl) {
        FrameLayout f = new FrameLayout(c);
        ImageView icon = new ImageView(c);
        icon.setImageResource(forward ? R.drawable.ic_forward : R.drawable.ic_replay);
        icon.setColorFilter(Ui.TEXT);
        int pad = Ui.dp(c, sizeDp / 5f);
        icon.setPadding(pad, pad, pad, pad);
        f.addView(icon, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        TextView n = new TextView(c);
        n.setText("10");
        n.setTextColor(Ui.TEXT);
        n.setTextSize(Math.max(8f, sizeDp / 5.6f));
        n.setTypeface(n.getTypeface(), android.graphics.Typeface.BOLD);
        n.setGravity(Gravity.CENTER);
        n.setPadding(0, Ui.dp(c, sizeDp / 12f), 0, 0); // into the middle of the circle arrow
        f.addView(n, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        // a soft glass circle (not a solid white disc), so the arrow and "10" stay visible
        android.graphics.drawable.GradientDrawable ring = new android.graphics.drawable.GradientDrawable();
        ring.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        ring.setColor(0x1AFFFFFF);
        ring.setStroke(Math.max(1, Ui.dp(c, 1)), 0x40FFFFFF);
        android.graphics.drawable.GradientDrawable mask = new android.graphics.drawable.GradientDrawable();
        mask.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        mask.setColor(0xFFFFFFFF);
        f.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x40FFFFFF), ring, mask));
        f.setContentDescription(forward ? "Forward 10 seconds" : "Back 10 seconds");
        f.setLayoutParams(new android.widget.LinearLayout.LayoutParams(Ui.dp(c, sizeDp), Ui.dp(c, sizeDp)));
        f.setOnClickListener(v -> jump(ctl.get(), forward ? 10000 : -10000));
        f.setOnLongClickListener(v -> {
            jump(ctl.get(), forward ? 30000 : -30000);
            Toast.makeText(c, forward ? "+30 seconds" : "−30 seconds", Toast.LENGTH_SHORT).show();
            return true;
        });
        return f;
    }

    static void jump(Player p, long ms) {
        if (p == null || p.getMediaItemCount() == 0) return;
        long d = p.getDuration();
        long to = Math.max(0, p.getCurrentPosition() + ms);
        if (d > 0 && to > d - 500) to = Math.max(0, d - 500);
        p.seekTo(to);
    }
}
