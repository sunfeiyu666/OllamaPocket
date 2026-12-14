package cn.suiwen.mobile;

import android.graphics.Typeface;
import android.view.*;
import android.widget.*;
import static cn.suiwen.mobile.MainActivity.*;

/** Displays model-provided thinking separately from the answer. */
final class ThinkingView extends LinearLayout {
    private final TextView label, detail;
    private final ImageView arrow;
    private boolean expanded, finished;

    ThinkingView(MainActivity host, boolean completed) {
        super(host);
        setOrientation(VERTICAL);
        setGravity(Gravity.TOP);
        finished = completed;
        expanded = !completed;
        LinearLayout header = host.layout(HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setMinimumHeight(host.dp(42));
        header.setBackground(host.ripple(0xffeff5f3, 14));
        header.setPadding(host.dp(12), 0, host.dp(12), 0);
        label = host.text("", 14, GREEN, false);
        label.setTypeface(Typeface.DEFAULT_BOLD);
        label.setCompoundDrawables(host.glyph(R.drawable.ic_think, GREEN, 18), null, null, null);
        label.setCompoundDrawablePadding(host.dp(7));
        header.addView(label);
        arrow = new ImageView(host);
        arrow.setImageDrawable(host.glyph(R.drawable.ic_chevron, GREEN, 16));
        LayoutParams icon = new LayoutParams(host.dp(16), host.dp(16));
        icon.leftMargin = host.dp(7);
        header.addView(arrow, icon);
        addView(header, -2, -2);
        LinearLayout block = host.layout(HORIZONTAL);
        View rule = new View(host);
        rule.setBackgroundColor(0xffc1d9d2);
        block.addView(rule, host.dp(2), -1);
        detail = host.text("", 14, MUTED, false);
        detail.setTextIsSelectable(true);
        detail.setPadding(host.dp(12), 0, host.dp(4), 0);
        detail.setLineSpacing(host.dp(3), 1.02f);
        block.addView(detail, -1, -2);
        block.setPadding(host.dp(9), host.dp(11), 0, host.dp(4));
        addView(block, -1, -2);
        setPadding(0, 0, 0, host.dp(9));
        header.setOnClickListener(v -> {
            expanded = !expanded;
            if (expanded) host.readThought();
            update(false);
            if (expanded) host.enter(block, 5);
        });
        update(true);
    }

    void collapse() {
        expanded = false;
        update(true);
    }

    void show(String text, boolean answered) {
        if (!text.contentEquals(detail.getText())) detail.setText(text);
        if (answered && !finished) {
            finished = true;
            expanded = false;
            update(false);
        }
    }

    private void update(boolean initial) {
        label.setText(finished ? "已思考" : "思考中…");
        getChildAt(0).setContentDescription((expanded ? "收起" : "展开") + "思考过程");
        getChildAt(1).setVisibility(expanded ? VISIBLE : GONE);
        float angle = expanded ? 180f : 0f;
        if (initial) arrow.setRotation(angle);
        else arrow.animate().rotation(angle).setDuration(170).start();
    }
}
