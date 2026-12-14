package cn.suiwen.mobile;

/** One logical role reply may span several independently resumable model jobs. */
final class RoleLength {
    static final int MAX_CONTINUATIONS = 3;
    final int target;
    final int minimum;
    private int continuations;
    private String prefix = "";
    private int previousCount;

    RoleLength(int target) {
        this.target = target;
        minimum = target - target / 20;
    }

    // Measure the visible text after AnswerParts has removed thinking. Markdown
    // delimiters, whitespace and punctuation do not count as Chinese characters.
    static int count(String text) {
        int n = 0;
        for (int i = 0; i < text.length();) {
            int c = text.codePointAt(i);
            if (Character.isLetterOrDigit(c)) n++;
            i += Character.charCount(c);
        }
        return n;
    }

    int remaining() { return Math.max(20, target - previousCount); }
    boolean continuing() { return continuations > 0; }

    String instruction() {
        int words = remaining();
        int paragraphs = Math.max(1, Math.round(words / 65f));
        String structure = words < 100 ? "用一小段自然收尾。" :
                "分" + paragraphs + "段展开，每段约" +
                        Math.round(words / (float) paragraphs) + "个汉字，每段推进一个新细节。";
        String opening = continuing()
                ? "延续你刚才未写完的同一轮回复，直接从下一个动作或台词写起。不要复述已有内容，不要重新开场。只补写"
                : "请保持角色身份，这一轮的正文要写满";
        return opening + words + "个汉字左右，标点不计。" + structure
                + "只有角色说出口的台词用中文双引号“”包住。动作、旁白、内心想法和信件原文都不用引号。"
                + "不要替我说话，不要标注段落编号、解释要求或报告字数。";
    }

    boolean next(String answer) {
        int n = count(answer);
        if (n >= minimum || n <= previousCount || continuations >= MAX_CONTINUATIONS) return false;
        previousCount = n;
        prefix = answer.trim();
        continuations++;
        return true;
    }

    // Relay can replay a cumulative snapshot after reconnect. Always rebuild
    // the current leg against the same completed prefix instead of appending deltas.
    String join(String segment) {
        if (prefix.isEmpty()) return segment;
        String next = segment.trim();
        if (next.isEmpty() || prefix.startsWith(next)) return prefix;
        if (next.startsWith(prefix)) next = next.substring(prefix.length()).trim();
        else {
            // Suppress a repeated last sentence while it is still arriving.
            int start = Math.max(0, prefix.length() - 400);
            for (int i = start; i <= prefix.length() - 10; i++) {
                int length = prefix.length() - i;
                if (!prefix.regionMatches(i,next,0,Math.min(length,next.length()))) continue;
                if (next.length() <= length) return prefix;
                next = next.substring(length).trim();
                break;
            }
        }
        return next.isEmpty() ? prefix : prefix + "\n\n" + next;
    }

    // Finish on a sentence boundary. Do not split a quoted line or an action.
    int end(String text) {
        int n = 0, quotes = 0;
        boolean action = false, boundary = false, straightQuote = false;
        for (int i = 0; i < text.length();) {
            int c = text.codePointAt(i);
            if (boundary && !action && !straightQuote && quotes == 0 && "。！？!?…”’」』）".indexOf(c) < 0) return i;
            if (Character.isLetterOrDigit(c)) {
                n++;
                boundary = false;
            } else if (c == '*' && (i == 0 || text.charAt(i-1) != '\\')) {
                action = !action;
            } else if (c == '"' && (i == 0 || text.charAt(i-1) != '\\')) {
                straightQuote = !straightQuote;
            } else if ("“‘「『".indexOf(c) >= 0) {
                quotes++;
            } else if ("”’」』".indexOf(c) >= 0) {
                quotes = Math.max(0, quotes - 1);
            } else if (n >= minimum && "。！？!?…".indexOf(c) >= 0) {
                boundary = true;
            }
            i += Character.charCount(c);
        }
        return text.length();
    }
}
