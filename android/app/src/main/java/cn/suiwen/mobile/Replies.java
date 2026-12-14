package cn.suiwen.mobile;

import android.app.AlertDialog;
import android.content.*;
import android.net.Uri;
import android.text.Spannable;
import android.text.Spanned;
import android.text.SpannableStringBuilder;
import android.text.style.ReplacementSpan;
import android.widget.*;
import io.noties.markwon.*;
import io.noties.markwon.core.MarkwonTheme;
import io.noties.markwon.core.spans.CodeBlockSpan;
import io.noties.markwon.core.spans.CodeSpan;
import io.noties.markwon.core.spans.EmphasisSpan;
import io.noties.markwon.core.spans.StrongEmphasisSpan;
import io.noties.markwon.ext.strikethrough.StrikethroughPlugin;
import android.text.TextPaint;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

/** Serialize parsing, including table layout metadata. Never block the UI on an old transcript. */
final class Replies {
    boolean roleMode;
    private final ExecutorService parser = Executors.newSingleThreadExecutor();
    private final Markwon markwon;
    private final ReplyMarkup markup = new ReplyMarkup();
    private final AtomicLong generation = new AtomicLong();

    Replies(Context context) {
        float density = context.getResources().getDisplayMetrics().density;
        markwon = Markwon.builder(context)
                .usePlugin(StrikethroughPlugin.create())
                .usePlugin(new MarkdownTables())
                .usePlugin(new AbstractMarkwonPlugin() {
                    @Override public void configureVisitor(MarkwonVisitor.Builder builder) {
                        builder.on(org.commonmark.node.Text.class, (visitor, node) -> {
                            String text = node.getLiteral();
                            int start = 0;
                            boolean inCell = false;
                            for (org.commonmark.node.Node parent = node.getParent(); parent != null; parent = parent.getParent()) {
                                if (parent instanceof org.commonmark.ext.gfm.tables.TableCell) inCell = true;
                            }
                            for (int i = 0; i < text.length(); i++) {
                                char ch = text.charAt(i);
                                if (ch < 0xe000 || ch > 0xf8ff) continue;
                                ReplyMarkup.Formula formula = markup.get(ch);
                                if (formula == null) continue;
                                if (start < i) visitor.builder().append(text.substring(start, i));
                                boolean block = formula.block && !inCell;
                                if (block && visitor.length() > 0) visitor.ensureNewLine();
                                visitor.builder().append(formula.body, new MathSpan(formula));
                                start = i + 1;
                                if (block && start < text.length()) visitor.ensureNewLine();
                            }
                            if (start < text.length()) visitor.builder().append(text.substring(start));
                        });
                    }
                    @Override public void configureTheme(MarkwonTheme.Builder t) {
                        t.headingTextSizeMultipliers(new float[]{1.55f, 1.38f, 1.24f, 1.12f, 1.06f, 1f})
                         .headingBreakHeight(0).linkColor(MainActivity.GREEN)
                         .listItemColor(MainActivity.GREEN).bulletWidth(Math.round(6 * density))
                         .blockQuoteColor(0xff79b4a3)
                         .blockMargin(Math.round(23 * density)).blockQuoteWidth(Math.round(3 * density))
                         .thematicBreakHeight(Math.round(density)).thematicBreakColor(0xffdce5e2)
                         .codeTextColor(MainActivity.GREEN).codeBackgroundColor(0xffe7f2ee)
                         .codeBlockBackgroundColor(0xffeff4f3).codeBlockTextColor(MainActivity.INK)
                         .codeBlockMargin(Math.round(10 * density));
                    }
                    @Override public void configureConfiguration(MarkwonConfiguration.Builder builder) {
                        builder.linkResolver((view, link) -> {
                            Uri url = Uri.parse(link);
                            if (!("https".equalsIgnoreCase(url.getScheme()) || "http".equalsIgnoreCase(url.getScheme()))
                                || url.getHost() == null) return;
                            new AlertDialog.Builder(context).setTitle("打开外部链接？").setMessage(link)
                                    .setNegativeButton("取消", null)
                                    .setPositiveButton("打开", (dialog, which) -> {
                                        try { context.startActivity(new Intent(Intent.ACTION_VIEW, url)); }
                                        catch (ActivityNotFoundException e) {
                                            Toast.makeText(context, "没有可用的浏览器", Toast.LENGTH_SHORT).show();
                                        }
                                    }).show();
                        });
                    }
                }).build();
    }

    void reset() { generation.incrementAndGet(); }
    void shutdown() { reset(); parser.shutdownNow(); }

    // Only close an unfinished emphasis run for a partial preview. Keep saved text verbatim.
    static String partial(String source) {
        int start = source.lastIndexOf('\n') + 1;
        if (source.indexOf('`', start) >= 0 || source.contains("```") || source.contains("~~~")) return source;
        int open = -1;
        for (int i = start; i < source.length() - 1; i++) {
            if (source.startsWith("**", i) && (i == 0 || source.charAt(i - 1) != '\\')) {
                open = open == -1 ? i : -1;
                i++;
            }
        }
        if (open == -1) return source;
        if (open + 2 == source.length()) return source.substring(0, open);
        return source + (source.endsWith("*") ? "*" : "**");
    }

