package cn.suiwen.mobile;

import android.icu.text.BreakIterator;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.widget.TextView;
import java.util.Locale;
import java.util.function.BooleanSupplier;

/** Consume cumulative stream snapshots on display frames, independent of network packet sizes. */
final class PacedText implements Runnable {
    interface Renderer { void render(String text, boolean complete); }

    private final TextView view;
    private final Renderer renderer;
    private final BooleanSupplier current;
    private final boolean enabled;
    private final BreakIterator boundaries = BreakIterator.getCharacterInstance(Locale.ROOT);
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable timeout = this::checkProgress;
    private String target = "";
    private int shown;
    private long lastTick;
    private float frameMs=16.7f;
    private boolean scheduled, stopped;
    private Runnable complete;

    PacedText(TextView view, boolean enabled, BooleanSupplier current, Renderer renderer) {
        this.view = view;
        this.enabled = enabled;
        this.current = current;
        this.renderer = renderer;
    }

    void seed(String previous) {
        target = previous;
        shown = previous.length();
    }

    void offer(String snapshot) {
        if (stopped || snapshot.equals(target)) return;
        if (!snapshot.startsWith(target)) shown = 0;
        target = snapshot;
        if (!enabled || !view.isShown()) {
            shown = target.length();
            renderer.render(target, false);
            return;
        }
        boundaries.setText(target);
        if (!scheduled) {
            if (shown == 0) run();
            else schedule();
        }
    }

    private void schedule() {
        scheduled = true;
        view.postOnAnimation(this);
    }

    @Override public void run() {
        scheduled = false;
        if (stopped || !current.getAsBoolean()) return;
        if (!view.isShown() || view.getWindowVisibility() != View.VISIBLE) {
            flush();
            return;
        }
        // One grapheme per frame under normal load. Bound lag on large bursts or
        // long code blocks by increasing the rate gradually when the queue grows.
        long now = SystemClock.uptimeMillis();
        long interval = now-lastTick;
        if (lastTick!=0 && interval>0 && interval<100)
            frameMs = frameMs*.8f + interval*.2f;
        lastTick = now;
        int remaining = target.length()-shown;
        int steps = shown==0 ? 1 : Math.max(1, Math.round(remaining*frameMs/590f));
        for (int i = 0; i < steps && shown < target.length(); i++) {
            int next = boundaries.following(shown);
            shown = next == BreakIterator.DONE ? target.length() : next;
        }
        if (shown == target.length() && complete != null) {
            flush();
        } else {
            renderer.render(target.substring(0, shown), false);
            if (shown < target.length()) schedule();
        }
    }

    void finish(Runnable action) {
        complete = action;
        if (!scheduled || !view.isShown()) flush();
        else handler.postDelayed(timeout, 650);
    }

    private void checkProgress() {
        if (stopped || !current.getAsBoolean()) return;
        // Only bypass pacing when the app has stopped drawing, e.g. screen off.
        if (SystemClock.uptimeMillis()-lastTick > 500) flush();
        else handler.postDelayed(timeout, 650);
    }

    private void flush() {
        if (stopped || !current.getAsBoolean()) return;
        shown = target.length();
        renderer.render(target, complete != null);
        if (complete != null) {
            stop();
            complete.run();
        }
    }

    void stop() {
        stopped = true;
        view.removeCallbacks(this);
        handler.removeCallbacks(timeout);
    }
}
