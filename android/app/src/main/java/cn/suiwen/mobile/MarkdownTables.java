package cn.suiwen.mobile;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.style.ReplacementSpan;
import io.noties.markwon.AbstractMarkwonPlugin;
import io.noties.markwon.MarkwonVisitor;
import org.commonmark.ext.gfm.tables.*;
import org.commonmark.node.Node;
import org.commonmark.parser.Parser;
import java.util.*;

/** Rows know their height before the TextView is laid out, even in a partial reply. */
final class MarkdownTables extends AbstractMarkwonPlugin {
    @Override public void configureParser(Parser.Builder parser) {
        parser.extensions(Collections.singletonList(TablesExtension.create()));
    }

    @Override public void configureVisitor(MarkwonVisitor.Builder builder) {
        builder.on(TableBlock.class, (visitor, table) -> {
            visitor.blockStart(table);
            int index = 0;
            boolean compactIndex = false;
            for (Node section = table.getFirstChild(); section != null; section = section.getNext()) {
                for (Node row = section.getFirstChild(); row != null; row = row.getNext()) {
                    List<Cell> cells = new ArrayList<>();
                    for (Node node = row.getFirstChild(); node != null; node = node.getNext()) {
                        TableCell cell = (TableCell) node;
                        int start = visitor.length();
                        visitor.visitChildren(cell);
                        cells.add(new Cell(visitor.builder().removeFromEnd(start), cell.getAlignment()));
                    }
                    if (cells.isEmpty()) continue;
                    if (index == 0) {
                        compactIndex = cells.size() >= 4 && cells.get(0).text.toString()
                                .matches("步骤|序号|编号|排名|#|No\\.?|Step");
                    } else visitor.forceNewLine();
                    // Keep the actual text available for selection and accessibility.
                    StringJoiner line = new StringJoiner("  ");
                    for (Cell cell : cells) line.add(cell.text);
                    visitor.builder().append(line.length() == 0 ? " " : line.toString(),
                            new Row(cells, index++, compactIndex));
                }
            }
            visitor.blockEnd(table);
        });
    }

    private static final class Cell {
        final CharSequence text;
        final Layout.Alignment alignment;
        StaticLayout layout;
        int left, right;
        Cell(CharSequence text, TableCell.Alignment align) {
            this.text = text;
            alignment = align == TableCell.Alignment.CENTER ? Layout.Alignment.ALIGN_CENTER
                    : align == TableCell.Alignment.RIGHT ? Layout.Alignment.ALIGN_OPPOSITE
                    : Layout.Alignment.ALIGN_NORMAL;
        }
    }

    static final class Row extends ReplacementSpan {
        private final List<Cell> cells;
        private final int index;
        private final boolean compactIndex;
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int height, width, pad;
        private float rule;

        Row(List<Cell> cells, int index, boolean compactIndex) {
            this.cells = cells;
            this.index = index;
            this.compactIndex = compactIndex;
        }

        // Run on the Markdown worker. Column widths depend only on the header and
        // available space, so a long value in a later row cannot move earlier rows.
        void measure(int available, TextPaint base) {
            width = Math.max(1, available - 1);
            TextPaint paint = new TextPaint();
            paint.set(base);
            paint.setTextSize(base.getTextSize() * .875f);
            paint.setFakeBoldText(index == 0);
            paint.setColor(index == 0 ? MainActivity.GREEN : MainActivity.INK);
            float density = base.density;
            rule = Math.max(1, .6f * density);
            int count = cells.size();
            int first = compactIndex ? Math.min(width / count, Math.round(paint.measureText("步骤") + 13 * density)) : width / count;
            pad = Math.min(Math.round(5 * density), first / 9);
            int left = 0;
            for (int i = 0; i < count; i++) {
                Cell cell = cells.get(i);
                cell.left = left;
                cell.right = count == 1 ? width : first + Math.round((width - first) * (i / (float) (count - 1)));
                int inner = Math.max(1, cell.right - left - 2 * pad);
                MathSpan.measureAll(cell.text, inner, paint, true);
                cell.layout = StaticLayout.Builder.obtain(cell.text, 0, cell.text.length(), paint, inner)
                        .setAlignment(cell.alignment).setIncludePad(false)
                        .setLineSpacing(density, 1f).build();
                height = Math.max(height, cell.layout.getHeight());
                left = cell.right;
            }
            height += Math.round(14 * density);
        }

        @Override public int getSize(Paint paint, CharSequence text, int start, int end, Paint.FontMetricsInt fm) {
            if (fm != null) {
                fm.top = fm.ascent = -height;
                fm.bottom = fm.descent = 0;
            }
            return width;
        }

        @Override public void draw(Canvas canvas, CharSequence text, int start, int end,
                                   float x, int top, int y, int bottom, Paint paint) {
            canvas.save();
            canvas.translate(x, y - height);
            fill.setColor(index == 0 ? MainActivity.MINT : index % 2 == 1 ? 0xfff4f8f6 : 0xffedf4f1);
            canvas.drawRoundRect(0, 0, width, height, 6 * rule, 6 * rule, fill);
            fill.setColor(0xffd4e4de);
            for (Cell cell : cells) {
                if (cell.left > 0) canvas.drawRect(cell.left, 0, cell.left + rule, height, fill);
                canvas.save();
                canvas.clipRect(cell.left, 0, cell.right, height);
                canvas.translate(cell.left + pad, (height - cell.layout.getHeight()) / 2f);
                cell.layout.draw(canvas);
                canvas.restore();
            }
            canvas.restore();
        }
    }
}
