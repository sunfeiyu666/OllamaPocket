package cn.suiwen.mobile;

import java.util.List;
import org.json.*;

/** Uses the Android Studio layoutlib implementation of org.json. */
public final class RoleStorageTest {
    public static void main(String[] args) throws Exception {
        Persona old = Persona.read("[{\"name\":\"阿澈\",\"length\":200}]").get(0);
        assert !old.extras.hasStatus() && old.extras.custom.isEmpty();
        assert !old.firstPerson && old.narration().contains("第三人称");
        Persona firstPerson=new Persona(old.record().put("perspective","first")).withLength(400);
        assert firstPerson.narration().contains("第一人称");
        assert new Persona(firstPerson.record()).firstPerson;
        assert firstPerson.prompt().getString("perspective").equals("first");
        JSONObject edited = new JSONObject().put("name","阿澈").put("affinity",true).put("outfit",true)
                .put("mood",true).put("extraPrompt","每次最多变化 3 分。");
        Persona saved = Persona.read(new JSONArray().put(edited).toString()).get(0);
        assert saved.extras.items.size()==3;
        for (RoleExtras.Field item : saved.extras.items) assert item.enabled;
        assert saved.extras.items.get(0).score;
        assert !saved.prompt().has("extraPrompt");
        Conversation chat = new Conversation();
        chat.role = saved.withLength(300);
        String footer = "好感度：38/100\n服装：蓝格围裙\n心理活动：有点好奇。";
        chat.messages.put(new JSONObject().put("role","user").put("content","你好"));
        chat.messages.put(new JSONObject().put("role","assistant").put("content","“好久不见。”")
                .put("roleStatus",footer).put("thinking","test"));
        Conversation restored = Conversation.read(Conversation.encode(List.of(chat))).get(0);
        assert restored.role.length == 300;
        assert restored.role.extras.custom.equals("每次最多变化 3 分。");
        assert restored.role.extras.summary().equals(saved.extras.summary());
        JSONObject reply = restored.messages.getJSONObject(1);
        assert reply.getString("content").equals("“好久不见。”");
        assert reply.getString("roleStatus").equals(footer);
        String next = restored.role.extras.appendTo("你好",reply.optString("roleStatus"),false);
        assert next.contains(footer) && next.endsWith(saved.extras.custom) && !next.contains("test");
        JSONObject data = saved.record();
        JSONArray items = data.getJSONArray("statusFields");
        items.getJSONObject(0).put("name","信任度").put("initial","20").put("rule","缓慢增加");
        items.getJSONObject(1).put("enabled",false);
        items.remove(2);
        chat.role = new Persona(data).withLength(200);
        Persona custom = Conversation.read(Conversation.encode(List.of(chat))).get(0).role;
        assert custom.extras.items.size()==2;
        assert custom.extras.items.get(0).name.equals("信任度");
        assert custom.extras.items.get(0).initial.equals("20");
        assert custom.extras.items.get(0).rule.equals("缓慢增加");
        assert !custom.extras.items.get(1).enabled;
        data.put("statusFields",new JSONArray());
        Persona empty = new Persona(data);
        assert new Persona(empty.record()).extras.items.isEmpty();
        assert empty.extras.custom.equals(saved.extras.custom);
        System.out.println("RoleStorage tests passed");
    }
}
