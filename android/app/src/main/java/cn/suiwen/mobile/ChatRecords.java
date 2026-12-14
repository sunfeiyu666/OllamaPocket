package cn.suiwen.mobile;

import java.io.IOException;
import java.util.*;
import org.json.*;

final class ChatRecords {
    static Map<String,String> migrate(String mixed,String normal,String roles,String characters) throws Exception {
        List<Conversation> chats=new ArrayList<>();
        if(!mixed.isEmpty()) chats.addAll(Conversation.read(mixed));
        else {
            chats.addAll(Conversation.read(normal));
            chats.addAll(Conversation.read(roles));
        }
        Map<String,String> records=new HashMap<>();
        for(Conversation chat:chats) {
            if(records.put("chat/"+chat.id,encode(chat))!=null) throw new IOException("Duplicate chat");
        }
        records.put("characters",characters);
        records.put("schema","1");
        validate(records);
        return records;
    }

    static String encode(Conversation chat) {
        return Conversation.encode(Collections.singletonList(chat));
    }

    static List<Conversation> conversations(Map<String,String> records) throws Exception {
        List<Conversation> chats=new ArrayList<>();
        for(Map.Entry<String,String> entry:records.entrySet()) {
            if(!entry.getKey().startsWith("chat/")) continue;
            List<Conversation> one=Conversation.read(entry.getValue());
            if(one.size()!=1 || !entry.getKey().equals("chat/"+one.get(0).id)) throw new IOException();
            chats.add(one.get(0));
        }
        chats.sort((a,b)->Long.compare(b.updated,a.updated));
        return chats;
    }

    static Set<String> validate(Map<String,String> records) throws Exception {
        if(!"1".equals(records.get("schema")) || !records.containsKey("characters")) throw new IOException();
        List<Persona> roles=Persona.read(records.get("characters"));
        for(Conversation chat:conversations(records)) {
            if(chat.messages.length()%2!=0) throw new IOException();
            for(int i=0;i<chat.messages.length();i++) {
                JSONObject m=chat.messages.getJSONObject(i);
                if(!(i%2==0?"user":"assistant").equals(m.getString("role")) || !(m.get("content") instanceof String))
                    throw new IOException();
            }
            if(chat.role!=null) roles.add(chat.role);
        }
        Set<String> images=new HashSet<>();
        for(Persona p:roles) Collections.addAll(images,p.portrait,p.userPhoto,p.cover);
        images.remove("");
        for(String id:images) if(!id.matches("[a-f0-9]{32}")) throw new IOException();
        return images;
    }
}
