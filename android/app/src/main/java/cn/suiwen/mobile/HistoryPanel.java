package cn.suiwen.mobile;

import android.app.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.text.*;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import java.time.LocalDate;
import java.util.Locale;
import static cn.suiwen.mobile.MainActivity.*;

final class HistoryPanel extends LinearLayout {
    private final MainActivity host;
    private final EditText search;
    private final TextView normal, role;
    private final LinearLayout list;
    private final ScrollView scroller;

    HistoryPanel(MainActivity host) {
        super(host);
        this.host = host;
        setOrientation(VERTICAL);
        setGravity(Gravity.TOP);
        setBackgroundColor(WHITE);
        setPadding(dp(14), dp(6), dp(14), dp(8));

        LinearLayout top = host.layout(HORIZONTAL);
        TextView title = host.text("随问", 23, INK, true);
        title.setPadding(dp(10), 0, 0, 0);
        top.addView(title, new LayoutParams(0, -2, 1));
        top.addView(host.icon(R.drawable.ic_close, "关闭侧栏", INK, v -> host.drawer.close()), dp(46), dp(46));
        host.add(this, top, 0);

        search = new EditText(host);
        search.setSingleLine();
        search.setHint("搜索对话");
        search.setHintTextColor(MUTED);
        search.setTextColor(INK);
        search.setTextSize(15);
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        search.setBackground(host.bg(0xfff2f5f4, 15));
        search.setPadding(dp(13), 0, dp(10), 0);
        search.setCompoundDrawables(host.glyph(R.drawable.ic_search, MUTED, 19), null, null, null);
        search.setCompoundDrawablePadding(dp(9));
        search.setOnEditorActionListener((v, action, event) -> {
            if (action != EditorInfo.IME_ACTION_SEARCH) return false;
            host.getSystemService(android.view.inputmethod.InputMethodManager.class)
                    .hideSoftInputFromWindow(getWindowToken(), 0);
            return true;
        });
        LayoutParams field = new LayoutParams(-1, dp(46));
        field.setMargins(0, dp(10), 0, dp(6));
        addView(search, field);
        LinearLayout modes = host.layout(HORIZONTAL);
        modes.setBackground(host.bg(0xffedf3f1,16));
        modes.setPadding(dp(4),dp(4),dp(4),dp(4));
        normal = modeButton("普通对话",false);
        role = modeButton("角色扮演",true);
        modes.addView(normal,new LayoutParams(0,-2,1));
        modes.addView(role,new LayoutParams(0,-2,1));
        host.add(this,modes,6);
        TextView create = item("新对话", R.drawable.ic_compose, GREEN);
        create.setTypeface(Typeface.DEFAULT_BOLD);
        create.setOnClickListener(v -> host.newChat());
        host.add(this, create, 0);
        scroller = new ScrollView(host);
        scroller.setVerticalScrollBarEnabled(false);
        list = host.layout(VERTICAL);
        list.setGravity(Gravity.TOP);
        scroller.addView(list);
        addView(scroller, new LayoutParams(-1, 0, 1));
        View line = new View(host);
        line.setBackgroundColor(DIVIDER);
        addView(line, -1, Math.max(1, dp(1)));
        TextView settings = item("设置", R.drawable.ic_settings, INK);
        settings.setOnClickListener(v -> settings());
        host.add(this, settings, 4);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) { refresh(); scroller.scrollTo(0, 0); }
        });
    }

    private TextView modeButton(String label, boolean roles) {
        TextView tab = host.text(label,14,GREEN,true);
        tab.setGravity(Gravity.CENTER);
        tab.setMinHeight(dp(42));
        tab.setOnClickListener(v -> host.setMode(roles));
        return tab;
    }

    private void mark(TextView tab, boolean selected) {
        tab.setSelected(selected);
        tab.setBackground(host.ripple(selected ? GREEN : Color.TRANSPARENT,13));
        tab.setTextColor(selected ? WHITE : MUTED);
    }

    private int dp(int n) { return host.dp(n); }

    private TextView item(String label, int icon, int color) {
        TextView v = host.text(label, 16, color, false);
        v.setCompoundDrawables(host.glyph(icon, color, 21), null,
                host.glyph(R.drawable.ic_right, MUTED, 16), null);
        v.setCompoundDrawablePadding(dp(12));
        v.setMinHeight(dp(53));
        v.setPadding(dp(12), dp(8), dp(10), dp(8));
        v.setGravity(Gravity.CENTER_VERTICAL);
        v.setBackground(host.ripple(Color.TRANSPARENT, 14));
        return v;
    }

    void prepare() {
        if (search.length() > 0) search.setText("");
        else refresh();
        scroller.scrollTo(0, 0);
    }

    void refresh() {
        mark(normal,!host.roleMode);
        mark(role,host.roleMode);
        search.setHint(host.roleMode?"搜索角色对话":"搜索普通对话");
        list.removeAllViews();
        String filter = search.getText().toString().trim().toLowerCase(Locale.ROOT);
        String previous = "";
        LocalDate today = LocalDate.now();
        for (Conversation conversation : host.history) {
            String title = conversation.title();
            if (conversation.role != null) title = conversation.role.name + "  ·  " + title;
            if (!filter.isEmpty() && !title.toLowerCase(Locale.ROOT).contains(filter)) continue;
            String date = conversation.group(today);
            if (!date.equals(previous)) {
                TextView day = host.text(date, 13, MUTED, true);
                day.setPadding(dp(12), 0, 0, dp(6));
                host.add(list, day, 15);
                previous = date;
            }
            boolean selected = conversation == host.current;
            LinearLayout row = host.layout(HORIZONTAL);
            row.setBackground(host.ripple(selected ? MINT : Color.TRANSPARENT, 13));
            row.setPadding(dp(12), dp(10), dp(12), dp(10));
            row.setMinimumHeight(dp(48));
            TextView label = host.text(title, 15, selected ? GREEN : INK, selected);
            label.setSingleLine();
            label.setEllipsize(TextUtils.TruncateAt.END);
            row.addView(label, new LayoutParams(0, -2, 1));
            TextView time = host.text(conversation.time(), 12, MUTED, false);
            time.setPadding(dp(8), 0, 0, 0);
            row.addView(time);
            row.setOnClickListener(v -> host.switchChat(conversation));
            row.setOnLongClickListener(v -> {
                new AlertDialog.Builder(host).setTitle(label.getText()).setItems(new String[]{"重命名", "删除对话"},
                        (dialog, which) -> {
                            if (which == 0) rename(conversation);
                            else confirm("删除这条对话？", "删除", () -> host.deleteChat(conversation));
                        }).show();
                return true;
            });
            host.add(list, row, 2);
        }
        if (list.getChildCount() == 0) {
            TextView empty = host.text(filter.isEmpty() ? "暂无历史对话" : "没有匹配的对话", 15, MUTED, false);
            empty.setGravity(Gravity.CENTER);
            host.add(list, empty, 40);
        }
    }

    private void rename(Conversation conversation) {
        EditText field = new EditText(host);
        field.setSingleLine();
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(80)});
        field.setText(conversation.title());
        field.selectAll();
        new AlertDialog.Builder(host).setTitle("重命名对话").setView(field)
                .setNegativeButton("取消", null).setPositiveButton("保存", (d, i) -> {
                    String name = field.getText().toString().trim();
                    if (!name.isEmpty() && host.history.contains(conversation)) {
                        conversation.name = name;
                        host.persist(conversation);
                        refresh();
                    }
                }).show();
    }

    private void confirm(String prompt, String action, Runnable confirmed) {
        new AlertDialog.Builder(host).setMessage(prompt).setNegativeButton("取消", null)
                .setPositiveButton(action, (d, i) -> confirmed.run()).show();
    }

    private void settings() {
        Dialog sheet = new Dialog(host);
        sheet.requestWindowFeature(Window.FEATURE_NO_TITLE);
        ScrollView scroll = new ScrollView(host);
        LinearLayout box = host.layout(VERTICAL);
        box.setPadding(dp(14), dp(8), dp(14), dp(24));
        scroll.addView(box);
        scroll.setBackground(host.bg(WHITE, 24));
        LinearLayout header = host.layout(HORIZONTAL);
        TextView title = host.text("设置", 21, INK, true);
        title.setPadding(dp(12), 0, 0, 0);
        header.addView(title, new LayoutParams(0, -2, 1));
        header.addView(host.icon(R.drawable.ic_close, "关闭设置", INK, v -> sheet.dismiss()), dp(48), dp(48));
        host.add(box, header, 0);
        option(box, sheet, "切换模型", R.drawable.ic_layers, false, host::chooseModel);
        option(box, sheet, "模型参数与性能", R.drawable.ic_settings, false, host::tune);
        option(box, sheet, "备份与恢复", R.drawable.ic_copy, false, host::backupMenu);
        Switch pace = new Switch(host);
        pace.setText("逐字显示回答");
        pace.setTextColor(INK);
        pace.setTextSize(16);
        pace.setPadding(dp(12), 0, dp(12), 0);
        pace.setMinHeight(dp(48));
        pace.setChecked(host.paced());
        pace.setOnCheckedChangeListener((v, enabled) -> host.setPaced(enabled));
        host.add(box, pace, 0);
        TextView paceNote = host.text("下次回答生效。关闭后，收到多少就显示多少。", 13, MUTED, false);
        paceNote.setPadding(dp(12), 0, dp(12), dp(8));
        host.add(box, paceNote, 0);
        if (host.streaming()) {
            Switch warm = new Switch(host);
            warm.setText("自动预热模型");
            warm.setTextColor(INK);
            warm.setTextSize(16);
            warm.setPadding(dp(12), 0, dp(12), 0);
            warm.setMinHeight(dp(48));
            warm.setChecked(host.preheat());
            warm.setOnCheckedChangeListener((v, enabled) -> host.setPreheat(enabled));
            host.add(box, warm, 0);
            TextView note = host.text("连接或切换模型时提前加载。空闲后保留约 15 分钟，会占用电脑内存或显存。", 13, MUTED, false);
            note.setPadding(dp(12), 0, dp(12), dp(8));
            host.add(box, note, 0);
        }
        option(box, sheet, "重新连接电脑", R.drawable.ic_refresh, false, host::refresh);
        option(box, sheet, "扫码更新连接地址", R.drawable.ic_link_camera, false, host::scanAddress);
        String kind = host.roleMode ? "角色扮演" : "普通对话";
        option(box, sheet, "清空" + kind + "记录", R.drawable.ic_trash, true, () ->
                confirm("仅清空「" + kind + "」的聊天记录？另一模式的记录会保留。此操作无法撤销。", "清空", host::clearHistory));
        option(box, sheet, "解除手机配对", R.drawable.ic_unlink, true, () ->
                confirm("解除后需重新配对才能聊天。本机聊天记录会保留。", "解除", host::unpair));
        sheet.setContentView(scroll);
        Window w = sheet.getWindow();
        w.setGravity(Gravity.BOTTOM);
        w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        w.setLayout(-1, -2);
        w.setDimAmount(.28f);
        sheet.setCanceledOnTouchOutside(true);
        sheet.show();
        host.enter(scroll, 38);
    }

    private void option(LinearLayout box, Dialog sheet, String label, int icon, boolean destructive, Runnable action) {
        TextView row = item(label, icon, destructive ? 0xffb03d37 : INK);
        row.setOnClickListener(v -> {
            if (!host.idle()) return;
            sheet.dismiss();
            host.drawer.close();
            action.run();
        });
        host.add(box, row, 1);
    }
}
