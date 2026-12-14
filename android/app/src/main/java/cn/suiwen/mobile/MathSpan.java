package cn.suiwen.mobile;

import android.graphics.*;
import android.text.*;
import android.text.style.LeadingMarginSpan;
import android.text.style.ReplacementSpan;
import java.util.*;

/** Offline layout of common chat math. All measurement runs on the Markdown worker. */
final class MathSpan extends ReplacementSpan {
    private static final Map<String, String> SYMBOLS = new HashMap<>();
    static {
        String[] names = ("alpha beta gamma delta epsilon varepsilon zeta eta theta iota kappa lambda mu nu xi " +
                "omicron pi rho sigma tau upsilon phi varphi chi psi omega Gamma Delta Theta Lambda Xi Pi Sigma Phi Psi Omega " +
                "cdot times div pm mp approx neq ne le leq ge geq equiv sim propto infty partial nabla " +
                "mid vert Vert lvert rvert lVert rVert to rightarrow leftarrow Rightarrow Leftrightarrow " +
                "sum prod int iint oint in notin subset subseteq supset supseteq cap cup emptyset forall exists " +
                "land lor neg ldots dots cdots degree perp angle therefore because").split(" ");
        String[] chars = ("α β γ δ ϵ ε ζ η θ ι κ λ μ ν ξ ο π ρ σ τ υ ϕ φ χ ψ ω Γ Δ Θ Λ Ξ Π Σ Φ Ψ Ω " +
                "· × ÷ ± ∓ ≈ ≠ ≠ ≤ ≤ ≥ ≥ ≡ ∼ ∝ ∞ ∂ ∇ ∣ | ‖ | | ‖ ‖ → → ← ⇒ ⇔ " +
                "∑ ∏ ∫ ∬ ∮ ∈ ∉ ⊂ ⊆ ⊃ ⊇ ∩ ∪ ∅ ∀ ∃ ∧ ∨ ¬ … … ⋯ ° ⊥ ∠ ∴ ∵").split(" ");
        for (int i = 0; i < names.length; i++) SYMBOLS.put(names[i], chars[i]);
    }

    private interface Drawing { void paint(Canvas canvas, float x, float y); }
    private static final class Box {
        final float width, up, down;
        final Drawing draw;
        Box(float width, float up, float down, Drawing draw) {
            this.width = width;
            this.up = up;
            this.down = down;
            this.draw = draw;
        }
    }

    private final ReplyMarkup.Formula formula;
    private Box layout;
    private float scale;
    private int width, up, down;

    MathSpan(ReplyMarkup.Formula formula) { this.formula = formula; }

    static void measureAll(CharSequence text, int available, TextPaint paint, boolean cell) {
        if (!(text instanceof Spanned)) return;
        Spanned spans = (Spanned) text;
        for (MathSpan span : spans.getSpans(0, spans.length(), MathSpan.class)) {
            int position = spans.getSpanStart(span);
            int room = available - 2;
            for (LeadingMarginSpan margin : spans.getSpans(position, position + 1, LeadingMarginSpan.class)) {
                room -= Math.max(0, margin.getLeadingMargin(true));
            }
            span.measure(Math.max(1, room), paint, cell);
        }
    }

    private void measure(int available, TextPaint base, boolean cell) {
        boolean block = formula.block && !cell;
        Parser parser = new Parser(formula.body, base);
        float size = base.getTextSize() * (block ? 1.08f : 1f);
        try {
            layout = parser.sequence(size, 0, available);
        } catch (IllegalArgumentException malformed) {
            layout = parser.label(formula.body, size);
        }
        scale = Math.min(1f, available / Math.max(1f, layout.width));
        width = block ? available : (int)Math.ceil(layout.width * scale);
        float padding = block ? size * .23f : 0;
        up = (int)Math.ceil(layout.up * scale + padding);
        down = (int)Math.ceil(layout.down * scale + padding);
    }

    @Override public int getSize(Paint paint, CharSequence text, int start, int end, Paint.FontMetricsInt fm) {
        if (fm != null) {
            paint.getFontMetricsInt(fm);
            fm.ascent = Math.min(fm.ascent, -up);
            fm.descent = Math.max(fm.descent, down);
            fm.top = Math.min(fm.top, fm.ascent);
            fm.bottom = Math.max(fm.bottom, fm.descent);
        }
        return width;
    }

