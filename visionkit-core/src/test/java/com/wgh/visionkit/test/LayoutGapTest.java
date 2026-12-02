package com.wgh.visionkit.test;

import com.wgh.visionkit.api.LineSegment;
import com.wgh.visionkit.api.PageSize;
import com.wgh.visionkit.api.Point2D;
import com.wgh.visionkit.api.Rect;
import com.wgh.visionkit.layout.LayoutAnalyzer;
import com.wgh.visionkit.layout.LayoutConfig;
import com.wgh.visionkit.layout.LayoutInput;
import com.wgh.visionkit.layout.LayoutResult;
import com.wgh.visionkit.layout.Table;
import com.wgh.visionkit.layout.TableCell;
import com.wgh.visionkit.layout.TextBlock;

import java.util.ArrayList;
import java.util.List;

/**
 * Layout measurements: 3x3 ruled table, 3x3 with one merged cell, sparse
 * single-column table, and a nested 2x2 grid inside an outer 2x2 table.
 */
public final class LayoutGapTest {
    public static void main(String[] args) {
        PageSize page = new PageSize(300, 300);
        LayoutAnalyzer analyzer = new LayoutAnalyzer();
        LayoutConfig config = LayoutConfig.defaults();

        LayoutResult plain = analyzer.analyze(grid(page, false, false, false), config);
        Table plainTable = plain.pages().get(0).tables().get(0);
        System.out.println("layout plain: rows=" + plainTable.rows() + " cols="
                + plainTable.cols() + " cells=" + plainTable.cells().size());
        check(plainTable.rows() == 3 && plainTable.cols() == 3
                && plainTable.cells().size() == 9, "plain 3x3 grid");

        LayoutResult merged = analyzer.analyze(grid(page, true, false, false), config);
        Table mergedTable = merged.pages().get(0).tables().get(0);
        long spans = mergedTable.cells().stream().filter(c -> c.colSpan() > 1).count();
        System.out.println("layout merged: rows=" + mergedTable.rows() + " cols="
                + mergedTable.cols() + " cells=" + mergedTable.cells().size()
                + " multiColumnCells=" + spans);
        check(mergedTable.cells().size() == 8, "merged cell reduces cell count");
        check(spans == 1, "one merged cell detected");
        TableCell mergedCell = mergedTable.cells().stream()
                .filter(c -> c.colSpan() > 1).findFirst().orElseThrow();
        check(mergedCell.row() == 0 && mergedCell.col() == 0 && mergedCell.colSpan() == 2,
                "merged cell spans two columns");

        LayoutResult sparse = analyzer.analyze(grid(page, false, true, false), config);
        Table sparseTable = sparse.pages().get(0).tables().get(0);
        System.out.println("layout sparse: rows=" + sparseTable.rows() + " cols="
                + sparseTable.cols() + " cells=" + sparseTable.cells().size());
        check(sparseTable.rows() == 3 && sparseTable.cols() == 1
                && sparseTable.cells().size() == 3, "single-column table supported");

        LayoutResult nested = analyzer.analyze(grid(page, false, false, true), config);
        List<Table> tables = nested.pages().get(0).tables();
        System.out.println("layout nested: tables=" + tables.size() + " sizes="
                + tables.stream().map(t -> t.rows() + "x" + t.cols()).toList());
        check(tables.size() >= 2, "nested grid reported as a separate table");
        boolean inner = tables.stream().anyMatch(t -> t.rows() == 2 && t.cols() == 2
                && t.bbox().x1() >= 39 && t.bbox().x2() <= 121);
        check(inner, "inner 2x2 grid found");
        System.out.println("LAYOUT SELF-CHECKS PASSED");
    }

    private static LayoutInput grid(PageSize page, boolean merged, boolean singleColumn,
                                    boolean nested) {
        List<LineSegment> rules = new ArrayList<>();
        List<TextBlock> texts = new ArrayList<>();
        if (singleColumn) {
            for (int y : new int[]{30, 70, 110, 150}) {
                rules.add(hline(y, 20, 120));
            }
            rules.add(vline(20, 30, 150));
            rules.add(vline(120, 30, 150));
            texts.add(text("row-0", 25, 40, 60, 18));
            texts.add(text("row-2", 25, 120, 60, 18));
            return new LayoutInput(page, texts, rules, List.of());
        }
        if (nested) {
            rules.add(hline(30, 20, 260));
            rules.add(hline(150, 20, 260));
            rules.add(vline(20, 30, 150));
            rules.add(vline(260, 30, 150));
            for (float y : new float[]{50, 80, 110}) {
                rules.add(hline(y, 40, 120));
            }
            for (float x : new float[]{40, 80, 120}) {
                rules.add(vline(x, 50, 110));
            }
            texts.add(text("outer-left", 25, 40, 10, 8));
            texts.add(text("outer-right", 200, 40, 10, 8));
            texts.add(text("n00", 45, 55, 8, 8));
            texts.add(text("n01", 85, 55, 8, 8));
            texts.add(text("n10", 45, 90, 8, 8));
            texts.add(text("n11", 85, 90, 8, 8));
            return new LayoutInput(page, texts, rules, List.of());
        }
        float[] xs = {20, 100, 180, 260};
        float[] ys = {30, 110, 190, 270};
        if (merged) {
            for (float y : ys) {
                rules.add(hline(y, 20, 260));
            }
            rules.add(vline(20, 30, 270));
            rules.add(vline(100, 110, 270));
            rules.add(vline(180, 30, 270));
            rules.add(vline(260, 30, 270));
        } else {
            for (float y : ys) {
                rules.add(hline(y, 20, 260));
            }
            for (float x : xs) {
                rules.add(vline(x, 30, 270));
            }
        }
        for (int r = 0; r < 3; r++) {
            for (int c = 0; c < 3; c++) {
                if (merged && r == 0 && c == 1) {
                    continue;
                }
                texts.add(text("r" + r + "c" + c, xs[c] + 15, ys[r] + 20, 30, 16));
            }
        }
        return new LayoutInput(page, texts, rules, List.of());
    }

    private static LineSegment hline(float y, float x1, float x2) {
        return new LineSegment(new Point2D(x1, y), new Point2D(x2, y), 1f);
    }

    private static LineSegment vline(float x, float y1, float y2) {
        return new LineSegment(new Point2D(x, y1), new Point2D(x, y2), 1f);
    }

    private static TextBlock text(String value, float x, float y, float w, float h) {
        return new TextBlock(value, new Rect(x, y, x + w, y + h), 10f, 0.9f);
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
