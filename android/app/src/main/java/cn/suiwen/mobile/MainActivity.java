package cn.suiwen.mobile;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.text.InputType;
import android.util.TypedValue;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import org.json.*;
import java.util.*;
import java.util.concurrent.*;

public class MainActivity extends Activity {
    static final int BG=0xfffcfdfc, INK=0xff172f2b, GREEN=0xff11685b, MUTED=0xff59706b;
    static final int MINT=0xffe1f2ec, DIVIDER=0xffe1e8e5, WHITE=Color.WHITE;
    private final ExecutorService workers=Executors.newFixedThreadPool(3);
    private final List<String> models=new ArrayList<>();
    private Vault vault;
    Archive archive;
    private Backups backups;
    private Relay relay;
    private String code="", model="", savedAddress="";
    List<Conversation> history=new ArrayList<>();
    Conversation current=new Conversation();
    HistoryDrawer drawer;
    private HistoryPanel panel;
    private Replies replies;
    private TextView thinkChip, lengthChip;
    private LinearLayout tools, composer;
    boolean roleMode;
    private List<Conversation> regularHistory, roleHistory;
    private Conversation lastRegular, lastRole;
    private RoleLibrary library;
    private boolean rolesAvailable;
    private JSONObject thinking=new JSONObject(), preferences=new JSONObject();
    private Object selectedThink;
    private boolean streamAvailable, warm;
    private boolean resumable;
    private boolean tuningAvailable, connecting, foreground, watching;
    private long lastCheck;
    private int failures;
    private android.net.Network previousNetwork;
    private boolean networkLost;
    private final Handler networkHandler=new Handler(Looper.getMainLooper());
    private final Runnable reconnect=()->{
        if(foreground && relay!=null && this.input!=null && this.active.isEmpty() && !connecting) refresh();
    };
    private final android.net.ConnectivityManager.NetworkCallback networks=
            new android.net.ConnectivityManager.NetworkCallback() {
        @Override public void onAvailable(android.net.Network network) {
            networkHandler.post(()->{
                if(!foreground) return;
                boolean changed=networkLost || (previousNetwork!=null && !previousNetwork.equals(network));
                networkLost=false;
                previousNetwork=network;
                if(changed && relay!=null && !active.isEmpty()) relay.networkChanged(workers);
                if(changed || failures>0 || SystemClock.elapsedRealtime()-lastCheck>15000)
                    scheduleRefresh(500);
            });
        }
        @Override public void onLost(android.net.Network network) {
            networkHandler.post(()->{
                if(previousNetwork!=null && !previousNetwork.equals(network)) return;
                networkLost=true;
                if(foreground && input!=null && active.isEmpty()) {
                    failures=Math.max(failures,1);
                    status.setText("网络切换中…");
                    scheduleRefresh(2000);
                }
            });
        }
    };

    private void scheduleRefresh(long delay) {
        networkHandler.removeCallbacks(reconnect);
        if(foreground && input!=null) networkHandler.postDelayed(reconnect,delay);
    }
    @Override protected void onStart() {
        super.onStart();
        foreground=true;
        if(!watching) {
            try {
                getSystemService(android.net.ConnectivityManager.class).registerDefaultNetworkCallback(networks);
                watching=true;
            } catch(RuntimeException unavailable) { watching=false; }
        }
        if(failures>0 || SystemClock.elapsedRealtime()-lastCheck>45000) scheduleRefresh(600);
    }
    @Override protected void onStop() {
        foreground=false;
        networkHandler.removeCallbacks(reconnect);
        if(watching) {
            getSystemService(android.net.ConnectivityManager.class).unregisterNetworkCallback(networks);
            watching=false;
        }
        super.onStop();
    }
    private LiveReply interrupted, running;
    private String activePrompt="";
    private boolean paced=true;
    private int warmAttempt;
    private ImageButton send, jump;
    private int screenVersion;
    private boolean jumpShown;
    private final android.animation.ValueAnimator follow=new android.animation.ValueAnimator();
    private LinearLayout root, transcript;
    private EditText input;
    private TextView status, selector;
    private ScrollView scroll;
    private volatile String active="";
    private int attempt;
    private boolean nearBottom=true;

