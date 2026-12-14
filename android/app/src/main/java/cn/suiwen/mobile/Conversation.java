package cn.suiwen.mobile;

import org.json.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

final class Conversation {
    String id = UUID.randomUUID().toString();
    final JSONArray messages;
    long updated;
    String name = "";
    String draft = "";  // In-memory only, scoped to this conversation.
    Persona role;

    Conversation() { messages = new JSONArray(); }

    private Conversation(JSONArray legacy) { messages = legacy; }

    private Conversation(JSONObject record) throws JSONException {
        id = record.optString("id",id);
        messages = record.getJSONArray("messages");
        updated = record.optLong("updated");
        name = record.optString("name");
        if (record.optJSONObject("role") != null) role = new Persona(record.getJSONObject("role"));
    }

    static List<Conversation> read(String json) throws JSONException {
        List<Conversation> result = new ArrayList<>();
        JSONArray all = new JSONArray(json);
        for (int i = 0; i < all.length(); i++) {
            // Version 1 stored bare message arrays without timestamps.
            JSONArray legacy = all.optJSONArray(i);
            Conversation item = legacy != null ? new Conversation(legacy) : new Conversation(all.getJSONObject(i));
            if (item.messages.length() > 0) result.add(item);
        }
        return result;
    }

    static String encode(List<Conversation> all) {
        JSONArray records = new JSONArray();
        try {
            for (Conversation item : all) {
                records.put(new JSONObject().put("id",item.id).put("messages", item.messages)
                        .put("updated", item.updated).put("name", item.name)
                        .put("role", item.role == null ? null : item.role.record()));
            }
        } catch (JSONException impossible) {
            throw new IllegalStateException(impossible);
        }
        return records.toString();
    }

    String title() {
        if (!name.isEmpty()) return name;
        JSONObject first = messages.optJSONObject(0);
        if (first == null) return "新对话";
        return first.optString("content").replace('\n', ' ').trim();
    }

    Conversation branch(int before) throws JSONException {
        if (before<0 || before>=messages.length() || before%2!=0) throw new IllegalArgumentException();
        Conversation fork=new Conversation();
        fork.role=role;
        fork.name="分支 · "+title().substring(0,Math.min(32,title().length()));
        for(int i=0;i<before;i++) fork.messages.put(new JSONObject(messages.getJSONObject(i).toString()));
        return fork;
    }

    private ZonedDateTime local() {
        return Instant.ofEpochMilli(updated).atZone(ZoneId.systemDefault());
    }

    String group(LocalDate today) {
        if (updated == 0) return "更早的对话";
        LocalDate date = local().toLocalDate();
        String prefix = date.equals(today) ? "今天  ·  " : date.equals(today.minusDays(1)) ? "昨天  ·  " : "";
        String format = date.getYear() == today.getYear() ? "M月d日" : "yyyy年M月d日";
        return prefix + date.format(DateTimeFormatter.ofPattern(format, Locale.CHINA));
    }

    String time() {
        return updated == 0 ? "" : local().format(DateTimeFormatter.ofPattern("HH:mm", Locale.CHINA));
    }
}
