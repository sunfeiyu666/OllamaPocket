package cn.suiwen.mobile;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import static cn.suiwen.mobile.MainActivity.*;

final class ModelPicker {
    private final MainActivity host;
    private final Dialog dialog;

    ModelPicker(MainActivity host) {
        this.host = host;
        dialog = new Dialog(host, android.R.style.Theme_Material_Light_Dialog_NoActionBar);
    }

    private int dp(int size) { return host.dp(size); }

    void show(List<String> models, String current, JSONObject thinking, Consumer<String> choose) {
        LinearLayout sheet = host.layout(LinearLayout.VERTICAL);
        sheet.setGravity(Gravity.TOP);
        sheet.setPadding(dp(14), dp(16), dp(14), dp(18));
        android.graphics.drawable.GradientDrawable surface = host.bg(WHITE, 0);
        int r = dp(26);
        surface.setCornerRadii(new float[]{r,r,r,r,0,0,0,0});
        sheet.setBackground(surface);

        LinearLayout header = host.layout(LinearLayout.HORIZONTAL);
        header.setPadding(dp(9), 0, 0, 0);
        header.addView(host.text("选择模型", 21, INK, true), new LinearLayout.LayoutParams(0, -2, 1));
        header.addView(host.icon(R.drawable.ic_refresh, "刷新模型列表", GREEN, v -> {
            dialog.dismiss();
            host.refresh();
        }), dp(46), dp(46));
        header.addView(host.icon(R.drawable.ic_close, "关闭", MUTED, v -> dialog.dismiss()), dp(46), dp(46));
        host.add(sheet, header, 0);
        TextView hint = host.text(models.isEmpty() ? "暂无可用模型，请检查电脑连接并刷新" :
                "电脑上的 " + models.size() + " 个模型   ·   长按查看完整名称", 13, MUTED, false);
        hint.setPadding(dp(10), 0, dp(10), dp(9));
        host.add(sheet, hint, 0);

        ScrollView scroll = new ScrollView(host);
        LinearLayout list = host.layout(LinearLayout.VERTICAL);
        scroll.addView(list, -1, -2);
        sheet.addView(scroll, new LinearLayout.LayoutParams(-1, -2, 1));
        for (String name : models) {
            JSONArray modes = thinking.optJSONArray(name);
            boolean canThink = modes != null && (modes.length() > 1 ||
                    modes.length() == 1 && !Boolean.FALSE.equals(modes.opt(0)));
            boolean selected = current.equals(name);
            View row = option(name, selected, canThink);
            row.setOnClickListener(v -> {
                dialog.dismiss();
                if (!selected) choose.accept(name);
            });
            row.setOnLongClickListener(v -> {
                new AlertDialog.Builder(host).setTitle("完整模型名称").setMessage(name)
                        .setNegativeButton("关闭", null)
                        .setPositiveButton("复制名称", (d, which) -> {
                            host.getSystemService(ClipboardManager.class)
                                    .setPrimaryClip(ClipData.newPlainText("模型", name));
                            if (android.os.Build.VERSION.SDK_INT < 33)
                                Toast.makeText(host, "已复制名称", Toast.LENGTH_SHORT).show();
                        }).show();
                return true;
            });
            host.add(list, row, 6);
            if (selected) scroll.post(() -> {
                if (row.getBottom() > scroll.getHeight()) scroll.scrollTo(0, row.getBottom() - scroll.getHeight());
            });
        }

        dialog.setContentView(sheet);
        dialog.setCanceledOnTouchOutside(true);
        Window window = dialog.getWindow();
        window.setGravity(Gravity.BOTTOM);
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setDimAmount(.32f);
        window.setWindowAnimations(android.R.style.Animation_InputMethod);
        window.setLayout(Math.min(dp(560), host.getResources().getDisplayMetrics().widthPixels), -2);
        dialog.show();
    }

    private View option(String name, boolean selected, boolean canThink) {
        LinearLayout row = host.layout(LinearLayout.HORIZONTAL);
        row.setBackground(host.ripple(selected ? MINT : 0xfff6f8f8, 18));
        row.setPadding(dp(13), dp(14), dp(14), dp(14));
        row.setMinimumHeight(dp(78));
        row.setSelected(selected);
        String family = name.toLowerCase(Locale.ROOT);
        boolean qwen = family.contains("qwen"), gemma = family.contains("gemma");
        ImageView badge = new ImageView(host);
        badge.setBackground(host.bg(qwen ? 0xffece9ff : gemma ? 0xffdff0ff : 0xffe1ede9, 14));
        if (qwen || gemma) badge.setImageResource(qwen ? R.drawable.model_orbit : R.drawable.model_gem);
        else badge.setImageDrawable(host.glyph(R.drawable.ic_layers, GREEN, 25));
        badge.setScaleType(ImageView.ScaleType.FIT_CENTER);
        badge.setPadding(dp(8), dp(8), dp(8), dp(8));
        row.addView(badge, dp(44), dp(44));

        LinearLayout info = host.layout(LinearLayout.VERTICAL);
        info.setPadding(dp(12), 0, dp(6), 0);
        row.addView(info, new LinearLayout.LayoutParams(0, -2, 1));
        TextView title = host.text(shortName(name), 16, selected ? GREEN : INK, true);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        info.addView(title, -1, -2);
        String source = "Ollama";
        if (name.startsWith("hf.co/")) {
            int end = name.indexOf('/', 6);
            source = end > 6 ? name.substring(6, end) : "Hugging Face";
            int tag = name.lastIndexOf(':');
            if (tag > end) source += "  ·  " + name.substring(tag + 1);
        }
        TextView sub = host.text(source + (canThink ? "  ·  支持思考" : ""), 12, MUTED, false);
        sub.setMaxLines(2);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        host.add(info, sub, 3);
        if (selected) {
            ImageView check = new ImageView(host);
            check.setImageResource(R.drawable.model_check);
            check.setContentDescription("当前模型");
            row.addView(check, dp(23), dp(23));
        }
        return row;
    }
}
