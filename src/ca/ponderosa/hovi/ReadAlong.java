// SPDX-License-Identifier: Apache-2.0
package ca.ponderosa.hovi;

import android.content.Context;
import android.os.SystemClock;
import android.text.Layout;
import android.view.View;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Holds the turn's words and scrolls them along as the answer is read out, so a long answer that doesn't fit keeps the
 * part being spoken in view. KS tells a skin when the answer starts and stops playing (voice.state responding) but not
 * where in it the voice is (SDK 1), so the place is estimated from the time spoken and a speaking rate. The scroll
 * eases towards that place every frame, and to the end once the answer has been spoken. Touches never reach it: the
 * overlay isn't touchable.
 */
final class ReadAlong extends ScrollView {
    /** Where the voice is in the answer. */
    interface Clock {
        /** Characters of the answer read out so far: 0 before it plays, infinity once all of it has. */
        float spoken();
        /** True while the answer plays, so the place keeps moving. */
        boolean speaking();
    }

    /** How far down the view the line being read sits: a little above the middle, so the next lines show below it. */
    private static final float ANCHOR = 0.3f;
    /** How quickly the scroll catches up with the place being read, in ms: about a line's glide. */
    private static final float EASE_MS = 450;

    private final TextView answer;
    private final Clock clock;
    /** The most the view may grow to, in px, or 0 for no cap. */
    private int maxHeight;
    private float y;
    private long lastFrame;
    private boolean running;
    private final Runnable frame = this::frame;

    ReadAlong(Context context, TextView answer, Clock clock) {
        super(context);
        this.answer = answer;
        this.clock = clock;
        setVerticalScrollBarEnabled(false);
        setOverScrollMode(OVER_SCROLL_NEVER);
        setVerticalFadingEdgeEnabled(true);
        setFocusable(false);
    }

    /** Cap the height, such as three lines in the docked bubble. 0 lets it take what its parent gives. */
    void maxHeight(int px) {
        if (px == maxHeight) return;
        maxHeight = px;
        requestLayout();
    }

    /** A new turn: back to the top at once. */
    void reset() {
        y = 0;
        scrollTo(0, 0);
        kick();
    }

    /** Start following again, after the words, the layout or the voice changed. Cheap when nothing overflows. */
    void kick() {
        if (running || !isAttachedToWindow()) return;
        running = true;
        lastFrame = 0;
        postOnAnimation(frame);
    }

    @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        if (maxHeight > 0) {
            int mode = MeasureSpec.getMode(heightMeasureSpec);
            int size = MeasureSpec.getSize(heightMeasureSpec);
            heightMeasureSpec = MeasureSpec.makeMeasureSpec(mode == MeasureSpec.UNSPECIFIED ? maxHeight : Math.min(size, maxHeight), MeasureSpec.AT_MOST);
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        kick();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        kick();
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(frame);
        running = false;
        super.onDetachedFromWindow();
    }

    private void frame() {
        running = false;
        View content = getChildAt(0);
        if (content == null || !isAttachedToWindow()) return;
        int view = getHeight() - getPaddingTop() - getPaddingBottom();
        int max = Math.max(0, content.getHeight() - view);
        long now = SystemClock.uptimeMillis();
        float dt = lastFrame == 0 ? 16 : Math.min(100, now - lastFrame);
        lastFrame = now;
        float target = max == 0 ? 0 : target(max, view);
        y += (target - y) * (1 - (float) Math.exp(-dt / EASE_MS));
        if (Math.abs(target - y) < 0.5f) y = target;
        y = Math.max(0, Math.min(max, y));
        int scroll = Math.round(y);
        if (scroll != getScrollY()) scrollTo(0, scroll);
        // Keep going while the place moves or the scroll hasn't caught up; a layout or a new word starts it again
        if (y != target || (max > 0 && clock.speaking())) {
            running = true;
            postOnAnimation(frame);
        }
    }

    /** The scroll that puts the place being read at ANCHOR: between lines, in proportion to the characters. */
    private float target(int max, int view) {
        float spoken = clock.spoken();
        if (spoken <= 0) return 0;
        Layout layout = answer.getLayout();
        CharSequence text = answer.getText();
        // No answer to follow: the top while it plays, the end after
        if (text.length() == 0 || answer.getVisibility() != VISIBLE) return spoken == Float.POSITIVE_INFINITY ? max : 0;
        // All of it read: the end, actions and all
        if (spoken >= text.length()) return max;
        if (layout == null) return 0;
        int offset = (int) spoken;
        int line = layout.getLineForOffset(offset);
        int start = layout.getLineStart(line);
        int end = layout.getLineEnd(line);
        float within = end > start ? Math.min(1, (spoken - start) / (end - start)) : 0;
        float lineY = layout.getLineTop(line) + within * (layout.getLineBottom(line) - layout.getLineTop(line));
        float top = answer.getTotalPaddingTop();
        for (View v = answer; v != null && v != this; v = v.getParent() instanceof View ? (View) v.getParent() : null) top += v.getTop();
        return Math.max(0, Math.min(max, top + lineY - view * ANCHOR));
    }
}
