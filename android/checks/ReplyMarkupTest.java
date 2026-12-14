package cn.suiwen.mobile;

import java.util.Collections;
import org.commonmark.ext.gfm.tables.*;
import org.commonmark.node.*;
import org.commonmark.parser.Parser;

/** Run with Java assertions enabled and the app's CommonMark jars on the classpath. */
public final class ReplyMarkupTest {
    private static final Parser GFM = Parser.builder()
            .extensions(Collections.singletonList(TablesExtension.create())).build();
    private static final ReplyMarkup markup = new ReplyMarkup();

    private static void table(String source, int columns) {
        String normalized = markup.prepare(source, false);
        Node node = GFM.parse(normalized).getLastChild();
        assert node instanceof TableBlock : normalized;
        int rows = 0;
        for (Node part = node.getFirstChild(); part != null; part = part.getNext()) {
            for (Node row = part.getFirstChild(); row != null; row = row.getNext()) {
                int count = 0;
                for (Node cell = row.getFirstChild(); cell != null; cell = cell.getNext()) count++;
                assert count == columns : normalized;
                rows++;
            }
        }
        assert rows == 2 : normalized;
    }

    public static void main(String[] args) {
        String header = "| 领域 | 目标 | 先验 $P(A)$ | 证据 $B$ | 后验 $P(A|B)$ | 示例 |";
        String divider = "|:---|---|---|---|---|---:|";
        String row = "| 分类 | 预测 | 0.4 | 1 | $P(A|B)$ | 正例 |";
        String table = header + "\n" + divider + "\n" + row;
        table("应用举例\n" + table, 6);
        table(table.replace("\n", " "), 6);
        table(table.replace("$", ""), 6);
        table("| `a|b` | value |\n|---|---|\n| 1 | 2 |", 2);
        table("x | y\n---|---\n1 | 2", 2);
        String literal = "```python\ncost = '$4'\n$P(A|B)$\n```\n`$x$` 与 `P(A|B)`，\\$5，$5 和 $10";
        assert markup.prepare(literal, false).equals(literal);
        String source = "$P(A|B)$ $$\\frac{a}{b}$$ \\(x_i^2\\) \\[\n\\sqrt{x}\n\\]";
        String normalized = markup.prepare(source, false);
        String[] tokens = normalized.split(" ");
        assert tokens.length == 4;
        for (int i = 0; i < 4; i++) {
            ReplyMarkup.Formula formula = markup.get(tokens[i].charAt(0));
            assert formula.block == (i % 2 == 1);
        }
        assert markup.get(tokens[0].charAt(0)).body.equals("P(A|B)");
        assert markup.get(tokens[1].charAt(0)).body.equals("\\frac{a}{b}");
        assert markup.prepare("$unfinished", false).equals("$unfinished");
        assert !markup.prepare(header + "\n|:---|---", true).contains("|");
        String stream = source + "\n\n" + table;
        for (int i = 0; i <= stream.length(); i++) GFM.parse(markup.prepare(stream.substring(0,i), true));
        System.out.println("ReplyMarkup tests passed");
    }
}
