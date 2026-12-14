package cn.suiwen.mobile;

import android.app.AlertDialog;
import android.text.InputType;
import android.widget.*;
import org.json.*;
import java.util.*;

final class ModelSettings {
    private static final String[] KEYS={"temperature","top_p","top_k","repeat_penalty","num_predict"};
    private static final String[] LABELS={"温度 Temperature","采样概率 Top P","候选数 Top K","重复惩罚","单次生成上限（token）"};
    private static final double[] LOW={0,0.01,1,0.5,128}, HIGH={2,1,100,2,3072};

    private static JSONObject read(Archive archive) {
        try { return new JSONObject(archive.get("tuning","{}")); }
        catch(JSONException error) { return new JSONObject(); }
    }

    static JSONObject options(Archive archive,String model) {
        return read(archive).optJSONObject(model);
    }

    static void open(MainActivity host,String model,boolean available) {
        JSONObject all=read(host.archive);
        JSONObject options=all.optJSONObject(model);
        LinearLayout box=host.layout(LinearLayout.VERTICAL);
        box.setPadding(host.dp(22),host.dp(10),host.dp(22),host.dp(10));
        ScrollView scroll=new ScrollView(host);
        scroll.addView(box);
        Switch monitor=new Switch(host);
        monitor.setText("显示实时性能");
        monitor.setChecked(host.monitor());
        monitor.setMinHeight(host.dp(48));
        host.add(box,monitor,0);
        host.add(box,host.text("生成中显示正文接收速度，结束后显示耗时及电脑返回的推理速度。",13,MainActivity.MUTED,false),0);
        host.add(box,host.text(model.isEmpty()?"请先连接并选择模型":model,14,MainActivity.GREEN,true),12);
        host.add(box,host.text(available?"按模型保存，留空沿用默认设置。角色自动续写可能发起多次生成。":
                "当前电脑端未报告参数支持，连接 2.0 电脑端后生效。",13,MainActivity.MUTED,false),5);
        EditText[] fields=new EditText[KEYS.length];
        for(int i=0;i<KEYS.length;i++) {
            host.add(box,host.text(LABELS[i],14,MainActivity.INK,true),8);
            EditText input=fields[i]=new EditText(host);
            input.setSingleLine();
            input.setInputType(InputType.TYPE_CLASS_NUMBER | (whole(i)?0:InputType.TYPE_NUMBER_FLAG_DECIMAL));
            input.setHint(String.format(Locale.ROOT,"%s – %s",LOW[i],HIGH[i]));
            if(options!=null) input.setText(options.optString(KEYS[i]));
            input.setEnabled(!model.isEmpty());
            host.add(box,input,0);
        }
        AlertDialog dialog=new AlertDialog.Builder(host).setTitle("模型参数与性能").setView(scroll)
                .setNeutralButton("重置参数",null).setNegativeButton("取消",null).setPositiveButton("保存",null).show();
        dialog.getButton(-3).setOnClickListener(v->{for(EditText field:fields) field.setText("");});
        dialog.getButton(-1).setOnClickListener(v->{
            JSONObject data=new JSONObject();
            for(int i=0;i<KEYS.length;i++) {
                String value=fields[i].getText().toString().trim().replace(',','.');
                if(value.isEmpty()) continue;
                try {
                    double n=Double.parseDouble(value);
                    if(!Double.isFinite(n) || n<LOW[i] || n>HIGH[i] || (whole(i) && n!=(int)n))
                        throw new IllegalArgumentException();
                    if(whole(i)) data.put(KEYS[i],(int)n);
                    else data.put(KEYS[i],n);
                } catch(Exception invalid) {
                    fields[i].setError("请按范围填写"+(whole(i)?"整数":"数值"));
                    fields[i].requestFocus();
                    return;
                }
            }
            try {
                if(!model.isEmpty()) all.put(model,data.length()==0?null:data);
                Map<String,String> settings=new HashMap<>();
                settings.put("tuning",all.toString());
                settings.put("monitor",String.valueOf(monitor.isChecked()));
                host.archive.change(settings);
                dialog.dismiss();
                host.settingsChanged();
            } catch(JSONException error) { host.toast("参数保存失败"); }
        });
    }
    private static boolean whole(int i) { return i==2 || i==4; }
}
