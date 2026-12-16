package com.ansub.tvhome;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.widget.TextView;

// A box's price or change that can roll like an odometer (the "Robinhood" update style): each
// character that changed slides out and its new one slides in, upward for a rise, downward for a
// fall; the unchanged ones stay put. If the length changed (999 to 1,000), the whole text rolls.
// Timed by frame, not by Android's animators, which stop dead when the TV has animations off.
final class TickText extends TextView {
    static final long ROLL_MS = 600;
    // The highlight copy on top (see MarketBoard.withHot), and which highlight is current.
    TextView hot;
    int hotGen;
    private String from;
    private boolean up;
    private long start;

    TickText(Context ctx) { super(ctx); }

    // Call after setText: rolls from the old text to the current one.
    void roll(String old, boolean rise) {
        if (old == null || old.equals(getText().toString())) return;
        from = old;
        up = rise;
        start = System.nanoTime();
        postInvalidateOnAnimation();
    }

    @Override protected void onDraw(Canvas canvas) {
        String to = getText().toString();
        float f = from == null ? 1 : Math.min(1, (System.nanoTime() - start) / 1e6f / ROLL_MS);
        if (f >= 1) {
            from = null;
            super.onDraw(canvas);
            return;
        }
        float e = 1 - (1 - f) * (1 - f) * (1 - f); // ease out: quick start, gentle landing
        Paint p = getPaint();
        p.setColor(getCurrentTextColor());
        Paint.FontMetrics fm = p.getFontMetrics();
        // Where the TextView itself puts the line: its layout's baseline and left edge, after padding
        // and centring.
        android.text.Layout l = getLayout();
        if (l == null) { super.onDraw(canvas); return; }
        float base = getTotalPaddingTop() + l.getLineBaseline(0), dist = (fm.descent - fm.ascent) * (up ? 1 : -1);
        float left = getTotalPaddingLeft() + l.getLineLeft(0), right = getTotalPaddingLeft() + l.getLineRight(0);
        canvas.save();
        canvas.clipRect(0, base + fm.ascent, getWidth(), base + fm.descent); // the line, so digits vanish at its edges
        if (from.length() != to.length()) {
            float mid = (left + right) / 2;
            canvas.drawText(from, mid - p.measureText(from) / 2, base - dist * e, p);
            canvas.drawText(to, mid - p.measureText(to) / 2, base + dist * (1 - e), p);
        } else {
            float x = left;
            for (int i = 0; i < to.length(); i++) {
                String now = to.substring(i, i + 1), was = from.substring(i, i + 1);
                if (now.equals(was)) {
                    canvas.drawText(now, x, base, p);
                } else {
                    canvas.drawText(was, x, base - dist * e, p);
                    canvas.drawText(now, x, base + dist * (1 - e), p);
                }
                x += p.measureText(now);
            }
        }
        canvas.restore();
        postInvalidateOnAnimation();
    }
}