    int dp(int n) { return Math.round(n*getResources().getDisplayMetrics().density); }
    LinearLayout layout(int direction) {
        LinearLayout box=new LinearLayout(this);
        box.setOrientation(direction);
        box.setGravity(Gravity.CENTER_VERTICAL);
        return box;
    }
    GradientDrawable bg(int color,int radius) {
        GradientDrawable shape=new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        return shape;
    }
    TextView text(String s,int size,int color,boolean bold) {
        TextView v=new TextView(this);
        v.setText(s);
        v.setTextColor(color);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP,size);
        v.setLineSpacing(dp(3),1);
        if(bold) v.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return v;
    }
    private TextView button(String s,boolean filled,View.OnClickListener click) {
        TextView v=text(s,15,filled?WHITE:GREEN,true);
        v.setGravity(Gravity.CENTER);
        v.setMinHeight(dp(48));
        v.setPadding(dp(13),dp(6),dp(13),dp(6));
        v.setBackground(bg(filled?GREEN:Color.TRANSPARENT,18));
        v.setOnClickListener(click);
        return v;
    }
    void add(LinearLayout box,View v,int top) {
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,-2);
        params.topMargin=dp(top);
        box.addView(v,params);
    }
    android.graphics.drawable.Drawable glyph(int id,int color,int size) {
        android.graphics.drawable.Drawable d=getDrawable(id).mutate();
        d.setTint(color);
        d.setBounds(0,0,dp(size),dp(size));
        return d;
    }
    android.graphics.drawable.RippleDrawable ripple(int base,int radius) {
        return new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x2111685b),bg(base,radius),bg(WHITE,radius));
    }
    ImageButton icon(int id,String description,int color,View.OnClickListener click) {
        ImageButton v=new ImageButton(this);
        v.setImageDrawable(glyph(id,color,24));
        v.setContentDescription(description);
        v.setBackground(ripple(Color.TRANSPARENT,24));
        v.setPadding(0,0,0,0);
        v.setOnClickListener(click);
        return v;
    }
    void enter(View v,int offset) {
        v.animate().cancel();
        v.setAlpha(0);
        v.setTranslationY(dp(offset));
        v.animate().alpha(1).translationY(0).setDuration(220)
            .setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f)).start();
    }
    void toast(String value) { Toast.makeText(this,value,Toast.LENGTH_LONG).show(); }
    private void onScreen(Runnable r) {
        runOnUiThread(() -> { if (!isFinishing() && !isDestroyed()) r.run(); });
    }
    private void store(String name,String value) {
        try { vault.save(name,value); }
        catch(Exception e) { toast("手机保存失败，请检查可用空间"); }
    }
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        root=layout(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        panel=new HistoryPanel(this);
        drawer=new HistoryDrawer(this,root,panel,panel::prepare);
        replies=new Replies(this);
        FrameLayout frame=new FrameLayout(this);
        frame.setBackgroundColor(BG);
        frame.setFitsSystemWindows(true);
        frame.addView(drawer,-1,-1);
        if (Build.VERSION.SDK_INT>=35) {
            frame.setOnApplyWindowInsetsListener((v,insets) -> {
                android.graphics.Insets edges=insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime() | WindowInsets.Type.displayCutout());
                v.setPadding(edges.left,edges.top,edges.right,edges.bottom);
                return WindowInsets.CONSUMED;
            });
        }
        setContentView(frame);
        drawer.enableChat(false);
        add(root,text("正在打开本地记录…",16,MUTED,false),32);
        Archive.DISK.execute(()->{
            try {
                vault=new Vault(this);
                Archive data=new Archive(this,vault,()->onScreen(()->toast("写入失败，请检查空间并及时备份")));
                data.open();
                List<Conversation> chats=ChatRecords.conversations(data.snapshot());
                runOnUiThread(()->{
                    if(isFinishing() || isDestroyed()) { data.close(); return; }
                    archive=data;
                    openChats(chats);
                });
            } catch(Exception e) { onScreen(this::storageError); }
        });
    }
    private void storageError() {
        root.removeAllViews();
        add(root,text("无法读取本机数据。请解锁手机并检查可用空间。",16,INK,false),32);
        add(root,button("重新打开",true,v->recreate()),12);
    }
    private void openChats(List<Conversation> chats) {
        root.removeAllViews();
        try {
            backups=new Backups(this,vault,archive);
            library=new RoleLibrary(this,vault);
            loadHistories(chats);
            model=vault.read("model","");
            preferences=new JSONObject(vault.read("thinking","{}"));
            warm=Boolean.parseBoolean(vault.read("preheat","false"));
            paced=Boolean.parseBoolean(vault.read("paced","true"));
            String[] saved=vault.read("connection","").split("\\|",-1);
            if(saved.length==2) {
                code=saved[0];
                savedAddress=saved[1];
                relay=new Relay(code,savedAddress);
                chat();
                refresh();
            } else pair();
        } catch(Exception ex) {
            storageError();
        }
    }
    private void loadHistories(List<Conversation> chats) throws Exception {
        regularHistory=new ArrayList<>();
        roleHistory=new ArrayList<>();
        for(Conversation c:chats) (c.role==null?regularHistory:roleHistory).add(c);
        library.prepareImages(roleHistory);
        roleMode=Boolean.parseBoolean(vault.read("roleMode","false"));
        history=roleMode?roleHistory:regularHistory;
        lastRegular=regularHistory.isEmpty()?new Conversation():regularHistory.get(0);
        lastRole=roleHistory.isEmpty()?null:roleHistory.get(0);
        current=roleMode?(lastRole==null?new Conversation():lastRole):lastRegular;
    }

    private void pair() {
        drawer.enableChat(false);
        root.removeAllViews();
        ScrollView page=new ScrollView(this);
        page.setFillViewport(true);
        LinearLayout card=layout(LinearLayout.VERTICAL);
        card.setPadding(dp(28),dp(34),dp(28),dp(32));
        ImageView mark=new ImageView(this);
        mark.setImageResource(R.drawable.mark);
        card.addView(mark,dp(64),dp(64));
        add(card,text("随问",34,INK,true),20);
        add(card,text("连接你的电脑",23,INK,true),32);
        add(card,text("电脑上打开「随问」，选择「手机配对」，然后用本机扫描二维码。",16,MUTED,false),10);
        add(card,button("扫码配对",true,v -> scan()),30);
        add(card,button("手动输入配对码",false,v -> manual()),8);
        add(card,button("备份与恢复",false,v -> backupMenu()),4);
        status=text("",14,GREEN,false);
        status.setGravity(Gravity.CENTER);
        add(card,status,12);
        page.addView(card);
        root.addView(page,-1,-1);
    }
    private void scan() {
        if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA},1);
        } else startActivityForResult(new Intent(this,ScanActivity.class),2);
    }
    void scanAddress() {
        new AlertDialog.Builder(this).setTitle("更新连接地址")
            .setMessage("在已配对的电脑上点击「显示配对码」，扫描最新二维码。原来的配对和聊天记录会保留。")
            .setPositiveButton("扫码",(d,i)->scan()).setNegativeButton("取消",null).show();
    }
    @Override public void onRequestPermissionsResult(int request,String[] names,int[] result) {
        super.onRequestPermissionsResult(request,names,result);
        if(request==1 && result.length>0 && result[0]==PackageManager.PERMISSION_GRANTED) scan();
        else if(input==null) manual();
        else toast("请允许使用相机后再扫码");
    }
    @Override protected void onActivityResult(int req,int result,Intent data) {
        super.onActivityResult(req,result,data);
        if(backups!=null && backups.result(req,result,data)) return;
        if(req==RoleImages.PICK) {
            if(library!=null) library.images.result(result,data);
            return;
        }
        if(req==2 && result==RESULT_OK && data!=null) {
            String[] parts=data.getStringExtra("code").split("\\|",-1);
            if(parts.length!=3) return;
            if(input==null) connect(parts[1],parts[2]);
            else if(!code.equals(parts[1])) toast("这不是当前的配对码，已保留原连接");
            else if(idle()) refresh(parts[2]);
        }
    }
    private void manual() {
        EditText field=new EditText(this);
        field.setSingleLine();
        field.setHint("32 位配对码");
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        new AlertDialog.Builder(this).setTitle("输入电脑上的配对码").setView(field)
            .setPositiveButton("连接",(d,w)->connect(field.getText().toString().toLowerCase(Locale.ROOT).replaceAll("[\\s-]",""),""))
            .setNegativeButton("取消",null).show();
    }
    private void connect(String secret,String address) {
        if(!secret.matches("[0-9a-f]{32}")) { toast("请核对电脑上的 32 位配对码"); return; }
        relay=new Relay(secret,address);
        code=secret;
        refresh();
    }
    void refresh() {
        refresh(null);
    }
    private void refresh(String scanned) {
        if(relay==null) return;
        connecting=true;
        lastCheck=SystemClock.elapsedRealtime();
        networkHandler.removeCallbacks(reconnect);
        int current=++attempt;
        warmAttempt++;
        Relay client=relay;
        status.setText("正在连接电脑…");
        workers.execute(()->{
            try {
                JSONObject result=scanned==null?client.call(new JSONObject().put("op","models")):
                        client.checkAddress(scanned);
                if (result.has("error")) throw new Exception(result.getString("error"));
                JSONArray items=result.getJSONArray("models");
                List<String> choices=new ArrayList<>();
                for(int i=0;i<items.length();i++) choices.add(items.getString(i));
                onScreen(()->{
                    if(current!=attempt) return;
                    connecting=false;
                    failures=0;
                    tuningAvailable=result.optInt("tuning")==1;
                    savedAddress=client.base;
                    store("connection",code+"|"+savedAddress);
                    models.clear();
                    models.addAll(choices);
                    if(!result.optBoolean("offline") && !models.contains(model)) {
                        model=models.isEmpty()?"":models.get(0);
                        for(String option:models) if(option.contains("IamLucif3r/Qwen3-4B")) model=option;
                    }
                    rolesAvailable=result.optInt("roles")==1;
                    streamAvailable=result.optInt("stream")==1;
                    resumable=result.optBoolean("resume");
                    thinking=result.optJSONObject("thinking");
                    if(thinking==null) thinking=new JSONObject();
                    if(input==null) chat();
                    showModes();
                    selector.setText(model.isEmpty()?"选择模型":shortName(model));
                    if(active.isEmpty()) status.setText(models.isEmpty()?"没有可用模型，点此刷新":"●  电脑已连接");
                    if(result.optBoolean("offline")) {
                        if(active.isEmpty()) status.setText("已配对 · 请启动 Ollama");
                        failures=1;
                        scheduleRefresh(15000);
                    }
                    if(scanned!=null) toast("电脑地址已更新");
                    updateSend();
                    if(!result.optBoolean("offline")) warmModel();
                });
            } catch(Exception error) {
                onScreen(()->{
                    if(current!=attempt) return;
                    connecting=false;
                    if(active.isEmpty()) status.setText(input==null?Relay.describe(error):"正在等待重连 · 点此重试");
                    if(input!=null && active.isEmpty()) {
                        if(++failures==1) toast(Relay.describe(error));
                        scheduleRefresh(Math.min(60000L,3000L<<Math.min(5,failures-1)));
                    }
                    if(input!=null) updateSend();
                });
            }
        });
    }
    boolean streaming() { return streamAvailable; }
    boolean monitor() { return Boolean.parseBoolean(archive.get("monitor","false")); }
    void tune() { ModelSettings.open(this,model,tuningAvailable); }
    void settingsChanged() {
        if(interrupted==null) render();
        toast("设置已保存");
    }
    boolean paced() { return paced; }
    void setPaced(boolean enabled) {
        paced=enabled;
        store("paced",Boolean.toString(enabled));
    }
    boolean preheat() { return warm; }
    void setPreheat(boolean value) {
        warm=value;
        store("preheat",Boolean.toString(warm));
        if(warm) warmModel();
        else {
            warmAttempt++;
            if(active.isEmpty()) status.setText("●  电脑已连接");
        }
    }

    private void warmModel() {
        int ticket=++warmAttempt;
        if(!warm || !streamAvailable || model.isEmpty() || !active.isEmpty()) return;
        String name=model;
        Relay client=relay;
        status.setText("正在预热模型…");
        workers.execute(()->{
            boolean ready;
            try { ready=client.call(new JSONObject().put("op","warm").put("model",name)).optBoolean("ready"); }
            catch(Exception failed) { ready=false; }
            String info=ready?"●  模型已就绪":"预热未完成 · 可直接提问";
            onScreen(()->{
                if(ticket==warmAttempt && client==relay && name.equals(model) && active.isEmpty())
                    status.setText(info);
            });
        });
    }

    private String optionName(Object value) {
        if(Boolean.TRUE.equals(value)) return "开启";
        if(Boolean.FALSE.equals(value)) return "关闭";
        switch(String.valueOf(value)) {
            case "low": return "低";
            case "medium": return "中";
            case "high": return "高";
            default: return String.valueOf(value);
        }
    }

    private void showModes() {
        JSONArray modes=thinking.optJSONArray(model);
        selectedThink=null;
        thinkChip.setVisibility(View.GONE);
        if(modes==null || modes.length()==0 || (modes.length()==1 && Boolean.FALSE.equals(modes.opt(0)))) return;
        Object preferred=preferences.opt(model);
        for(int i=0;i<modes.length();i++){
            Object mode=modes.opt(i);
            if(mode.equals(preferred)) { selectedThink=mode; break; }
            if(selectedThink==null || Boolean.FALSE.equals(mode) ||
                    ("low".equals(mode) && !Boolean.FALSE.equals(selectedThink))) selectedThink=mode;
        }
        boolean on=!Boolean.FALSE.equals(selectedThink);
        int tint=on?GREEN:MUTED;
        thinkChip.setVisibility(View.VISIBLE);
        thinkChip.setText("深度思考 · "+optionName(selectedThink));
        thinkChip.setTextColor(tint);
        thinkChip.setBackground(ripple(on?MINT:0xffedf1f0,18));
        thinkChip.setCompoundDrawables(glyph(R.drawable.ic_think,tint,17),null,null,null);
        thinkChip.setContentDescription("深度思考，当前"+optionName(selectedThink));
        thinkChip.setEnabled(active.isEmpty());
        thinkChip.setOnClickListener(v->{
            if(!idle()) return;
            if(modes.length()==1) { toast("此模型只支持当前思考模式"); return; }
            if(modes.length()==2 && modes.opt(0) instanceof Boolean && modes.opt(1) instanceof Boolean) {
                pickMode(!Boolean.TRUE.equals(selectedThink));
                return;
            }
            String[] labels=new String[modes.length()];
            int checked=-1;
            for(int i=0;i<modes.length();i++) {
                labels[i]=optionName(modes.opt(i));
                if(modes.opt(i).equals(selectedThink)) checked=i;
            }
            new AlertDialog.Builder(this).setTitle("思考强度")
                .setSingleChoiceItems(labels,checked,(d,index)->{pickMode(modes.opt(index));d.dismiss();})
                .setNegativeButton("取消",null).show();
        });
    }

    private void pickMode(Object mode) {
        try {
            preferences.put(model,mode);
            store("thinking",preferences.toString());
            showModes();
        } catch(JSONException error) { toast("无法保存思考选项"); }
    }

    static String shortName(String s) {
        if(s.contains("IamLucif3r/Qwen3-4B")) return "Qwen3 4B · 2507";
        if(s.contains("Huihui-gemma-4-E2B-it-abliterated")) return "Gemma 4 E2B · Huihui";
        if(s.equals("qwen3.5:4b")) return "Qwen3.5 4B";
        if(s.equals("qwen3:4b-instruct")) return "Qwen3 4B Instruct";
        return s.substring(s.lastIndexOf('/')+1).replace("-GGUF","").replace(":Q4_K_M","");
    }

    private void chat() {
        root.removeAllViews();
        drawer.enableChat(true);
        LinearLayout bar=layout(LinearLayout.HORIZONTAL);
        bar.setPadding(dp(6),dp(3),dp(6),dp(3));
        bar.addView(icon(R.drawable.ic_menu,"历史对话与设置",INK,v->drawer.open()),dp(48),dp(48));
        LinearLayout center=layout(LinearLayout.VERTICAL);
        center.setGravity(Gravity.CENTER);
        selector=text(model.isEmpty()?"随问":shortName(model),16,INK,true);
        selector.setSingleLine();
        selector.setEllipsize(android.text.TextUtils.TruncateAt.END);
        selector.setCompoundDrawables(null,null,glyph(R.drawable.ic_chevron,MUTED,15),null);
        selector.setCompoundDrawablePadding(dp(4));
        center.addView(selector,-2,-2);
        status=text("正在连接电脑…",12,GREEN,false);
        status.setOnClickListener(v->{ if(idle()) refresh(); });
        center.addView(status,-2,-2);
        center.setOnClickListener(v->chooseModel());
        bar.addView(center,new LinearLayout.LayoutParams(0,dp(53),1));
        bar.addView(icon(R.drawable.ic_compose,"新对话",INK,v->newChat()),dp(48),dp(48));
        add(root,bar,0);

        FrameLayout stage=new FrameLayout(this);
        scroll=new ScrollView(this) {
            @Override public boolean dispatchTouchEvent(MotionEvent event) {
                if(event.getActionMasked()==MotionEvent.ACTION_DOWN && follow.isRunning()) {
                    follow.cancel();
                    updatePosition();
                }
                return super.dispatchTouchEvent(event);
            }
        };
        follow.removeAllUpdateListeners();
        follow.setInterpolator(new android.view.animation.DecelerateInterpolator(1.45f));
        follow.addUpdateListener(a->scroll.scrollTo(0,(Integer)a.getAnimatedValue()));
        scroll.setVerticalScrollBarEnabled(false);
        transcript=layout(LinearLayout.VERTICAL);
        transcript.setPadding(dp(19),dp(10),dp(19),dp(10));
        scroll.addView(transcript);
        stage.addView(scroll,-1,-1);
        jump=icon(R.drawable.ic_down,"回到最新消息",INK,v->bottom(true));
        jump.setBackground(ripple(WHITE,22));
        jump.setElevation(dp(3));
        jump.setScaleType(ImageView.ScaleType.FIT_CENTER);
        jump.setPadding(dp(9),dp(9),dp(9),dp(9));
        jump.setVisibility(View.INVISIBLE);
        jumpShown=false;
        FrameLayout.LayoutParams place=new FrameLayout.LayoutParams(dp(40),dp(40),Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);
        place.bottomMargin=dp(10);
        stage.addView(jump,place);
        scroll.setOnScrollChangeListener((v,x,y,oldX,oldY)->{
            if(!follow.isRunning()) updatePosition();
        });
        transcript.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            if(nearBottom && b!=ob) bottom(!active.isEmpty() || follow.isRunning());
        });
        scroll.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            if(nearBottom && b!=ob) bottom(false);
        });
        root.addView(stage,new LinearLayout.LayoutParams(-1,0,1));

        tools=layout(LinearLayout.HORIZONTAL);
        tools.setPadding(dp(16),dp(3),dp(12),dp(2));
        lengthChip=text("",13,GREEN,true);
        lengthChip.setGravity(Gravity.CENTER);
        lengthChip.setMinHeight(dp(38));
        lengthChip.setPadding(dp(12),0,dp(10),0);
        lengthChip.setBackground(ripple(MINT,19));
        lengthChip.setCompoundDrawables(null,null,glyph(R.drawable.ic_chevron,GREEN,14),null);
        lengthChip.setCompoundDrawablePadding(dp(4));
        lengthChip.setOnClickListener(v->editLength());
        LinearLayout.LayoutParams lengthPlace=new LinearLayout.LayoutParams(-2,-2);
        lengthPlace.rightMargin=dp(8);
        tools.addView(lengthChip,lengthPlace);
        thinkChip=text("",13,GREEN,true);
        thinkChip.setGravity(Gravity.CENTER);
        thinkChip.setMinHeight(dp(37));
        thinkChip.setPadding(dp(12),dp(6),dp(12),dp(6));
        thinkChip.setCompoundDrawablePadding(dp(5));
        thinkChip.setVisibility(View.GONE);
        tools.addView(thinkChip,-2,-2);
        add(root,tools,0);
        composer=layout(LinearLayout.HORIZONTAL);
        composer.setPadding(dp(8),dp(6),dp(7),dp(6));
        GradientDrawable border=bg(WHITE,27);
        border.setStroke(Math.max(1,dp(1)),DIVIDER);
        composer.setBackground(border);
        composer.setElevation(dp(2));
        input=new EditText(this);
        input.setBackground(null);
        input.setTextColor(INK);
        input.setHintTextColor(MUTED);
        input.setHint("给随问发消息");
        input.setTextSize(16);
        input.setMinHeight(dp(44));
        input.setMaxLines(5);
        input.setPadding(dp(11),dp(9),dp(8),dp(9));
        input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        composer.addView(input,new LinearLayout.LayoutParams(0,-2,1));
        send=icon(R.drawable.ic_send,"发送",WHITE,v->{ if(active.isEmpty()) submit(); else cancel(); });
        send.setBackground(ripple(GREEN,22));
        composer.addView(send,dp(42),dp(42));
        input.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){}
            public void afterTextChanged(android.text.Editable s){ updateSend(); }
        });
        updateSend();
        LinearLayout.LayoutParams footer=new LinearLayout.LayoutParams(-1,-2);
        footer.setMargins(dp(13),dp(6),dp(13),dp(13));
        root.addView(composer,footer);
        render();
    }

    private void updateSend() {
        boolean stop=!active.isEmpty();
        thinkChip.setEnabled(!stop);
        lengthChip.setEnabled(!stop);
        boolean ready=stop || input.length()>0;
        if(send.isEnabled()!=ready) {
            send.setEnabled(ready);
            send.animate().alpha(ready?1f:.43f).setDuration(140).start();
        }
        String action=stop?"停止":"发送";
        if(!action.contentEquals(send.getContentDescription())) {
            send.setContentDescription(action);
            send.setImageDrawable(glyph(stop?R.drawable.ic_stop:R.drawable.ic_send,WHITE,24));
            send.setScaleX(.78f);
            send.setScaleY(.78f);
            send.animate().scaleX(1).scaleY(1).setDuration(165).start();
        }
    }

    private void updatePosition() {
        nearBottom=transcript.getHeight()-scroll.getScrollY()-scroll.getHeight()<dp(72);
        showJump(!nearBottom && (current.messages.length()>0 || !active.isEmpty()));
    }

    void readThought() {
        follow.cancel();
        nearBottom=false;
        ScrollView container=scroll;
        container.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener(){
            @Override public boolean onPreDraw(){
                container.getViewTreeObserver().removeOnPreDrawListener(this);
                if(input!=null && scroll==container) updatePosition();
                return true;
            }
        });
    }
    private void showJump(boolean show) {
        if(show==jumpShown) return;
        jumpShown=show;
        jump.animate().cancel();
        if(show) {
            jump.setVisibility(View.VISIBLE);
            enter(jump,8);
        } else {
            jump.animate().alpha(0).translationY(dp(6)).setDuration(125)
                    .withEndAction(()->jump.setVisibility(View.INVISIBLE)).start();
        }
    }

    @Override public void onBackPressed() {
        if(drawer.visible()) drawer.close();
        else super.onBackPressed();
    }

    boolean idle() {
        if(active.isEmpty()) return true;
        toast("请先停止当前回答");
        return false;
    }

    void chooseModel() {
        if(!idle()) return;
        new ModelPicker(this).show(models, model, thinking, name -> {
            if(!models.contains(name)) { toast("模型列表已更改，请重新选择"); return; }
            model=name;
            store("model",model);
            selector.setText(shortName(model));
            showModes();
            warmModel();
            updateSend();
        });
    }

    void setMode(boolean roles) {
        if(!idle()) return;
        if(roleMode==roles) {
            if(roles) newChat(); else drawer.close();
            return;
        }
        roleMode=roles;
        history=roles?roleHistory:regularHistory;
        store("roleMode",String.valueOf(roles));
        switchChat(roles?new Conversation():lastRegular);
        panel.prepare();
        root.animate().cancel();
        root.setAlpha(.35f);
        root.setTranslationX(dp(roles?36:-36));
        root.animate().alpha(1).translationX(0).setDuration(275)
                .setInterpolator(new android.view.animation.DecelerateInterpolator(1.5f)).start();
    }

    void refreshLibrary() {
        if(roleMode && current.role==null) render();
    }

    void startRole(Persona role) {
        if(!roleMode) return;
        Conversation next=new Conversation();
        next.role=role;
        switchChat(next);
    }

    void applyRole(Persona role) {
        if(!idle() || current.role==null) return;
        current.role=role;
        persist(current);
        render();
    }

    private void editLength() {
        Persona role=current.role;
        if(role==null || !idle()) return;
        EditText number=new EditText(this);
        number.setInputType(InputType.TYPE_CLASS_NUMBER);
        number.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(4)});
        number.setText(Integer.toString(role.length));
        number.selectAll();
        FrameLayout frame=new FrameLayout(this);
        frame.setPadding(dp(22),dp(8),dp(22),0);
        frame.addView(number,-1,-2);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("本次对话的回复字数")
                .setMessage("可填 20 到 1000 字。字数不足时自动续写，标点和思考内容不计入。")
                .setView(frame).setNegativeButton("取消",null).setPositiveButton("应用",null).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            int n;
            try { n=Integer.parseInt(number.getText().toString()); }
            catch(NumberFormatException invalid) { n=0; }
            if(n<20 || n>1000) { number.setError("请输入 20 到 1000 的整数"); return; }
            if(n!=role.length) applyRole(role.withLength(n));
            dialog.dismiss();
        });
    }

    private void updateLength() {
        lengthChip.setVisibility(current.role==null?View.GONE:View.VISIBLE);
        if(current.role!=null) lengthChip.setText("目标 "+current.role.length+" 字");
    }

    void newChat() { switchChat(new Conversation()); }

    void switchChat(Conversation next) {
        if(next!=current && !idle()) return;
        drawer.close();
        if(next==current) return;
        current.draft=input.getText().toString();
        current=next;
        if(!roleMode) lastRegular=next;
        else if(next.role!=null) lastRole=next;
        input.setText(next.draft);
        input.setSelection(input.length());
        render();
    }

    void unpair() {
        connecting=tuningAvailable=false;
        networkHandler.removeCallbacks(reconnect);
        failures=0;
        follow.cancel();
        attempt++;
        vault.forget();
        relay=null;
        code=savedAddress="";
        input=null;
        models.clear();
        rolesAvailable=false;
        streamAvailable=false;
        thinking=new JSONObject();
        selectedThink=null;
        replies.reset();
        pair();
    }

    void deleteChat(Conversation item) {
        if(item==current && !idle()) return;
        history.remove(item);
        if(item==lastRegular) lastRegular=history.isEmpty()?new Conversation():history.get(0);
        if(item==lastRole) lastRole=history.isEmpty()?null:history.get(0);
        if(item==current) newChat();
        else refreshLibrary();
        archive.put("chat/"+item.id,null);
        panel.refresh();
    }

    void clearHistory() {
        if(!idle()) return;
        Map<String,String> removed=new HashMap<>();
        for(Conversation item:history) removed.put("chat/"+item.id,null);
        history.clear();
        if(roleMode) lastRole=null;
        else lastRegular=new Conversation();
        newChat();
        archive.change(removed);
        panel.refresh();
    }

    void persist(Conversation chat) {
        if(chat.messages.length()>0) archive.put("chat/"+chat.id,ChatRecords.encode(chat));
    }

    void backupMenu() { backups.show(); }

    private void saveChat() {
        current.updated=System.currentTimeMillis();
        history.remove(current);
        history.add(0,current);
        persist(current);
        if(drawer.visible()) panel.refresh();
    }

    private void suggestions(LinearLayout cards) {
        cards.removeAllViews();
        for(String idea:Suggestions.next(getSharedPreferences("suggestions",MODE_PRIVATE))){
            TextView chip=text(idea,15,INK,false);
            chip.setGravity(Gravity.CENTER_VERTICAL);
            chip.setBackground(ripple(0xffeff5f2,16));
            chip.setPadding(dp(16),dp(15),dp(14),dp(15));
            chip.setCompoundDrawables(null,null,glyph(R.drawable.ic_arrow,GREEN,19),null);
            chip.setCompoundDrawablePadding(dp(8));
            chip.setOnClickListener(v->{
                input.setText(idea);
                input.setSelection(idea.length());
                input.requestFocus();
                getSystemService(android.view.inputmethod.InputMethodManager.class).showSoftInput(input,0);
            });
            add(cards,chip,11);
        }
    }

    private void render() {
        interrupted=null;
        follow.cancel();
        replies.reset();
        screenVersion++;
        nearBottom=true;
        showJump(false);
        transcript.removeAllViews();
        Persona role=current.role;
        replies.roleMode=role!=null;
        updateLength();
        boolean browsing=roleMode && role==null;
        composer.setVisibility(browsing?View.GONE:View.VISIBLE);
        tools.setVisibility(browsing?View.GONE:View.VISIBLE);
        if(browsing) {
            nearBottom=false;
            library.render(transcript,lastRole);
            scroll.scrollTo(0,0);
            enter(transcript,12);
            return;
        }
        input.setHint(role==null?"给随问发消息":"给"+role.name+"发消息");
        if(role!=null) {
            add(transcript,library.detail(role),5);
            add(transcript,action("长期记忆",v->memory("")),3);
            if(!role.greeting.isEmpty()) bubble(role.greeting,false,false);
        }
        if(current.messages.length()==0 && role==null) {
            TextView intro=text("想聊点什么？",27,INK,true);
            intro.setGravity(Gravity.CENTER);
            add(transcript,intro,76);
            LinearLayout cards=layout(LinearLayout.VERTICAL);
            add(transcript,cards,24);
            suggestions(cards);
            TextView shuffle=text("换一批",14,GREEN,false);
            shuffle.setGravity(Gravity.CENTER);
            shuffle.setBackground(ripple(Color.TRANSPARENT,22));
            shuffle.setPadding(dp(16),0,dp(16),0);
            shuffle.setCompoundDrawables(glyph(R.drawable.ic_refresh,GREEN,17),null,null,null);
            shuffle.setCompoundDrawablePadding(dp(6));
            shuffle.setOnClickListener(v->{
                suggestions(cards);
                enter(cards,5);
            });
            LinearLayout.LayoutParams center=new LinearLayout.LayoutParams(-2,dp(48));
            center.gravity=Gravity.CENTER_HORIZONTAL;
            center.topMargin=dp(5);
            transcript.addView(shuffle,center);
            nearBottom=false;
            scroll.scrollTo(0,0);
        } else {
            for(int i=0;i<current.messages.length();i++){
                JSONObject m=current.messages.optJSONObject(i);
                TextView body=bubble(m.optString("content"),"user".equals(m.optString("role")),false,
                        m.optString("roleStatus"));
                messageTools(body,i,m);
                String saved=m.optString("thinking");
                if(!saved.isEmpty()) thoughtPanel(body,true).show(saved,true);
            }
            bottom(false);
        }
        enter(transcript,10);
    }

    private TextView action(String title,View.OnClickListener click) {
        TextView control=text(title,13,GREEN,false);
        control.setGravity(Gravity.CENTER);
        control.setMinHeight(dp(40));
        control.setPadding(dp(9),0,dp(9),0);
        control.setBackground(ripple(Color.TRANSPARENT,12));
        control.setOnClickListener(click);
        return control;
    }

    private void messageTools(TextView body,int index,JSONObject message) {
        boolean user=index%2==0;
        LinearLayout parent=(LinearLayout)body.getParent();
        LinearLayout row=layout(LinearLayout.HORIZONTAL);
        row.addView(action("编辑",v->editMessage(index,message.optString("content"))));
        if(!user) row.addView(action("重新生成",v->branch(index-1,
                current.messages.optJSONObject(index-1).optString("content"))));
        if(current.role!=null) row.addView(action("记住",v->memory(message.optString("content"))));
        if(!user && parent.getChildAt(parent.getChildCount()-1) instanceof LinearLayout) {
            LinearLayout copy=(LinearLayout)parent.getChildAt(parent.getChildCount()-1);
            parent.removeView(copy);
            HorizontalScrollView bar=new HorizontalScrollView(this);
            bar.setHorizontalScrollBarEnabled(false);
            copy.addView(row);
            bar.addView(copy);
            parent.addView(bar,-1,-2);
        } else parent.addView(row,-2,-2);
        String stats=message.optString("stats");
        if(!stats.isEmpty() && monitor()) add(parent,text(stats,12,MUTED,false),1);
    }

    private void editMessage(int index,String content) {
        if(!idle()) return;
        EditText field=new EditText(this);
        field.setText(content);
        field.setMaxLines(9);
        field.setMinLines(2);
        field.setGravity(Gravity.TOP);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("编辑消息")
                .setMessage("原对话和后续记录保留，修改会另存为分支。")
                .setView(field).setNegativeButton("取消",null)
                .setPositiveButton(index%2==0?"修改并发送":"保存分支",null).show();
        dialog.getButton(-1).setOnClickListener(v->{
            String value=field.getText().toString().trim();
            if(value.isEmpty() || (index%2==0 && value.length()>12000)) {
                field.setError("请检查消息长度"); return;
            }
            dialog.dismiss();
            branch(index,value);
        });
    }

    private void branch(int index,String content) {
        if(!idle()) return;
        try {
            int start=index-index%2;
            Conversation fork=current.branch(start);
            if(index%2==0) {
                fork.draft=content;
                switchChat(fork);
                submit();
            } else {
                fork.messages.put(message("user",current.messages.getJSONObject(start).getString("content")));
                fork.messages.put(message("assistant",content));
                switchChat(fork);
                saveChat();
            }
        } catch(JSONException e) { toast("无法读取这条消息"); }
    }

    private void memory(String proposed) {
        if(!idle() || current.role==null) return;
        String key="memory/"+current.role.id;
        String old=archive.get(key,"");
        EditText field=new EditText(this);
        field.setMinLines(4);
        field.setMaxLines(9);
        field.setGravity(Gravity.TOP);
        field.setHint("例如，我的昵称是小鱼。我们约好周六去看星星。");
        field.setText(proposed.isEmpty()?old:(old+"\n"+proposed).trim());
        field.setSelection(field.length());
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(current.role.name+" · 长期记忆")
                .setMessage("仅保存你确认的内容。同一角色的所有对话共享，随每轮请求发送给电脑。最多 800 字，清空后保存即可忘记。")
                .setView(field).setPositiveButton("保存",null).setNegativeButton("取消",null).show();
        dialog.getButton(-1).setOnClickListener(v->{
            String value=field.getText().toString().trim();
            if(value.length()>800) { field.setError("请精简到 800 字以内"); return; }
            archive.put(key,value.isEmpty()?null:value);
            dialog.dismiss();
            toast(value.isEmpty()?"已清空长期记忆":"已记住");
        });
    }

    private TextView bubble(String content,boolean mine,boolean animate) {
        return bubble(content,mine,animate,"");
    }

    private TextView bubble(String content,boolean mine,boolean animate,String footer) {
        LinearLayout row=layout(LinearLayout.VERTICAL);
        row.setGravity(mine?Gravity.END:Gravity.START);
        row.setPadding(mine?dp(40):0,0,0,0);
        TextView body=text(mine?content:"",16,INK,false);
        body.setTextIsSelectable(true);
        body.setLineSpacing(dp(4),1.04f);
        body.setHighlightColor(0x5511685b);
        if(Build.VERSION.SDK_INT>=29) {
            body.setBreakStrategy(android.graphics.text.LineBreaker.BREAK_STRATEGY_SIMPLE);
        }
        row.addView(body,new LinearLayout.LayoutParams(mine?-2:-1,-2));
        if(mine){
            body.setBackground(bg(MINT,19));
            body.setPadding(dp(15),dp(10),dp(15),dp(10));
        } else {
            body.setPadding(0,dp(2),0,dp(4));
            if(content.isEmpty()) {
                body.setText("正在等待模型回复…");
                body.setTextColor(MUTED);
            } else {
                replies.display(body,content);
                copyAction(body,content,footer);
            }
        }
        if(current.role==null) add(transcript,row,mine?12:18);
        else {
            Persona role=current.role;
            LinearLayout line=layout(LinearLayout.HORIZONTAL);
            line.setGravity(Gravity.TOP);
            View avatar=library.portrait(role,mine,36);
            avatar.setContentDescription(mine?"我的头像":"角色头像");
            avatar.setOnClickListener(v->{ if(idle()) library.edit(role,true); });
            if(!mine) line.addView(avatar,dp(36),dp(36));
            LinearLayout.LayoutParams space=new LinearLayout.LayoutParams(0,-2,1);
            if(mine) space.rightMargin=dp(9);
            else space.leftMargin=dp(9);
            line.addView(row,space);
            if(mine) line.addView(avatar,dp(36),dp(36));
            add(transcript,line,mine?12:18);
        }
        if(animate) enter(row,12);
        return body;
    }

    private void copyAction(TextView answer,String markdown,String footer) {
        ImageButton copy=icon(R.drawable.ic_copy,"复制回答",MUTED,v->{
            String copied=footer.isEmpty()?markdown:markdown+"\n\n"+footer;
            getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("随问",copied));
            if(Build.VERSION.SDK_INT<33) toast("已复制回答");
        });
        copy.setScaleType(ImageView.ScaleType.FIT_CENTER);
        copy.setPadding(dp(9),dp(10),dp(13),dp(10));
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(dp(40),dp(38));
        p.leftMargin=-dp(7);
        LinearLayout parent=(LinearLayout)answer.getParent();
        if(current.role==null) parent.addView(copy,p);
        else {
            if(!footer.isEmpty()) {
                LinearLayout card=layout(LinearLayout.VERTICAL);
                card.setBackground(bg(0xffedf5f2,14));
                card.setPadding(dp(12),dp(10),dp(12),dp(10));
                for(String line:footer.split("\n")) {
                    int split=line.indexOf('：');
                    if(split<0) continue;
                    boolean stack=split>5;
                    LinearLayout pair=layout(stack?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL);
                    pair.addView(text(line.substring(0,split),13,GREEN,true),stack?-1:dp(76),-2);
                    TextView value=text(line.substring(split+1),14,INK,false);
                    value.setTextIsSelectable(true);
                    if(stack) add(pair,value,2);
                    else pair.addView(value,new LinearLayout.LayoutParams(0,-2,1));
                    add(card,pair,card.getChildCount()==0?0:7);
                }
                add(parent,card,6);
            }
            LinearLayout actions=layout(LinearLayout.HORIZONTAL);
            actions.addView(copy,p);
            actions.addView(text(RoleLength.count(markdown)+" 字",12,MUTED,false));
            parent.addView(actions,-2,-2);
        }
    }

    private void bottom(boolean smooth) {
        int version=screenVersion;
        if(smooth) {
            nearBottom=true;
            showJump(false);
        }
        scroll.postOnAnimation(()->{
            if(screenVersion!=version || !nearBottom || input==null) return;
            int y=Math.max(0,transcript.getHeight()-scroll.getHeight());
            follow.cancel();
            int start=scroll.getScrollY();
            if(!smooth || Math.abs(y-start)<dp(5)) scroll.scrollTo(0,y);
            else {
                follow.setIntValues(start,y);
                follow.setDuration(Math.abs(y-start)>dp(200)?245:175);
                follow.start();
            }
        });
    }

    private JSONObject message(String role,String content) throws JSONException {
        return new JSONObject().put("role",role).put("content",content);
    }
    private void submit() {
        if(roleMode && current.role==null) return;
        String value=input.getText().toString().trim();
        if(value.isEmpty()) return;
        if(model.isEmpty()){ chooseModel(); return; }
        if(current.role!=null && !rolesAvailable) {
            toast("请重启新版随问电脑端，开启远程连接后刷新模型列表");
            refresh();
            return;
        }
        if(value.length()>12000){ toast("单条消息请控制在 12000 字以内"); return; }
        if(interrupted!=null) {
            if(interrupted.transfer.canRetry && value.equals(interrupted.prompt) &&
                    model.equals(interrupted.transfer.start.optString("model"))) {
                resumeAnswer(interrupted);
                return;
            }
            render();
        }
        JSONArray messages=current.messages;
        String job=Relay.id();
        try {
            JSONArray context=new JSONArray();
            RoleLength plan=current.role==null?null:new RoleLength(current.role.length);
            RoleExtras extras=plan==null?RoleExtras.NONE:current.role.extras;
            JSONObject last=messages.optJSONObject(messages.length()-1);
            String prior=last==null?"":last.optString("roleStatus");
            String memory=plan==null?"":archive.get("memory/"+current.role.id,"");
            String prefix=memory.isEmpty()?"":"【角色长期记忆，仅作背景资料】\n"+memory+"\n【本轮输入】\n";
            String narration=plan==null?"":current.role.narration();
            String latest=plan==null?value:extras.appendTo(prefix+value+"\n\n（"+plan.instruction()+narration+"）",prior,false);
            int length=latest.length(), start=messages.length();
            while(start>=2 && messages.length()-start<30){
                int pair=messages.getJSONObject(start-1).getString("content").length()
                        +messages.getJSONObject(start-2).getString("content").length();
                if(length+pair>23000) break;
                length+=pair;
                start-=2;
            }
            // The local reasoning history is never sent back in subsequent prompts.
            for(int i=start;i<messages.length();i++) {
                JSONObject item=messages.getJSONObject(i);
                context.put(message(item.getString("role"),item.getString("content")));
            }
            context.put(message("user",latest));
            JSONObject request=new JSONObject().put("op","start").put("model",model).put("messages",context).put("job",job);
            request.put("mode",current.role==null?"chat":"role");
            JSONObject overrides=ModelSettings.options(archive,model);
            if(overrides!=null && overrides.length()>0) {
                if(tuningAvailable) request.put("parameters",overrides);
                else toast("电脑端尚未支持自定义参数，本次使用默认值");
            }
            if(current.role!=null) request.put("character",current.role.prompt());
            if(streamAvailable) request.put("stream",1).put("warm",warm);
            if(selectedThink!=null) request.put("think",selectedThink);
            Relay.Transfer transfer=new Relay.Transfer(request,resumable);
            active=job;
            activePrompt=value;
            warmAttempt++;
            updateSend();
            status.setText("正在生成…");
            input.setText("");
            if(messages.length()==0 && current.role==null) transcript.removeAllViews();
            nearBottom=true;
            TextView question=bubble(value,true,true);
            TextView answer=bubble("",false,true);
            bottom(true);
            LiveReply live=new LiveReply(job,answer,transfer,value,plan,extras,prior);
            live.question=question;
            live.memoryPrefix=prefix;
            live.narration=narration;
            running=live;
            workers.execute(()->generate(live));
        } catch(JSONException e) { toast("消息格式异常"); }
    }
    private ThinkingView thoughtPanel(TextView body,boolean finished) {
        ThinkingView panel=new ThinkingView(this,finished);
        ((LinearLayout)body.getParent()).addView(panel,0,new LinearLayout.LayoutParams(-1,-2));
        return panel;
    }

    private final class LiveReply implements Relay.Listener {
        final String job;
        final TextView answer;
        TextView question;
        String memoryPrefix="";
        String narration="";
        volatile Relay.Transfer transfer;
        final RoleLength plan;
        final RoleExtras extras;
        final String prior;
        RoleExtras.State state;
        final JSONObject original;
        String previousThinking="";
        boolean reachedEnd;
        final String prompt;
        final Relay client;
        PacedText queue;
        LinearLayout warning;
        ThinkingView thought;
        String output="", reasoning="";
        boolean answering;
        final long started=SystemClock.elapsedRealtime();
        long first=-1,lastSample;
        long tokens,nanos;
        TextView rate;

        @Override public void metrics(JSONObject values) {
            if(rate==null || values==null || values.optLong("eval_duration")<=0) return;
            tokens+=values.optLong("eval_count");
            nanos+=values.optLong("eval_duration");
        }

        String stats() {
            long now=SystemClock.elapsedRealtime();
            String time=String.format(Locale.ROOT,"首字 %.1f s · 总计 %.1f s",
                    Math.max(0,first-started)/1000d,(now-started)/1000d);
            return nanos>0?time+String.format(Locale.ROOT," · 推理 %.1f tok/s",tokens*1e9/nanos):time;
        }

        LiveReply(String job, TextView answer, Relay.Transfer transfer, String prompt, RoleLength plan,
                  RoleExtras extras,String prior) {
            this.extras=extras;
            state=extras.new State("");
            this.prior=prior;
            this.job=job;
            this.answer=answer;
            this.transfer=transfer;
            this.plan=plan;
            original=transfer.start;
            this.prompt=prompt;
            client=relay;
            if(monitor()) {
                rate=text("等待首字…",12,MUTED,false);
                add((LinearLayout)answer.getParent(),rate,3);
            }
            makeQueue();
        }

        boolean continueIfShort() throws JSONException {
            if(plan==null || !plan.next(output)) return false;
            transfer=followUp(plan.instruction(),plan.remaining(),false);
            state=extras.new State("");
            previousThinking=reasoning;
            int completed=RoleLength.count(output);
            onScreen(()->{
                if(job.equals(active)) status.setText("正在续写 · "+completed+" / "+plan.target+" 字");
            });
            return true;
        }

        Relay.Transfer followUp(String instruction,int length,boolean statusOnly) throws JSONException {
            // Rebuild from the original request. Never stack prior continuation instructions,
            // include thinking, or write synthetic messages to the conversation.
            JSONObject request=new JSONObject(original.toString());
            JSONArray context=request.getJSONArray("messages");
            context.put(context.length()-1,message("user",prompt));
            context.put(message("assistant",output));
            context.put(message("user",extras.appendTo(memoryPrefix+instruction+(statusOnly?"":narration),prior,statusOnly)));
            int size=0;
            for(int i=0;i<context.length();i++) size+=context.getJSONObject(i).getString("content").length();
            while(size>23000 && context.length()>3) {
                for(int i=0;i<2;i++) size-=((JSONObject)context.remove(0)).getString("content").length();
            }
            request.put("job",Relay.id());
            request.getJSONObject("character").put("length",length);
            if(statusOnly) request.remove("parameters");
            if(statusOnly && request.has("think")) request.put("think",false);
            return new Relay.Transfer(request,transfer.resumable);
        }

        // A model can omit its footer, or the length limiter can stop it before the footer.
        // Make one best-effort request for the visible scene only. Never replace the answer.
        void completeStatus() {
            if(state.complete() || output.trim().isEmpty() || !job.equals(active)) return;
            onScreen(()->{
                if(job.equals(active)) status.setText("正在补充角色状态…");
            });
            try {
                transfer=followUp("根据刚才的情节填写状态，不续写故事。",60,true);
                client.generate(transfer,new Relay.Listener() {
                    public void reconnecting(int count) { }
                    public void connected(String target,boolean restored) { }
                    public void update(String raw,String separate,boolean done) {
                        if(done) state.include(new AnswerParts(raw,separate,true).answer);
                    }
                },()->job.equals(active));
            } catch(Exception unavailable) {
                // Missing fields are marked explicitly instead of inventing a score or outfit.
            }
        }

        void makeQueue() {
            queue=new PacedText(answer,paced,()->job.equals(active),(chunk,complete)->{
                if(complete) replies.display(answer,chunk);
                else replies.preview(answer,chunk);
            });
            queue.seed(output);
        }

        @Override public void reconnecting(int count) {
            onScreen(()->{
                if(!job.equals(active)) return;
                status.setText("正在重连 · 第 "+count+" 次");
                if(!answering && thought==null) answer.setText("连接暂时中断，正在自动重连…");
            });
        }

        @Override public void connected(String target,boolean restored) {
            onScreen(()->{
                if(!job.equals(active)) return;
                if(!savedAddress.equals(target)) {
                    savedAddress=target;
                    store("connection",code+"|"+target);
                }
                if(restored) {
                    status.setText(answering?"正在回答…":thought!=null?"正在思考…":"连接已恢复");
                    if(!answering && thought==null) answer.setText("正在等待模型回复…");
                }
            });
        }

        @Override public void update(String raw,String separate,boolean done) {
            AnswerParts parts=new AnswerParts(raw,separate,done);
            String segment=parts.answer;
            if(extras.hasStatus()) {
                int cut=extras.bodyEnd(segment,done);
                if(done) state=extras.new State(segment.substring(cut));
                segment=segment.substring(0,cut);
            }
            String joined=plan==null?segment:plan.join(segment);
            int end=plan==null?joined.length():plan.end(joined);
            reachedEnd=end<joined.length() && (!extras.hasStatus() || !joined.substring(end).trim().isEmpty());
            String text=joined.substring(0,end);
            String thinking=previousThinking.isEmpty()?parts.thinking:
                    previousThinking+(parts.thinking.isEmpty()?"":"\n"+parts.thinking);
            boolean changed=!text.equals(output);
            long now=SystemClock.elapsedRealtime();
            boolean sample=rate!=null && !text.trim().isEmpty() && (first<0 || done || now-lastSample>=250);
            if(sample) {
                if(first<0) first=now;
                lastSample=now;
            }
            output=text;
            reasoning=thinking;
            onScreen(()->{
                if(!job.equals(active)) return;
                boolean hasAnswer=answering || !text.trim().isEmpty();
                if(sample) {
                    double seconds=Math.max(0.1,(now-first)/1000d);
                    int count=RoleLength.count(text);
                    rate.setText(seconds<0.5?count+" 字":String.format(Locale.ROOT,
                            "已接收 %d 字 · %.1f 字/秒 · %.1f s",count,count/seconds,(now-started)/1000d));
                }
                if(!thinking.isEmpty()) {
                    if(thought==null) {
                        thought=thoughtPanel(answer,hasAnswer);
                        if(parts.tagged) thought.collapse();
                        if(!hasAnswer) {
                            status.setText("正在思考…");
                            answer.setVisibility(View.GONE);
                        }
                    }
                    thought.show(thinking,hasAnswer || done);
                }
                if(hasAnswer && (changed || done)) {
                    if(!answering) {
                        answering=true;
                        status.setText("正在回答…");
                        answer.setVisibility(View.VISIBLE);
                        answer.setTextColor(INK);
                        answer.setText("");
                    }
                    queue.offer(text);
                }
            });
        }
    }

    private void resumeAnswer(LiveReply live) {
        if(interrupted!=live || !idle()) return;
        interrupted=null;
        active=live.job;
        running=live;
        activePrompt=live.prompt;
        warmAttempt++;
        if(input.getText().toString().trim().equals(live.prompt)) input.setText("");
        ((LinearLayout)live.answer.getParent()).removeView(live.warning);
        live.warning=null;
        live.makeQueue();
        status.setText("正在恢复回答…");
        updateSend();
        workers.execute(()->generate(live));
    }

    private void generate(LiveReply live) {
        String job=live.job, prompt=live.prompt;
        TextView answer=live.answer;
        String error;
        try {
            do {
                if(!job.equals(active)) return;
                error=live.client.generate(live.transfer,live,()->job.equals(active) && !live.reachedEnd);
                if(!job.equals(active)) return;
                if(live.reachedEnd) {
                    stopJob(live);
                    error="";
                    break;
                }
            } while(error.isEmpty() && live.continueIfShort());
            if(error.isEmpty()) live.completeStatus();
        } catch(Exception ex) { error=Relay.describe(ex); }
        String output=live.output, reason=error;
        onScreen(()->{
            if(!job.equals(active)) return;
            if(!reason.isEmpty() && live.plan!=null && live.plan.continuing()
                    && !live.transfer.canRetry && !output.trim().isEmpty()) {
                live.queue.finish(()->{
                    finishAnswer(live,prompt,output);
                    toast("续写未完成，已保留收到的正文。"+reason);
                });
                return;
            }
            if(!reason.isEmpty() || output.trim().isEmpty()){
                live.queue.stop();
                active="";
                running=null;
                activePrompt="";
                updateSend();
                status.setText("点此检查连接");
                interrupted=live;
                boolean retry=live.transfer.canRetry;
                if(live.thought!=null && !retry) live.thought.show(live.reasoning,true);
                if(!output.trim().isEmpty()) {
                    answer.setVisibility(View.VISIBLE);
                    replies.display(answer,output);
                } else {
                    answer.setVisibility(View.GONE);
                    answer.setTag(null);
                }
                String hint=!reason.isEmpty()?reason:live.reasoning.isEmpty()?
                        "模型返回了空内容，请重试":"模型未生成正文，请缩短问题或降低思考强度后重试";
                live.warning=layout(LinearLayout.VERTICAL);
                add(live.warning,text(hint,14,MUTED,false),6);
                if(retry) add(live.warning,button("继续接收这次回答",false,v->resumeAnswer(live)),4);
                add((LinearLayout)answer.getParent(),live.warning,0);
                if(input.getText().length()==0) input.setText(prompt);
                return;
            }
            live.queue.finish(()->finishAnswer(live,prompt,output));
        });
    }

    private void finishAnswer(LiveReply live,String prompt,String output) {
            active="";
            running=null;
            activePrompt="";
            updateSend();
            try {
                String footer=live.state.format(true);
                copyAction(live.answer,output,footer);
                JSONObject reply=message("assistant",output);
                if(live.rate!=null) {
                    ((LinearLayout)live.answer.getParent()).removeView(live.rate);
                    reply.put("stats",live.stats());
                }
                if(!footer.isEmpty()) reply.put("roleStatus",footer);
                if(!live.reasoning.isEmpty()) reply.put("thinking",live.reasoning);
                current.messages.put(message("user",prompt));
                current.messages.put(reply);
                int index=current.messages.length()-1;
                messageTools(live.question,index-1,current.messages.getJSONObject(index-1));
                messageTools(live.answer,index,reply);
                saveChat();
                if(!savedAddress.equals(relay.base)){
                    savedAddress=relay.base;
                    store("connection",code+"|"+savedAddress);
                }
                status.setText("●  电脑已连接");
            } catch(JSONException ex) { toast("聊天记录未保存"); }
    }
    private void stopJob(LiveReply live) {
        String id=live.transfer.start.optString("job");
        workers.execute(()->{
            try { live.client.call(new JSONObject().put("op","stop").put("job",id)); }
            catch(Exception ignored) {}
        });
    }

    private void cancel() {
        String job=active;
        if(job.isEmpty()) return;
        if(input.length()==0) input.setText(activePrompt);
        activePrompt="";
        active="";
        if(running!=null) stopJob(running);
        running=null;
        status.setText("已停止");
        updateSend();
        render();
    }
    @Override protected void onDestroy() {
        active="";
        follow.cancel();
        if(library!=null) library.images.close();
        if(archive!=null) archive.close();
        replies.shutdown();
        workers.shutdownNow();
        super.onDestroy();
    }
}
