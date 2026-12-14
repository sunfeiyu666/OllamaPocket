package cn.suiwen.mobile;

import android.animation.*;
import android.content.Context;
import android.os.Build;
import android.view.*;
import android.view.animation.PathInterpolator;
import android.view.inputmethod.InputMethodManager;
import android.widget.FrameLayout;

/** The transcript keeps vertical scrolling until a horizontal drag wins the gesture. */
final class HistoryDrawer extends FrameLayout {
    private final View content, shade, panel;
    private final float density;
    private final int slop;
    private final Runnable onOpen;
    private final ValueAnimator animation = new ValueAnimator();
    private VelocityTracker velocity;
    private float progress, downX, downY, initial;
    private boolean dragging, skip, enabled, targetOpen;
    private Object back;

    HistoryDrawer(Context context, View content, View panel, Runnable onOpen) {
        super(context);
        this.content = content;
        this.panel = panel;
        this.onOpen = onOpen;
        density = getResources().getDisplayMetrics().density;
        slop = ViewConfiguration.get(context).getScaledTouchSlop();
        content.setClickable(true);
        addView(content, -1, -1);
        shade = new View(context);
        shade.setBackgroundColor(0x620a1b19);
        shade.setOnClickListener(v -> close());
        shade.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        addView(shade, -1, -1);
        addView(panel, new LayoutParams(0, -1, Gravity.START));
        panel.setElevation(8 * density);
        panel.setClickable(true);
        if (Build.VERSION.SDK_INT >= 28) panel.setAccessibilityPaneTitle("历史对话");
        panel.setVisibility(INVISIBLE);
        shade.setVisibility(INVISIBLE);
        animation.setInterpolator(new PathInterpolator(0.2f, 0.8f, 0.15f, 1f));
        animation.addUpdateListener(a -> position((Float) a.getAnimatedValue()));
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        panel.getLayoutParams().width = Math.min(Math.round(360 * density), Math.round(width * 0.85f));
        super.onMeasure(widthSpec, heightSpec);
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        position(progress);
    }

    void enableChat(boolean value) {
        enabled = value;
        if (!value) {
            animation.cancel();
            targetOpen = false;
            position(0);
        }
    }

    boolean visible() { return progress > 0 || targetOpen; }
    void open() { if (enabled) settle(true); }
    void close() { settle(false); }

    private void position(float fraction) {
        progress = Math.max(0, Math.min(1, fraction));
        panel.setTranslationX((progress - 1) * panel.getWidth());
        shade.setAlpha(progress);
        boolean showing = progress > 0;
        if (showing == (panel.getVisibility() == VISIBLE)) return;
        shade.setVisibility(showing ? VISIBLE : INVISIBLE);
        panel.setVisibility(showing ? VISIBLE : INVISIBLE);
        content.setImportantForAccessibility(showing ? IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                : IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        if (Build.VERSION.SDK_INT >= 33) updateBack(showing);
    }

    @android.annotation.TargetApi(33)
    private void updateBack(boolean showing) {
        android.window.OnBackInvokedDispatcher dispatcher = findOnBackInvokedDispatcher();
        if (dispatcher == null) return;
        if (showing && back == null) {
            android.window.OnBackInvokedCallback callback = this::close;
            dispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback);
            back = callback;
        } else if (!showing && back != null) {
            dispatcher.unregisterOnBackInvokedCallback((android.window.OnBackInvokedCallback) back);
            back = null;
        }
    }

    private void hideKeyboard() {
        View focus = findFocus();
        if (focus == null) return;
        getContext().getSystemService(InputMethodManager.class).hideSoftInputFromWindow(getWindowToken(), 0);
        focus.clearFocus();
    }

    private void settle(boolean open) {
        animation.cancel();
        if (open && !visible()) onOpen.run();
        targetOpen = open;
        hideKeyboard();
        float end = open ? 1 : 0;
        animation.setFloatValues(progress, end);
        animation.setDuration(130 + Math.round(Math.abs(progress - end) * 155));
        animation.start();
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent event) {
        if (!enabled) return false;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = event.getX();
                downY = event.getY();
                initial = progress;
                dragging = skip = false;
                if (velocity != null) velocity.recycle();
                velocity = VelocityTracker.obtain();
                velocity.addMovement(event);
                break;
            case MotionEvent.ACTION_MOVE:
                if (skip || velocity == null || event.getPointerCount() != 1) return false;
                float dx = event.getX() - downX, dy = event.getY() - downY;
                if (Math.abs(dy) > slop && Math.abs(dx) < 1.45f * Math.abs(dy)) skip = true;
                if (skip || Math.abs(dx) < slop * 1.5f) return false;
                if ((initial == 0 && dx < 0) || (initial == 1 && dx > 0)) {
                    skip = true;
                    return false;
                }
                animation.cancel();
                if (!visible()) onOpen.run();
                hideKeyboard();
                dragging = true;
                return true;
            case MotionEvent.ACTION_CANCEL:
            case MotionEvent.ACTION_UP:
                recycleVelocity();
        }
        return false;
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (!dragging) return super.onTouchEvent(event);
        velocity.addMovement(event);
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_MOVE:
                position(initial + (event.getX() - downX) / Math.max(1, panel.getWidth()));
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                velocity.computeCurrentVelocity(1000);
                float speed = velocity.getXVelocity();
                boolean open = Math.abs(speed) > 450 * density ? speed > 0 : progress > (initial > .5f ? .65f : .35f);
                settle(event.getActionMasked() == MotionEvent.ACTION_CANCEL ? initial > .5f : open);
                dragging = false;
                recycleVelocity();
        }
        return true;
    }

    private void recycleVelocity() {
        if (velocity != null) velocity.recycle();
        velocity = null;
    }

    @Override protected void onDetachedFromWindow() {
        animation.cancel();
        recycleVelocity();
        if (Build.VERSION.SDK_INT >= 33) updateBack(false);
        super.onDetachedFromWindow();
    }
}
