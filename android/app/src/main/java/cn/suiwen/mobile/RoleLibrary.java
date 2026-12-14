package cn.suiwen.mobile;

import android.app.AlertDialog;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.util.*;
import static cn.suiwen.mobile.MainActivity.*;

final class RoleLibrary {
    private static final String[] ICONS = {"🌌","🦊","🐱","🐳","🌿","🐼","🌙","🌸","☕","🦉","🐧","🪐"};
    private static final int[] TINTS = {0xffe4e8fc,0xffffefd9,0xfff9e7e0,0xffdef2fa,0xffe0f3eb,0xffeee9fd};
    private final MainActivity host;
    private final List<Persona> roles;
    final RoleImages images;

    RoleLibrary(MainActivity host, Vault vault) throws Exception {
        this.host = host;
        images = new RoleImages(host,vault);
        roles = Persona.read(host.archive.get("characters",""));
    }

    private int dp(int n) { return host.dp(n); }

    TextView avatar(int index, int size) {
        int i = Math.floorMod(index, ICONS.length);
        TextView image = host.text(ICONS[i], size / 2, INK, false);
        image.setGravity(Gravity.CENTER);
        image.setIncludeFontPadding(false);
        image.setBackground(host.bg(TINTS[i % TINTS.length], size));
        return image;
    }

    private final class Sheet {
        final Dialog dialog = new Dialog(host, android.R.style.Theme_Material_Light_Dialog_NoActionBar);
        final LinearLayout body = host.layout(LinearLayout.VERTICAL);
        final LinearLayout page = host.layout(LinearLayout.VERTICAL);

        Sheet(String title) {
            GradientDrawable background = host.bg(WHITE, 0);
            int r = dp(26);
            background.setCornerRadii(new float[]{r,r,r,r,0,0,0,0});
            page.setBackground(background);
            page.setPadding(dp(18),dp(12),dp(18),dp(18));
            LinearLayout top = host.layout(LinearLayout.HORIZONTAL);
            top.addView(host.text(title,21,INK,true), new LinearLayout.LayoutParams(0,-2,1));
            top.addView(host.icon(R.drawable.ic_close, "关闭", MUTED, v -> dialog.dismiss()), dp(44),dp(44));
            host.add(page,top,0);
            ScrollView scroll = new ScrollView(host);
            scroll.addView(body,-1,-2);
            body.setPadding(0,0,0,dp(6));
            page.addView(scroll,new LinearLayout.LayoutParams(-1,-2,1));
            dialog.setContentView(page);
            Window window = dialog.getWindow();
            window.setGravity(Gravity.BOTTOM);
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setDimAmount(.32f);
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            window.setWindowAnimations(android.R.style.Animation_InputMethod);
            window.setLayout(Math.min(dp(560),host.getResources().getDisplayMetrics().widthPixels),-2);
            dialog.setCanceledOnTouchOutside(true);
        }

        void button(String title, View.OnClickListener click) {
            TextView action = host.text(title,16,WHITE,true);
            action.setGravity(Gravity.CENTER);
            action.setMinHeight(dp(50));
            action.setBackground(host.ripple(GREEN,17));
            action.setOnClickListener(click);
            host.add(page,action,10);
        }

        EditText field(String name, String value, String hint, int limit, boolean multi) {
            host.add(body,host.text(name,14,INK,true),12);
            EditText edit = new EditText(host);
            edit.setTextSize(15);
            edit.setTextColor(INK);
            edit.setHintTextColor(MUTED);
            edit.setHint(hint);
            edit.setBackground(host.bg(0xfff0f5f3,12));
            edit.setPadding(dp(13),dp(11),dp(13),dp(11));
            edit.setFilters(new InputFilter[]{new InputFilter.LengthFilter(limit)});
            edit.setSingleLine(!multi);
            if (multi) edit.setMaxLines(5);
            edit.setText(value);
            host.add(body,edit,5);
            return edit;
        }
    }

    void prepareImages(List<Conversation> history) { images.removeUnused(roles,history); }