    @Override public void draw(Canvas canvas, CharSequence text, int start, int end,
                               float x, int top, int y, int bottom, Paint paint) {
        canvas.save();
        canvas.translate(x + (width - layout.width * scale) / 2, y);
        canvas.scale(scale, scale);
        layout.draw.paint(canvas, 0, 0);
        canvas.restore();
    }

    private static final class Parser {
        private final String s;
        private final Paint paint;
        private final float minSize;
        private int pos;

        Parser(String source, Paint base) {
            s = source.replaceAll("\\\\(?:begin|end)\\{(?:aligned|align\\*?|equation\\*?|gathered)\\}", "")
                      .replace("&=", "=");
            paint = new Paint(base);
            paint.setTypeface(Typeface.SERIF);
            minSize = base.getTextSize() * .52f;
        }

        private Box label(String text, float size) {
            paint.setTextSize(size);
            return new Box(paint.measureText(text), -paint.ascent(), paint.descent(), (c,x,y) -> {
                paint.setTextSize(size);
                c.drawText(text, x, y, paint);
            });
        }

        private Box stack(List<Box> boxes, boolean horizontal, float gap) {
            if (boxes.size() == 1) return boxes.get(0);
            float width = 0, up = 0, down = 0;
            for (Box b : boxes) {
                if (horizontal) {
                    width += b.width;
                    up = Math.max(up, b.up);
                    down = Math.max(down, b.down);
                } else {
                    width = Math.max(width, b.width);
                    if (up == 0) { up = b.up; down = b.down; }
                    else down += gap + b.up + b.down;
                }
            }
            float first = up;
            return new Box(width, up, down, (c,x,y) -> {
                float offset = horizontal ? 0 : -first;
                for (Box b : boxes) {
                    if (horizontal) {
                        b.draw.paint(c, x + offset, y);
                        offset += b.width;
                    } else {
                        b.draw.paint(c, x, y + offset + b.up);
                        offset += b.up + b.down + gap;
                    }
                }
            });
        }

        private Box sequence(float size, int depth, int room) {
            List<Box> lines = new ArrayList<>(), row = new ArrayList<>();
            float used = 0;
            while (pos < s.length()) {
                while (pos < s.length() && Character.isWhitespace(s.charAt(pos))) pos++;
                if (pos == s.length() || s.charAt(pos) == '}') break;
                if (depth == 0 && s.startsWith("\\\\", pos)) {
                    pos += 2;
                    if (!row.isEmpty()) lines.add(stack(row, true, 0));
                    row = new ArrayList<>();
                    used = 0;
                    continue;
                }
                char ch = s.charAt(pos);
                Box item = atom(size, depth);
                Box hi = null, lo = null;
                while (pos < s.length() && "^_".indexOf(s.charAt(pos)) >= 0) {
                    char type = s.charAt(pos++);
                    Box arg = atom(Math.max(minSize, size * .7f), depth + 1);
                    if (type == '^') hi = arg;
                    else lo = arg;
                }
                if (hi != null || lo != null) item = scripts(item, hi, lo, size);
                // Fit short expressions like P(A|B) as a unit in narrow table headers.
                if (depth == 0 && used > 0 && ")]}）".indexOf(ch) < 0 && (used + item.width > room * 1.12f
                        || (used > room * .65f && "=+-".indexOf(ch) >= 0))) {
                    lines.add(stack(row, true, 0));
                    row = new ArrayList<>();
                    used = 0;
                }
                row.add(item);
                used += item.width;
            }
            if (pos < s.length()) pos++;
            if (!row.isEmpty()) lines.add(stack(row, true, 0));
            return stack(lines, false, size * .2f);
        }

