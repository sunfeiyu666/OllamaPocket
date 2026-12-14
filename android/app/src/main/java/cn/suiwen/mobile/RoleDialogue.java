package cn.suiwen.mobile;

import java.util.function.BiConsumer;
import java.util.regex.Pattern;

/** Treat explicit dialogue as speech. Never infer it from the absence of action markers. */
final class RoleDialogue {
    private static final String OPEN = "“「『\"";
    private static final String CLOSE = "”」』\"";
    private static final Pattern NON_SPEECH = Pattern.compile(
            "(?:心想|暗想|默想|心里想|心中想|写着|写道|写的是|印着|刻着|信中说|信上说|信中写到|字样是)[：:,，\\s]*\\z");
    private static final Pattern QUOTED_TERM = Pattern.compile(
            "(?:这?[一二两三四五六七八九十几0-9]+个?字|字样|一词|这个词|的信|的字迹)");

    static void visit(CharSequence text, boolean preview, BiConsumer<Integer,Integer> speech) {
        int start = -1;
        char close = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\n') {
                start = -1;
                continue;
            }
            if (start < 0) {
                int kind = OPEN.indexOf(c);
                if (kind < 0) continue;
                start = i;
                close = CLOSE.charAt(kind);
            } else if (c == close) {
                if (i > start + 1 && spoken(text,start)
                        && !QUOTED_TERM.matcher(text).region(i+1,text.length()).lookingAt()) {
                    speech.accept(start,i+1);
                }
                start = -1;
            }
        }
        if (preview && start >= 0 && spoken(text,start)) speech.accept(start,text.length());
    }

    private static boolean spoken(CharSequence text, int start) {
        return !NON_SPEECH.matcher(text).region(Math.max(0,start-16),start).find();
    }
}
