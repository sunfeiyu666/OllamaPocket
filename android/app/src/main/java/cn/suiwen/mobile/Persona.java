package cn.suiwen.mobile;

import org.json.*;
import java.util.*;

/** An immutable copy goes into each conversation, independently of library edits. */
final class Persona {
    final String id, name, personality, background, greeting, scene;
    final String portrait, userPhoto, cover;
    final int avatar, player, length;
    final RoleExtras extras;
    final boolean firstPerson;

    Persona(String id, String name, String personality, String background, String greeting,
            String scene, int avatar, int player, int length) {
        this(id,name,personality,background,greeting,scene,avatar,player,length,"","","",RoleExtras.NONE,false);
    }

    Persona(String id, String name, String personality, String background, String greeting,
            String scene, int avatar, int player, int length, String portrait, String userPhoto, String cover,
            RoleExtras extras, boolean firstPerson) {
        this.firstPerson = firstPerson;
        this.extras = extras;
        this.portrait = portrait;
        this.userPhoto = userPhoto;
        this.cover = cover;
        this.id = id;
        this.name = name;
        this.personality = personality;
        this.background = background;
        this.greeting = greeting;
        this.scene = scene;
        this.avatar = avatar;
        this.player = player;
        this.length = length;
    }

    Persona(JSONObject data) {
        this(data.optString("id"), data.optString("name"), data.optString("personality"),
                data.optString("background"), data.optString("greeting"), data.optString("scene"),
                data.optInt("avatar"), data.optInt("player", 4), data.optInt("length", 150),
                data.optString("portrait"), data.optString("userPhoto"), data.optString("cover"),
                readExtras(data),"first".equals(data.optString("perspective")));
    }

    private static RoleExtras readExtras(JSONObject data) {
        JSONArray fields = data.optJSONArray("statusFields");
        String custom = data.optString("extraPrompt");
        // A missing list is a legacy profile. An empty list means the user deleted all fields.
        if (fields == null) return RoleExtras.defaults(data.optBoolean("affinity"),
                data.optBoolean("outfit"),data.optBoolean("mood"),custom);
        List<RoleExtras.Field> items = new ArrayList<>();
        for (int i=0;i<fields.length();i++) {
            JSONObject item = fields.optJSONObject(i);
            if (item == null) continue;
            String label = item.optString("name").trim();
            if (RoleExtras.nameError(label,items,-1) == null)
                items.add(new RoleExtras.Field(label,item.optString("rule"),item.optString("initial"),
                        item.optBoolean("enabled"),item.optBoolean("score")));
        }
        return new RoleExtras(items,custom);
    }

    JSONObject prompt() throws JSONException {
        return new JSONObject().put("name", name).put("personality", personality)
                .put("perspective",firstPerson?"first":"third")
                .put("background", background).put("greeting", greeting)
                .put("scene", scene).put("length", length);
    }

    Persona withLength(int target) {
        return new Persona(id,name,personality,background,greeting,scene,avatar,player,target,
                portrait,userPhoto,cover,extras,firstPerson);
    }

    String narration() {
        return (firstPerson ? "用角色第一人称叙述动作和感受，例如：我望向窗外。" :
                "用第三人称叙述动作和感受，例如："+name+"望向窗外。")
                +"有人提问时先用一句“台词”直接回应，再展开描写。台词单独成段，自然使用人称，不替用户发言。";
    }

    JSONObject record() throws JSONException {
        JSONArray fields = new JSONArray();
        for (RoleExtras.Field item : extras.items) {
            fields.put(new JSONObject().put("name",item.name).put("rule",item.rule)
                    .put("initial",item.initial).put("enabled",item.enabled).put("score",item.score));
        }
        return prompt().put("id", id).put("avatar", avatar).put("player", player)
                .put("statusFields",fields).put("extraPrompt",extras.custom)
                .put("portrait", portrait).put("userPhoto", userPhoto).put("cover", cover);
    }

    static List<Persona> read(String saved) throws JSONException {
        List<Persona> roles = new ArrayList<>();
        if (saved.isEmpty()) {
            roles.add(new Persona("sky", "林栖", "沉静而好奇，喜欢用身边的小事解释星空",
                    "山顶天文台的观测员，擅长辨认星座，也会讲星星的故事。",
                    "林栖把望远镜调低了一点，向你招手。“来得正好，云刚刚散开。今晚想先看哪颗星？”",
                    "深夜，山顶天文台的露台上", 0, 4, 150));
            roles.add(new Persona("mail", "阿澈", "机灵、热情，爱收集奇怪的故事",
                    "在海边小镇经营一家只在雨天开门的邮局。",
                    "阿澈从柜台底下抽出一封泛黄的信。“信封上写着你的名字，寄出日期却是明天。要打开看看吗？”",
                    "雨声敲着老邮局的窗，屋里只有我们两个人", 1, 5, 200));
        } else {
            JSONArray data = new JSONArray(saved);
            for (int i = 0; i < data.length(); i++) roles.add(new Persona(data.getJSONObject(i)));
        }
        return roles;
    }
}