        private Box atom(float size, int depth) {
            if (depth > 24) throw new IllegalArgumentException();
            while (pos < s.length() && Character.isWhitespace(s.charAt(pos))) pos++;
            if (pos == s.length()) return label("", size);
            char ch = s.charAt(pos++);
            if (ch == '{') return sequence(size, depth + 1, 0);
            if (ch != '\\') {
                if (ch == '|' || ch == '∣') return label(" ∣ ", size);
                if ("=+-<>".indexOf(ch) >= 0) return label(" " + (ch == '-' ? "−" : ch) + " ", size);
                int start = pos - 1;
                if (Character.isDigit(ch)) {
                    while (pos < s.length() && (Character.isDigit(s.charAt(pos)) || s.charAt(pos) == '.')) pos++;
                } else if (Character.isHighSurrogate(ch) && pos < s.length() && Character.isLowSurrogate(s.charAt(pos))) pos++;
                return label(s.substring(start, pos), size);
            }
            int start = pos;
            while (pos < s.length() && isLetter(s.charAt(pos))) pos++;
            if (pos == start) {
                if (pos == s.length()) return label("", size);
                char special = s.charAt(pos++);
                return label(",;: ".indexOf(special) >= 0 ? " " : special == '!' ? "" : String.valueOf(special), size);
            }
            String name = s.substring(start, pos);
            switch (name) {
                case "frac": case "dfrac": case "tfrac":
                    float smaller = Math.max(minSize, size * .88f);
                    return fraction(atom(smaller, depth + 1), atom(smaller, depth + 1), size);
                case "sqrt":
                    return radical(atom(size, depth + 1), size);
                case "quad": case "qquad": return label("　", size);
                case "left": case "right": case "displaystyle": case "limits":
                case "textstyle": case "big": case "Big": return label("", size);
                case "text": case "textrm": case "textbf":
                    if (pos < s.length() && s.charAt(pos) == '{') {
                        int close = s.indexOf('}', pos + 1);
                        if (close > pos) {
                            String content = s.substring(pos + 1, close);
                            if (!content.contains("{")) {
                                pos = close + 1;
                                return label(content.replace("\\%", "%"), size);
                            }
                        }
                    }
                    return atom(size, depth + 1);
                case "mathrm": case "mathbf": case "operatorname":
                case "mathit": case "mathbb":
                    return atom(size, depth + 1);
                default:
                    String symbol = SYMBOLS.get(name);
                    if (symbol == null) {
                        if (!name.matches("sin|cos|tan|cot|exp|ln|log|lim|min|max|argmax|argmin|det|Pr|arcsin|arccos|arctan"))
                            throw new IllegalArgumentException();
                        symbol = name;
                    }
                    if ("×÷·≈≠≤≥∈→⇒".contains(symbol)) symbol = " " + symbol + " ";
                    return label(symbol, size);
            }
        }

        private static boolean isLetter(char c) {
            return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z';
        }

        private Box scripts(Box base, Box hi, Box lo, float size) {
            float raise = Math.max(size * .5f, base.up - size * .4f);
            float lower = Math.max(size * .28f, base.down);
            float width = Math.max(hi == null ? 0 : hi.width, lo == null ? 0 : lo.width);
            return new Box(base.width + width,
                    hi == null ? base.up : Math.max(base.up, raise + hi.up),
                    lo == null ? base.down : Math.max(base.down, lower + lo.down), (c,x,y) -> {
                base.draw.paint(c, x, y);
                if (hi != null) hi.draw.paint(c, x + base.width, y - raise);
                if (lo != null) lo.draw.paint(c, x + base.width, y + lower);
            });
        }

        private Box fraction(Box a, Box b, float size) {
            float width = Math.max(a.width, b.width) + size * .32f;
            float center = size * .29f, gap = size * .1f;
            return new Box(width, center + gap + a.up + a.down, gap + b.up + b.down - center, (c,x,y) -> {
                a.draw.paint(c, x + (width - a.width) / 2, y - center - gap - a.down);
                b.draw.paint(c, x + (width - b.width) / 2, y - center + gap + b.up);
                c.drawRect(x, y - center - size * .025f, x + width, y - center + size * .025f, paint);
            });
        }

        private Box radical(Box arg, float size) {
            float lead = size * .65f, h = arg.up + size * .08f;
            return new Box(lead + arg.width, h + size * .08f, arg.down, (c,x,y) -> {
                paint.setStrokeWidth(size * .05f);
                c.drawLine(x, y - size * .28f, x + lead * .26f, y - size * .36f, paint);
                c.drawLine(x + lead * .26f, y - size * .36f, x + lead * .52f, y + arg.down, paint);
                c.drawLine(x + lead * .52f, y + arg.down, x + lead, y - h, paint);
                c.drawLine(x + lead, y - h, x + lead + arg.width, y - h, paint);
                arg.draw.paint(c, x + lead, y);
            });
        }
    }
}
