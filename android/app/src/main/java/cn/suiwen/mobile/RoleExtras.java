package cn.suiwen.mobile;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Immutable per-character fields, in the order used in prompts and status cards. */
final class RoleExtras {
    static final class Field {
        final String name, rule, initial;
        final boolean enabled, score;

        Field(String name, String rule, String initial, boolean enabled, boolean score) {
            this.name = name.trim();
            this.rule = rule.trim();
            this.initial = initial.trim();
            this.enabled = enabled;
            this.score = score;
        }

        Field enabled(boolean on) { return new Field(name,rule,initial,on,score); }

        String description() {
            return (score ? "百分制 · " : "") + (initial.isEmpty() ? "" : "初始值 " + initial + " · ")
                    + (rule.isEmpty() ? "根据情节更新" : rule);
        }
    }

    static final RoleExtras NONE = defaults(false,false,false,"");
    static RoleExtras defaults(boolean affinity, boolean outfit, boolean mood, String custom) {
        return new RoleExtras(Arrays.asList(
                new Field("好感度","角色对主角的好感","",affinity,true),
                new Field("服装","简述角色此刻的穿着","",outfit,false),
                new Field("心理活动","用一句简短的第一人称独白描写角色当下的感受","",mood,false)),custom);
    }

    static String nameError(String name, List<Field> items, int editing) {
        if (name.isEmpty()) return "请填写状态名称";
        if (name.equals("角色状态") || name.matches(".*[：:|*`【】\\r\\n].*"))
            return "请换个名称，避开角色状态标题或格式符号";
        for (int i=0;i<items.size();i++) {
            if (i!=editing && items.get(i).name.equalsIgnoreCase(name)) return "已有同名状态项";
        }
        return null;
    }

    private static final String HEADER = "【角色状态】";
    private static final Pattern SCORE = Pattern.compile("^(\\d{1,3})(?![\\d.])");
    final List<Field> items;
    final String custom;
    private final Map<String,Field> active = new LinkedHashMap<>();
    private final Map<String,Field> labels = new HashMap<>();
    private final Pattern start, field;

    RoleExtras(List<Field> items, String custom) {
        this.items = Collections.unmodifiableList(new ArrayList<>(items));
        this.custom = custom.trim();
        for (Field item : items) if (item.enabled) active.put(item.name,item);
        labels.putAll(active);
        alias("服装","穿着");
        alias("心理活动","内心独白");
        if (active.isEmpty()) {
            start = field = null;
            return;
        }
        StringJoiner names = new StringJoiner("|");
        for (String name : labels.keySet()) names.add(Pattern.quote(name));
        String label = "(" + names + ")[ \\t]*[：:]";
        start = Pattern.compile("(?m)^[ \\t>*#`-]*(?:角色状态|" + names + ")\\**[ \\t]*[：:]");
        field = Pattern.compile(label + "[ \\t]*([^\\r\\n|]*?)(?=" + label + "|[\\r\\n|]|$)");
    }

    private void alias(String name, String alternate) {
        if (!active.containsKey(name)) return;
        for (Field item : items) if (item.name.equals(alternate)) return;
        labels.put(alternate,active.get(name));
    }

    boolean hasStatus() { return !active.isEmpty(); }

    String summary() {
        if (active.isEmpty() && custom.isEmpty()) return "未启用";
        StringJoiner s = new StringJoiner(" · ");
        if (active.size()>3) s.add("已启用 " + active.size() + " 项");
        else for (String name : active.keySet()) s.add(name);
        if (!custom.isEmpty()) s.add("自定义提示词");
        return s.toString();
    }

    String appendTo(String message, String previous, boolean statusOnly) {
        if (!hasStatus() && custom.isEmpty()) return message;
        StringBuilder text = new StringBuilder(message).append("\n\n【增强设定 · 本轮优先遵循】");
        if (hasStatus()) {
            State prior = new State(previous);
            String saved = prior.format(false);
            if (!saved.isEmpty()) text.append("\n上轮状态（延续情节，有依据才变化）\n").append(saved);
            text.append(statusOnly ? "\n只补充刚才回复结束时的角色状态，不重复正文。"
                    : "\n正文写完后，另起一行追加一次角色状态，不计入正文字数。");
            text.append("只输出以下项目，每项一行，保留名称，冒号后填实际内容，勿照抄说明。\n").append(HEADER);
            for (Field item : active.values()) {
                text.append('\n').append(item.name).append('：')
                        .append(item.rule.isEmpty() ? "根据情节简述当前状态" : item.rule.replace('\n',' '));
                if (!item.initial.isEmpty() && !prior.values.containsKey(item.name))
                    text.append("（初始值为").append(item.initial).append("）");
                if (item.score) text.append("，用0到100的整数表示，格式为分数/100");
            }
        }
        if (!custom.isEmpty()) text.append("\n【自定义要求】\n").append(custom);
        return text.toString();
    }

    int bodyEnd(String answer, boolean done) {
        if (!hasStatus()) return answer.length();
        int end = answer.indexOf(HEADER);
        if (end >= 0) {
            int line = answer.lastIndexOf('\n',end-1)+1;
            if (answer.substring(line,end).matches("[ \\t*#>`-]*")) end = line;
        } else {
            end = answer.length();
            Matcher m = start.matcher(answer);
            if (m.find() && m.start()>0) end = m.start();
            else if (!done) {
                int open = answer.lastIndexOf('【');
                if (open >= 0 && HEADER.startsWith(answer.substring(open))) end = open;
            }
        }
        if (!done || end < answer.length()) {
            while (end > 0 && Character.isWhitespace(answer.charAt(end-1))) end--;
        }
        return end;
    }

    final class State {
        private final Map<String,String> values = new HashMap<>();

        State(String footer) { include(footer); }

        void include(String footer) {
            if (!hasStatus() || footer.isEmpty()) return;
            Matcher fields = field.matcher(footer.replace("*","").replace("`",""));
            while (fields.find()) {
                Field item = labels.get(fields.group(1));
                String value = fields.group(2).trim();
                if (value.isEmpty() || value.equals("未提供") || values.containsKey(item.name)) continue;
                if (item.score) {
                    Matcher number = SCORE.matcher(value);
                    if (!number.find() || Integer.parseInt(number.group(1))>100) continue;
                    value = Integer.parseInt(number.group(1)) + "/100";
                }
                values.put(item.name,value);
            }
        }

        boolean complete() { return values.size()==active.size(); }

        String format(boolean placeholders) {
            StringJoiner lines = new StringJoiner("\n");
            for (String name : active.keySet()) {
                if (placeholders || values.containsKey(name))
                    lines.add(name + "：" + values.getOrDefault(name,"未提供"));
            }
            return lines.toString();
        }
    }
}
