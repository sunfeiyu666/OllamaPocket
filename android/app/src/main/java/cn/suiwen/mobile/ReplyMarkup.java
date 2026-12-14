package cn.suiwen.mobile;

import java.util.*;
import java.util.regex.*;

/** Isolate math before CommonMark interprets pipes, asterisks or backslashes.
 * Only the display copy passes through here. History and copy keep the source. */
final class ReplyMarkup {
    static final class Formula {
        final String body;
        final boolean block;
        Formula(String body, boolean block) { this.body = body; this.block = block; }
    }

    private static final Pattern DIVIDER = Pattern.compile(
            "\\|?\\s*:?-+:?\\s*(?:\\|\\s*:?-+:?\\s*)+\\|?");
    private static final Pattern JOINED = Pattern.compile(
            "\\|[ \\t]+(?=\\|[ \\t]*:?-+:?[ \\t]*\\|)");
    private static final Pattern CONDITION = Pattern.compile(
            "(?:P|Pr|p)\\([^()\\n|]{1,64}\\|[^()\\n|]{1,64}\\)");
    private static final Pattern PARTIAL_DIVIDER = Pattern.compile("[| :\\t-]*");
    private final Map<Character, Formula> formulas = new HashMap<>();
    private int next;
    private String raw;

    Formula get(char key) { return formulas.get(key); }

    private char token(String body, boolean block) {
        while (next <= 0xf8ff && raw.indexOf(next) >= 0) next++;
        if (next > 0xf8ff) return '…';
        char key = (char) next++;
        formulas.put(key, new Formula(body, block));
        return key;
    }

    String prepare(String source, boolean preview) {
        formulas.clear();
        next = 0xe000;
        raw = source;
        StringBuilder result = new StringBuilder();
        int line = 0;
        int possibleHeader = -1;
        boolean indented = false;
        String fence = null;
        Matcher condition = CONDITION.matcher(source);
        while (line < source.length()) {
            int end = source.indexOf('\n', line);
            if (end < 0) end = source.length();
            String trimmed = source.substring(line, end).trim();
            indented = (source.startsWith("    ", line) || source.charAt(line) == '\t')
                    && (indented || line < 2 || source.charAt(line - 2) == '\n');
            if (fence != null || trimmed.startsWith("~~~") || trimmed.startsWith("```")) {
                possibleHeader = -1;
                if (fence == null) fence = trimmed.substring(0, run(trimmed, 0));
                else if (trimmed.startsWith(fence) && run(trimmed, 0) == trimmed.length()) fence = null;
                result.append(source, line, end);
            } else if (indented) {
                possibleHeader = -1;
                result.append(source, line, end);
            } else {
                StringBuilder out = new StringBuilder();
                for (int i = line; i < end;) {
                    char c = source.charAt(i);
                    if (c == '`') {
                        int after = run(source, i);
                        String ticks = source.substring(i, after);
                        int close = source.indexOf(ticks, after);
                        int stop = close < 0 || close >= end ? after : close + ticks.length();
                        String code = source.substring(i, stop);
                        out.append(trimmed.startsWith("|") ? code.replace("|", "\\|") : code);
                        i = stop;
                        continue;
                    }
                    if ((c == 'P' || c == 'p') && condition.region(i, end).lookingAt()) {
                        out.append(token(condition.group(), false));
                        i = condition.end();
                        continue;
                    }
                    if (c == '\\' && i + 1 < end && "$\\`|".indexOf(source.charAt(i + 1)) >= 0) {
                        out.append(source, i, i + 2);
                        i += 2;
                        continue;
                    }
                    String delimiter = c == '$' ? (source.startsWith("$$", i) ? "$$" : "$")
                            : source.startsWith("\\(", i) ? "\\)" : source.startsWith("\\[", i) ? "\\]" : null;
                    if (delimiter == null) {
                        out.append(c);
                        i++;
                        continue;
                    }
                    int start = i + delimiter.length();
                    boolean block = delimiter.equals("$$") || delimiter.equals("\\]");
                    int limit = block ? Math.min(source.length(), start + 4096) : end;
                    int close = start;
                    while (close < limit && !source.startsWith(delimiter, close)) {
                        close += source.charAt(close) == '\\' ? 2 : 1;
                    }
                    if (close >= limit) {
                        if (preview && limit == source.length() && (block || !delimiter.equals("$")
                                || start == limit || Character.isLetter(source.charAt(start)) || source.charAt(start) == '\\')) {
                            out.append('…');
                            end = limit;
                            break;
                        }
                        out.append(source, i, start);
                        i = start;
                        continue;
                    }
                    String body = source.substring(start, close).trim();
                    if (body.isEmpty() || (delimiter.equals("$") && Character.isWhitespace(source.charAt(close - 1))
                            && close + 1 < end && Character.isDigit(source.charAt(close + 1)))) {
                        out.append(source, i, start);
                        i = start;
                        continue;
                    }
                    i = close + delimiter.length();
                    // Keep the surrounding pair with the formula when scaling a narrow cell.
                    if (trimmed.startsWith("|") && out.length() > 0 && i < end) {
                        char left = out.charAt(out.length() - 1), right = source.charAt(i);
                        if ((left == '(' && right == ')') || (left == '（' && right == '）')) {
                            out.setLength(out.length() - 1);
                            body = left + body + right;
                            i++;
                        }
                    }
                    out.append(token(body, block));
                    if (i > end) {
                        end = source.indexOf('\n', i);
                        if (end < 0) end = source.length();
                    }
                }
                if (preview && possibleHeader >= 0 && end == source.length()
                        && PARTIAL_DIVIDER.matcher(out).matches()) {
                    result.setLength(possibleHeader);
                    result.append("\n表格生成中…");
                    break;
                }
                if (!trimmed.startsWith("|")) possibleHeader = -1;
                else if (possibleHeader == -1) possibleHeader = result.length();
                else possibleHeader = -2; // second or later line in a table
                if (preview && end >= source.length() - 1 && possibleHeader >= 0
                        && !JOINED.matcher(out).find()) result.append("\n表格生成中…");
                else if (out.indexOf("|") < 0) result.append(out);
                else appendTableLine(result, out.toString());
            }
            if (end < source.length()) result.append('\n');
            line = end + 1;
        }
        raw = null;
        return result.toString();
    }

    private static int run(String s, int start) {
        int i = start + 1;
        while (i < s.length() && s.charAt(i) == s.charAt(start)) i++;
        return i;
    }

    private void appendTableLine(StringBuilder result, String line) {
        String text = line.trim();
        if (text.startsWith("|")) {
            // Recover a flattened header + divider + rows only after validating the divider.
            Matcher join = JOINED.matcher(text);
            if (join.find()) {
                String[] parts = text.split("(?<=\\|)[ \\t]+(?=\\|)");
                if (parts.length >= 2 && DIVIDER.matcher(parts[1]).matches()) {
                    for (int i = 0; i < parts.length; i++) {
                        if (i != 0) result.append('\n');
                        appendLine(result, parts[i]);
                    }
                    return;
                }
            }
        }
        appendLine(result, line);
    }

    private static void appendLine(StringBuilder result, String text) {
        if (DIVIDER.matcher(text.trim()).matches() && result.length() > 1) {
            // A paragraph immediately before the header prevents GFM table detection.
            int header = result.lastIndexOf("\n", result.length() - 2) + 1;
            if (header > 1 && result.charAt(header - 2) != '\n'
                    && result.indexOf("|", header) >= 0) result.insert(header, '\n');
        }
        result.append(text);
    }
}