    // Plain text can be drawn in the current frame. Parse the exact final Markdown
    // even when the stream looked like plain text.
    private static final java.util.regex.Pattern MARKUP =
            java.util.regex.Pattern.compile("[$*_~#`>\\[<|\\\\]|(?:^|\\n)\\s*(?:[-+]|[0-9]+[.)])");

    void preview(TextView view, String source) {
        if (!roleMode && !MARKUP.matcher(source).find()) {
            view.setTag(null);
            view.setText(source);
        } else {
            String preview = partial(source);
            if (roleMode && preview.equals(source)) {
                String last = source.substring(source.lastIndexOf('\n') + 1);
                int star = last.indexOf('*');
                if (star >= 0 && star == last.lastIndexOf('*') && star + 1 < last.length()
                        && !Character.isWhitespace(last.charAt(star + 1)) && !last.contains("\\")
                        && !source.contains("`") && !source.contains("~~~")) preview += "*";
            }
            display(view, preview, true);
        }
    }

    private static void styleRoleText(SpannableStringBuilder text, boolean preview, int width, TextPaint paint) {
        // Markwon already consumed the Markdown markers. Remove its typography as well,
        // so both *actions* and unmarked narration use the same body style.
        for (EmphasisSpan span : text.getSpans(0,text.length(),EmphasisSpan.class)) text.removeSpan(span);
        for (StrongEmphasisSpan span : text.getSpans(0,text.length(),StrongEmphasisSpan.class)) text.removeSpan(span);
        java.util.List<int[]> ranges = new java.util.ArrayList<>();
        RoleDialogue.visit(text,preview,(start,end) -> {
            if (text.getSpans(start,end,CodeSpan.class).length != 0
                    || text.getSpans(start,end,CodeBlockSpan.class).length != 0
                    || text.getSpans(start,end,ReplacementSpan.class).length != 0) return;
            ranges.add(new int[]{start,end});
        });
        // Work backwards so inserted paragraph breaks do not invalidate earlier offsets.
        for(int i=ranges.size()-1;i>=0;i--) {
            int start=ranges.get(i)[0], end=ranges.get(i)[1];
            String words=text.subSequence(start,end).toString();
            int after=end;
            while(after<text.length() && text.charAt(after)==' ') after++;
            text.replace(end,after,after<text.length() && text.charAt(after)!='\n'?"\n":"");
            text.setSpan(new DialogueBox(words,width,paint),start,end,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            int before=start;
            while(before>0 && text.charAt(before-1)==' ') before--;
            text.replace(before,start,before>0 && text.charAt(before-1)!='\n'?"\n":"");
        }
    }

    // Keep one parse in flight and only the most recent pending snapshot per message.
    // Long answers should keep rendering even when tokens arrive faster than Markdown parses.
    private static final class Pending {
        String latest;
        int width;
        boolean busy, preview;
    }

    void display(TextView view, String source) {
        display(view, source, false);
    }

    private void display(TextView view, String source, boolean preview) {
        Pending pending;
        if (view.getTag() instanceof Pending) {
            pending = (Pending) view.getTag();
        } else {
            pending = new Pending();
            view.setTag(pending);
            view.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> {
                if (view.getTag() == pending && r-l != or-ol) display(view, pending.latest, pending.preview);
            });
        }
        int width = view.getWidth() - view.getCompoundPaddingLeft() - view.getCompoundPaddingRight();
        if (width == pending.width && source.equals(pending.latest) && pending.preview == preview) return;
        pending.preview = preview;
        pending.latest = source;
        pending.width = width;
        if (!pending.busy && width > 0) parse(view, pending);
    }

    private void parse(TextView view, Pending pending) {
        long ticket = generation.get();
        pending.busy = true;
        String source = pending.latest;
        boolean role = roleMode;
        boolean preview = pending.preview;
        int width = pending.width;
        TextPaint paint = new TextPaint();
        paint.set(view.getPaint());
        parser.execute(() -> {
            if (ticket != generation.get()) return;
            Spanned result;
            try {
                result = markwon.toMarkdown(markup.prepare(source, preview));
                Spannable formatted;
                if (role) {
                    SpannableStringBuilder styled = new SpannableStringBuilder(result);
                    styleRoleText(styled,preview,width,paint);
                    formatted=styled;
                } else formatted=android.text.SpannableString.valueOf(result);
                MathSpan.measureAll(formatted, width, paint, false);
                // Keep paragraph breaks, but reduce the empty line height on small displays.
                for (int i = 1; i < formatted.length(); i++) {
                    if (formatted.charAt(i) == '\n' && formatted.charAt(i - 1) == '\n') {
                        formatted.setSpan(new android.text.style.RelativeSizeSpan(.46f),
                                i, i + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    }
                }
                for (MarkdownTables.Row row : formatted.getSpans(0, formatted.length(), MarkdownTables.Row.class)) {
                    row.measure(width, paint);
                }
                result = formatted;
            }
            catch (RuntimeException invalid) { result = null; }
            final Spanned parsed = result;
            view.post(() -> {
                if (ticket != generation.get() || view.getTag() != pending) return;
                pending.busy = false;
                if (pending.width == width) {
                    if (parsed == null) view.setText(source);
                    else markwon.setParsedMarkdown(view, parsed);
                }
                if (pending.width > 0 && (pending.width != width || pending.preview != preview || !source.equals(pending.latest))) {
                    parse(view, pending);
                }
            });
        });
    }
}
