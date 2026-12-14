package cn.suiwen.mobile;

import java.util.regex.*;

/** Operate on cumulative replies, including replayed snapshots after reconnect. */
final class AnswerParts {
    private static final Pattern TAG = Pattern.compile("(?i)`+|~{3,}|</?(?:thought|think)>");
    private static final String[] TAGS = {"<thought>", "</thought>", "<think>", "</think>"};
    final String answer, thinking;
    final boolean tagged;

    AnswerParts(String raw, String separate, boolean done) {
        if (raw.indexOf('<') < 0) {
            answer = raw;
            thinking = separate;
            tagged = false;
            return;
        }
        int end = raw.length();
        if (!done) {
            int open = raw.lastIndexOf('<');
            if (end - open < 10) {
                for (String tag : TAGS) {
                    if (tag.length() > end - open && raw.regionMatches(true, open, tag, 0, end - open)) {
                        end = open;
                        break;
                    }
                }
            }
        }
        StringBuilder text = new StringBuilder(), hidden = new StringBuilder();
        Matcher m = TAG.matcher(raw).region(0,end);
        int start = 0;
        boolean inside = false, found = false;
        String code = null;
        while (m.find()) {
            if (raw.charAt(m.start()) != '<') {
                if (!inside) {
                    if (code == null) code = m.group();
                    else if (code.equals(m.group())) code = null;
                }
                continue;
            }
            if (code != null) continue;
            (inside ? hidden : text).append(raw,start,m.start());
            inside = raw.charAt(m.start() + 1) != '/';
            if (inside && hidden.length() > 0) hidden.append('\n');
            found = true;
            start = m.end();
        }
        (inside ? hidden : text).append(raw,start,end);
        tagged = found;
        int first = 0;
        if (found) while (first < text.length() && Character.isWhitespace(text.charAt(first))) first++;
        answer = text.substring(first);
        thinking = separate + (separate.isEmpty() || hidden.length() == 0 ? "" : "\n") + hidden;
    }
}
