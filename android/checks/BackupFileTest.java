package cn.suiwen.mobile;
import java.io.*;
import java.util.*;
import org.json.*;

public final class BackupFileTest {
    public static void main(String[] args) throws Exception {
        String id="0123456789abcdef0123456789abcdef";
        Map<String,String> data=new HashMap<>();
        data.put("memory/sky","周六去看星星");
        data.put("characters","[]");
        data.put("schema","1");
        data.put("tuning","{\"model\":{\"top_k\":30}}");
        String legacy="[[{\"role\":\"user\",\"content\":\"问题\"},{\"role\":\"assistant\",\"content\":\"回答\"}]]";
        Conversation first=Conversation.read(legacy).get(0);
        assert ChatRecords.conversations(ChatRecords.migrate(legacy,"[]","[]","")).size()==1;
        Conversation role=Conversation.read(legacy).get(0);
        role.role=Persona.read("").get(0);
        role.updated=100;
        JSONArray previous=new JSONArray(ChatRecords.encode(role));
        previous.getJSONObject(0).remove("id");
        List<Conversation> loaded=ChatRecords.conversations(ChatRecords.migrate("",legacy,previous.toString(),""));
        assert loaded.size()==2 && loaded.get(0).role.id.equals("sky") && loaded.get(1).role==null;
        assert loaded.get(0).messages.length()==2;
        try { ChatRecords.migrate("",legacy,"[broken",""); throw new AssertionError(); }
        catch(JSONException expected) {}
        first.messages.put(new JSONObject().put("role","user").put("content","第二个问题"));
        first.messages.put(new JSONObject().put("role","assistant").put("content","第二个回答"));
        Conversation fork=first.branch(2);
        assert !first.id.equals(fork.id);
        assert fork.messages.length()==2 && first.messages.length()==4;
        fork.messages.getJSONObject(0).put("content","修改");
        assert first.messages.getJSONObject(0).getString("content").equals("问题");
        for (int i=0;i<40;i++) {
            Conversation chat=first.branch(2);
            data.put("chat/"+chat.id,Conversation.encode(List.of(chat)));
        }
        byte[] photo={0,4,6,10,70};
        byte[] raw=BackupFile.serialize(data,Set.of(id),key->photo);
        char[] password="test-安全备份123".toCharArray();
        byte[] sealed=BackupFile.crypt(raw,password,true);
        BackupFile restored=new BackupFile(BackupFile.crypt(sealed,password,false));
        assert data.equals(restored.data);
        assert ChatRecords.conversations(restored.data).size()==40;
        ChatRecords.validate(restored.data);
        assert Arrays.equals(restored.images.get(id),photo);
        assert restored.data.size()==44;
        try { BackupFile.crypt(sealed,"incorrect password".toCharArray(),false); throw new AssertionError(); }
        catch(java.security.GeneralSecurityException expected) {}
        sealed[sealed.length-2]^=4;
        try { BackupFile.crypt(sealed,password,false); throw new AssertionError(); }
        catch(java.security.GeneralSecurityException expected) {}
        try { new BackupFile(Arrays.copyOf(raw,raw.length-1)); throw new AssertionError(); }
        catch(IOException expected) {}
        try { new BackupFile(BackupFile.serialize(Map.of("connection","do not import"),Set.of(),k->photo)); throw new AssertionError(); }
        catch(IOException expected) {}
        System.out.println("Backup encryption, integrity, branch and legacy tests passed");
    }
}