    private ImageView photo(String id) {
        ImageView view = new ImageView(host);
        view.setScaleType(ImageView.ScaleType.CENTER_CROP);
        images.show(view,id);
        return view;
    }

    private FrameLayout portrait(int icon, String file, int size) {
        FrameLayout face = new FrameLayout(host);
        face.setBackground(host.bg(0xffe3f0ea,size));
        face.setClipToOutline(true);
        face.addView(avatar(icon,size),-1,-1);
        face.addView(photo(file),-1,-1);
        return face;
    }

    View portrait(Persona p, boolean mine, int size) {
        return portrait(mine ? p.player : p.avatar,mine ? p.userPhoto : p.portrait,size);
    }

    private FrameLayout banner(String file, int height) {
        FrameLayout frame = new FrameLayout(host);
        frame.setBackground(host.bg(GREEN,20));
        frame.setClipToOutline(true);
        GradientDrawable gradient = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xff456681,0xff216558,0xff79a899});
        View backdrop = new View(host);
        backdrop.setBackground(gradient);
        frame.addView(backdrop,-1,dp(height));
        // Do not let the picked drawable's intrinsic height resize the editor.
        frame.addView(photo(file),-1,dp(height));
        View dim = new View(host);
        dim.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x12001c19,0xaa041b1b}));
        frame.addView(dim,-1,-1);
        return frame;
    }

    View detail(Persona p) {
        FrameLayout hero = banner(p.cover,145);
        LinearLayout info = host.layout(LinearLayout.HORIZONTAL);
        info.setPadding(dp(15),dp(18),dp(15),dp(15));
        info.addView(portrait(p,false,54),dp(54),dp(54));
        LinearLayout labels = host.layout(LinearLayout.VERTICAL);
        labels.setPadding(dp(12),0,dp(4),0);
        TextView title = host.text(p.name,20,WHITE,true);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        host.add(labels,title,0);
        TextView scene = host.text(p.scene.isEmpty() ? "本次设定  ·  约" + p.length + "字" : p.scene,13,WHITE,false);
        scene.setMaxLines(2);
        scene.setEllipsize(TextUtils.TruncateAt.END);
        host.add(labels,scene,3);
        info.addView(labels,new LinearLayout.LayoutParams(0,-2,1));
        ImageView edit = new ImageView(host);
        edit.setImageDrawable(host.glyph(R.drawable.ic_settings,WHITE,20));
        info.addView(edit,dp(24),dp(24));
        hero.addView(info,new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));
        hero.setOnClickListener(v -> { if (host.idle()) edit(p,true); });
        return hero;
    }

    void render(LinearLayout body, Conversation recent) {
        host.add(body,host.text("角色扮演",25,INK,true),12);
        if (recent != null) {
            TextView resume = host.text("继续与" + recent.role.name + "的对话",15,GREEN,true);
            resume.setMaxLines(2);
            resume.setPadding(dp(15),dp(14),dp(14),dp(14));
            resume.setBackground(host.ripple(MINT,16));
            resume.setCompoundDrawables(null,null,host.glyph(R.drawable.ic_right,GREEN,18),null);
            resume.setOnClickListener(v -> host.switchChat(recent));
            host.add(body,resume,16);
        }
        LinearLayout header = host.layout(LinearLayout.HORIZONTAL);
        header.addView(host.text("角色库",18,INK,true),new LinearLayout.LayoutParams(0,-2,1));
        TextView create = host.text("＋ 新建角色",14,GREEN,true);
        create.setPadding(dp(10),dp(10),dp(10),dp(10));
        create.setBackground(host.ripple(0xffedf5f1,14));
        create.setOnClickListener(v -> edit(new Persona(Relay.id(),"","","","","",2,4,150),false));
        header.addView(create);
        host.add(body,header,20);
        host.add(body,host.text("选择角色开启新对话，点右侧图标编辑资料。",13,MUTED,false),7);
        for (Persona p : roles) {
            LinearLayout card = host.layout(LinearLayout.VERTICAL);
            card.setBackground(host.ripple(0xfff0f5f3,18));
            card.setClipToOutline(true);
            if (!p.cover.isEmpty()) card.addView(photo(p.cover),-1,dp(95));
            LinearLayout row = host.layout(LinearLayout.HORIZONTAL);
            row.setPadding(dp(13),dp(15),dp(6),dp(15));
            row.addView(portrait(p,false,50),dp(50),dp(50));
            LinearLayout info = host.layout(LinearLayout.VERTICAL);
            info.setPadding(dp(12),0,dp(4),0);
            TextView name = host.text(p.name,17,INK,true);
            name.setSingleLine();
            name.setEllipsize(TextUtils.TruncateAt.END);
            host.add(info,name,0);
            TextView note = host.text(p.background.isEmpty() ? p.personality : p.background,13,MUTED,false);
            note.setMaxLines(2);
            note.setEllipsize(TextUtils.TruncateAt.END);
            if (note.length() != 0) host.add(info,note,4);
            row.addView(info,new LinearLayout.LayoutParams(0,-2,1));
            row.addView(host.icon(R.drawable.ic_compose,"编辑" + p.name,GREEN,v -> edit(p,false)),dp(44),dp(44));
            card.addView(row,-1,-2);
            card.setOnClickListener(v -> host.startRole(p));
            host.add(body,card,13);
        }
        if (roles.isEmpty()) host.add(body,host.text("还没有角色，点「新建角色」创建第一位。",15,MUTED,false),24);
    }

    private boolean save(Persona before, Persona after) {
        List<Persona> next = new ArrayList<>(roles);
        if (after == null) next.remove(before);
        else if (next.contains(before)) next.set(next.indexOf(before),after);
        else next.add(after);
        try {
            JSONArray data = new JSONArray();
            for (Persona role : next) data.put(role.record());
            host.archive.put("characters",data.toString());
            roles.clear();
            roles.addAll(next);
            return true;
        } catch (Exception e) {
            Toast.makeText(host,"保存失败，请检查可用空间",Toast.LENGTH_SHORT).show();
            return false;
        }
    }

    private void avatarOption(LinearLayout row, String label, int[] selected, String[] files, int slot) {
        LinearLayout tile = host.layout(LinearLayout.HORIZONTAL);
        tile.setPadding(dp(6),dp(4),dp(6),dp(4));
        tile.setBackground(host.ripple(Color.TRANSPARENT,16));
        FrameLayout image = portrait(selected[slot],files[slot],42);
        tile.addView(image,dp(42),dp(42));
        TextView caption = host.text(label,13,GREEN,true);
        caption.setPadding(dp(7),0,0,0);
        tile.addView(caption);
        tile.setOnClickListener(v -> {
            GridLayout grid = new GridLayout(host);
            grid.setColumnCount(4);
            FrameLayout area = new FrameLayout(host);
            area.setPadding(0,dp(12),0,dp(16));
            area.addView(grid,new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER));
            AlertDialog pop = new AlertDialog.Builder(host).setTitle(label).setView(area).create();
            for (int i = 0; i < ICONS.length; i++) {
                int index = i;
                TextView item = avatar(i,46);
                item.setOnClickListener(a -> {
                    selected[slot] = index;
                    files[slot] = "";
                    image.removeAllViews();
                    image.addView(avatar(index,42),-1,-1);
                    image.addView(photo(""),-1,-1);
                    pop.dismiss();
                });
                GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
                lp.width = lp.height = dp(46);
                lp.setMargins(dp(3),dp(3),dp(3),dp(3));
                grid.addView(item,lp);
            }
            pop.setButton(AlertDialog.BUTTON_POSITIVE,"从相册选择",(dialog,which) ->
                    images.pick(false,id -> {
                        if (!tile.isAttachedToWindow()) return;
                        files[slot] = id;
                        images.show((ImageView)image.getChildAt(1),id);
                    }));
            pop.setButton(AlertDialog.BUTTON_NEGATIVE,"取消",(dialog,which) -> {});
            pop.show();
        });
        row.addView(tile,new LinearLayout.LayoutParams(0,-2,1));
    }

    private CheckBox option(Sheet sheet, String label, boolean checked) {
        CheckBox box = new CheckBox(host);
        box.setText(label);
        box.setTextSize(15);
        box.setTextColor(INK);
        box.setButtonTintList(android.content.res.ColorStateList.valueOf(GREEN));
        box.setMinHeight(dp(46));
        box.setChecked(checked);
        host.add(sheet.body,box,0);
        return box;
    }

    private void editField(List<RoleExtras.Field> items, int index, Runnable refresh) {
        boolean editing = index >= 0;
        RoleExtras.Field current = editing ? items.get(index) : new RoleExtras.Field("","","",true,false);
        Sheet sheet = new Sheet(editing ? "编辑状态项" : "添加状态项");
        EditText name = sheet.field("名称",current.name,"例如，信任度、所在地点、随身物品",24,false);
        EditText initial = sheet.field("初始值（选填）",current.initial,"留空时由模型根据剧情决定",80,false);
        CheckBox score = option(sheet,"使用百分制（0–100 的整数）",current.score);
        EditText rule = sheet.field("生成规则（选填）",current.rule,
                "例如，只在兑现承诺时增加，每次最多增加 3 分。",240,true);
        CheckBox enabled = option(sheet,"在角色回复末尾显示",current.enabled);
        if (editing) {
            TextView remove = host.text("删除状态项",15,0xffb34b48,false);
            remove.setGravity(Gravity.CENTER);
            remove.setMinHeight(dp(44));
            remove.setOnClickListener(v -> new AlertDialog.Builder(host)
                    .setMessage("删除「" + current.name + "」？已生成的消息会保留。")
                    .setNegativeButton("取消",null).setPositiveButton("删除",(d,i) -> {
                        items.remove(index);
                        refresh.run();
                        sheet.dialog.dismiss();
                    }).show());
            host.add(sheet.body,remove,8);
        }
        sheet.button(editing ? "完成" : "添加",v -> {
            String label = value(name);
            String error = RoleExtras.nameError(label,items,index);
            if (error != null) { name.setError(error); name.requestFocus(); return; }
            String start = value(initial);
            if (score.isChecked() && !start.isEmpty() && !start.matches("100|[0-9]{1,2}")) {
                initial.setError("请填写 0 到 100 的整数，或留空");
                initial.requestFocus();
                return;
            }
            RoleExtras.Field updated = new RoleExtras.Field(label,value(rule),start,enabled.isChecked(),score.isChecked());
            if (editing) items.set(index,updated);
            else items.add(updated);
            refresh.run();
            sheet.dialog.dismiss();
        });
        sheet.dialog.show();
    }

    private void fieldRows(LinearLayout list, List<RoleExtras.Field> items) {
        list.removeAllViews();
        Runnable refresh = () -> fieldRows(list,items);
        for (int i=0;i<items.size();i++) {
            int index = i;
            RoleExtras.Field item = items.get(i);
            LinearLayout row = host.layout(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(host.ripple(0xfff0f5f3,15));
            row.setPadding(dp(3),dp(8),dp(3),dp(8));
            CheckBox enabled = new CheckBox(host);
            enabled.setContentDescription("显示" + item.name);
            enabled.setButtonTintList(android.content.res.ColorStateList.valueOf(GREEN));
            enabled.setChecked(item.enabled);
            enabled.setOnCheckedChangeListener((button,on) -> items.set(index,item.enabled(on)));
            row.addView(enabled,dp(44),dp(44));
            LinearLayout labels = host.layout(LinearLayout.VERTICAL);
            labels.addView(host.text(item.name,15,INK,true));
            TextView description = host.text(item.description(),12,MUTED,false);
            description.setMaxLines(2);
            description.setEllipsize(TextUtils.TruncateAt.END);
            host.add(labels,description,2);
            row.addView(labels,new LinearLayout.LayoutParams(0,-2,1));
            if (i>0) {
                ImageButton up = host.icon(R.drawable.ic_down,"上移" + item.name,MUTED,v -> {
                    Collections.swap(items,index,index-1);
                    refresh.run();
                });
                up.setRotation(180);
                row.addView(up,dp(44),dp(44));
            }
            View.OnClickListener edit = v -> editField(items,index,refresh);
            row.setOnClickListener(edit);
            row.addView(host.icon(R.drawable.ic_compose,"编辑" + item.name,GREEN,edit),dp(44),dp(44));
            host.add(list,row,8);
        }
    }

    private void editExtras(RoleExtras initial, java.util.function.Consumer<RoleExtras> apply) {
        Sheet sheet = new Sheet("增强设定");
        host.add(sheet.body,host.text("勾选要显示的状态，点名称编辑。状态附在回复末尾，不占正文字数。",14,MUTED,false),6);
        List<RoleExtras.Field> items = new ArrayList<>(initial.items);
        LinearLayout list = host.layout(LinearLayout.VERTICAL);
        host.add(sheet.body,list,2);
        fieldRows(list,items);
        TextView create = host.text("＋ 添加状态项",15,GREEN,true);
        create.setGravity(Gravity.CENTER);
        create.setMinHeight(dp(46));
        create.setBackground(host.ripple(MINT,14));
        create.setOnClickListener(v -> editField(items,-1,() -> fieldRows(list,items)));
        host.add(sheet.body,create,10);
        EditText prompt = sheet.field("自定义提示词（选填）",initial.custom,
                "例如，所有状态都要延续上一轮的情节。",500,true);
        host.add(sheet.body,host.text("⚠ 增强设定会追加到每轮消息末尾。自定义提示词排在最后，会要求模型优先遵循。",13,MUTED,false),8);
        sheet.button("完成",v -> {
            apply.accept(new RoleExtras(items,value(prompt)));
            sheet.dialog.dismiss();
        });
        sheet.dialog.show();
    }

    void edit(Persona p, boolean local) {
        boolean existing = roles.contains(p);
        Sheet sheet = new Sheet(local ? "本次对话设定" : existing ? "编辑角色" : "新建角色");
        LinearLayout avatars = host.layout(LinearLayout.HORIZONTAL);
        int[] selected = {p.avatar, p.player};
        String[] files = {p.portrait,p.userPhoto,p.cover};
        FrameLayout cover = banner(files[2],116);
        TextView change = host.text("更换背景图",14,WHITE,true);
        change.setBackground(host.bg(0x660c2524,18));
        change.setPadding(dp(14),dp(8),dp(14),dp(8));
        cover.addView(change,new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER));
        cover.setOnClickListener(v -> {
            Runnable choose = () -> images.pick(true,id -> {
                if (!cover.isAttachedToWindow()) return;
                files[2] = id;
                images.show((ImageView)cover.getChildAt(1),id);
            });
            if (files[2].isEmpty()) choose.run();
            else new AlertDialog.Builder(host).setTitle("角色背景图")
                    .setItems(new String[]{"从相册选择","恢复默认背景"},(d,option) -> {
                        if (option == 0) choose.run();
                        else {
                            files[2] = "";
                            images.show((ImageView)cover.getChildAt(1),"");
                        }
                    }).show();
        });
        host.add(sheet.body,cover,6);
        avatarOption(avatars,"角色头像",selected,files,0);
        avatarOption(avatars,"我的头像",selected,files,1);
        host.add(sheet.body,avatars,6);
        EditText name = sheet.field("名字",p.name,"角色叫什么？",32,false);
        EditText scene = sheet.field("当前场景",p.scene,"时间、地点或正在发生的事",400,true);
        host.add(sheet.body,host.text("叙述视角",14,INK,true),12);
        RadioGroup perspective = new RadioGroup(host);
        perspective.setOrientation(LinearLayout.HORIZONTAL);
        for(String label : new String[]{"第一人称","第三人称"}) {
            RadioButton choice = new RadioButton(host);
            choice.setId(View.generateViewId());
            choice.setText(label);
            choice.setTextColor(INK);
            choice.setTextSize(15);
            choice.setButtonTintList(android.content.res.ColorStateList.valueOf(GREEN));
            perspective.addView(choice,new RadioGroup.LayoutParams(0,dp(46),1));
        }
        host.add(sheet.body,perspective,4);
        int firstId = perspective.getChildAt(0).getId();
        TextView sample = host.text("",13,MUTED,false);
        host.add(sheet.body,sample,0);
        Runnable preview = () -> {
            String who=perspective.getCheckedRadioButtonId()==firstId?"我":
                    (value(name).isEmpty()?"角色":value(name));
            sample.setText(who+"推开窗，望向夜空。“今晚的星星真亮。”");
        };
        perspective.setOnCheckedChangeListener((group,id)->preview.run());
        name.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s,int start,int count,int after) {}
            public void onTextChanged(CharSequence s,int start,int before,int count) { preview.run(); }
            public void afterTextChanged(Editable value) {}
        });
        perspective.check(perspective.getChildAt(p.firstPerson?0:1).getId());
        EditText length = sheet.field("每次回复的目标字数（20–1000）",String.valueOf(p.length),"150",4,false);
        length.setInputType(InputType.TYPE_CLASS_NUMBER);
        EditText traits = sheet.field("性格",p.personality,"性格特点、说话习惯",400,true);
        EditText background = sheet.field("背景",p.background,"身份、经历和与你的关系",1000,true);
        EditText opening = sheet.field("开场白",p.greeting,"他笑着挥了挥手。“好久不见！”",600,true);
        if (local && host.current.messages.length() > 0) opening.setEnabled(false);
        RoleExtras[] extras = {p.extras};
        LinearLayout more = host.layout(LinearLayout.HORIZONTAL);
        more.setGravity(Gravity.CENTER_VERTICAL);
        more.setBackground(host.ripple(0xffedf5f2,14));
        more.setPadding(dp(13),dp(12),dp(13),dp(12));
        LinearLayout labels = host.layout(LinearLayout.VERTICAL);
        labels.addView(host.text("增强设定",15,GREEN,true));
        TextView summary = host.text(p.extras.summary(),13,MUTED,false);
        host.add(labels,summary,3);
        more.addView(labels,new LinearLayout.LayoutParams(0,-2,1));
        more.addView(host.text("›",22,GREEN,false));
        more.setOnClickListener(v -> editExtras(extras[0],updated -> {
            extras[0] = updated;
            summary.setText(updated.summary());
        }));
        host.add(sheet.body,more,14);
        if (existing && !local) {
            TextView remove = host.text("删除角色",15,0xffb34b48,false);
            remove.setGravity(Gravity.CENTER);
            remove.setMinHeight(dp(44));
            remove.setOnClickListener(v -> new AlertDialog.Builder(host)
                    .setMessage("从角色库删除「" + p.name + "」？已有对话会保留。")
                    .setNegativeButton("取消",null).setPositiveButton("删除",(d,i) -> {
                        if (save(p,null)) { sheet.dialog.dismiss(); host.refreshLibrary(); }
                    }).show());
            host.add(sheet.body,remove,12);
        }
        sheet.button(local ? "应用到本次对话" : existing ? "保存角色" : "保存并开始对话", v -> {
            if (images.busy()) {
                Toast.makeText(host,"图片处理中，请稍候",Toast.LENGTH_SHORT).show();
                return;
            }
            String title = value(name);
            if (title.isEmpty()) { name.setError("请填写名字"); name.requestFocus(); return; }
            int target;
            try { target = Integer.parseInt(value(length)); }
            catch (NumberFormatException invalid) { target = 0; }
            if (target < 20 || target > 1000) {
                length.setError("请输入 20 到 1000 的整数");
                length.requestFocus();
                return;
            }
            Persona updated = new Persona(p.id,title,value(traits),value(background),value(opening),
                    value(scene),selected[0],selected[1],target,files[0],files[1],files[2],extras[0],
                    perspective.getCheckedRadioButtonId()==firstId);
            if (!local && !save(p,updated)) return;
            sheet.dialog.dismiss();
            if (local) host.applyRole(updated);
            else if (existing) host.refreshLibrary();
            else host.startRole(updated);
        });
        sheet.dialog.show();
    }

    private static String value(EditText field) { return field.getText().toString().trim(); }
}
