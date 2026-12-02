package com.wgh.visionkit.layout;

import com.wgh.visionkit.api.InsufficientDataException;
import com.wgh.visionkit.api.InvalidInputException;
import com.wgh.visionkit.api.LineSegment;
import com.wgh.visionkit.api.LayoutWarning;
import com.wgh.visionkit.api.PageSize;
import com.wgh.visionkit.api.Rect;
import com.wgh.visionkit.api.ResourceLimitException;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Document layout analysis from text blocks, separator rules and image blocks.
 *
 * <p>Text blocks are grouped with recursive XY-cut; region types are inferred
 * from position and font size; reading order is produced by one of the three
 * configured strategies. No OCR, PDF parsing or bitmap analysis happens here:
 * callers (or the optional PDFBox adapter) supply the text layer.</p>
 *
 * <p>Stateless and thread-safe.</p>
 */
public final class LayoutAnalyzer {
    private static final float EPS = 1e-3f;

    public LayoutResult analyze(LayoutInput input, LayoutConfig config) {
        if (input == null) {
            throw new InvalidInputException("input is null");
        }
        if (config == null) {
            throw new InvalidInputException("config is null");
        }
        PageSize page = input.pageSize();
        List<LayoutWarning> warnings = new ArrayList<>();
        List<Block> blocks = validateAndCollect(input, page);
        if (blocks.isEmpty()) {
            throw new InsufficientDataException("no usable text blocks");
        }
        List<Rect> images = validateImageBlocks(input.imageBlocks(), page);

        List<Group> groups = xyCut(blocks, config.xyCutMinGap(), 0);
        List<Group> kept = new ArrayList<>();
        for (Group group : groups) {
            if (group.bbox().area() < config.minRegionArea()) {
                warnings.add(new LayoutWarning("REGION_TOO_SMALL",
                        "region below minRegionArea was dropped", group.bbox()));
            } else {
                kept.add(group);
            }
        }
        if (kept.isEmpty()) {
            throw new InsufficientDataException("all regions are below minRegionArea");
        }

        float medianFont = medianFontSize(blocks);
        List<Region> regions = new ArrayList<>();
        List<Integer> textRegionIds = new ArrayList<>();
        for (Group group : kept) {
            Region region = new Region(regions.size(), group.bbox(),
                    classify(group, medianFont, page), confidence(group));
            regions.add(region);
            textRegionIds.add(region.regionId());
        }

        List<Integer> readingOrder = switch (config.readingOrderMode()) {
            case XY_CUT -> new ArrayList<>(textRegionIds);
            case DOCSTRUM -> reorder(regions, textRegionIds, docstrumOrder(kept));
            case VORONOI -> reorder(regions, textRegionIds, voronoiOrder(kept));
        };
        if (config.readingOrderMode() != ReadingOrderMode.XY_CUT) {
            warnings.add(new LayoutWarning(
                    "READING_ORDER_APPROXIMATE",
                    "reading order mode " + config.readingOrderMode() + " uses a column approximation",
                    null));
        }

        List<Table> tables = new ArrayList<>();
        if (config.detectTables()) {
            List<Table> fromRules = tablesFromRules(input.rules(), blocks);
            if (!fromRules.isEmpty()) {
                tables.addAll(fromRules);
            } else {
                Table aligned = alignedTable(kept);
                if (aligned != null) {
                    tables.add(aligned);
                    warnings.add(new LayoutWarning("TABLE_HEURISTIC",
                            "table detected from aligned text blocks, not from ruling lines", aligned.bbox()));
                }
            }
        }
        for (Table table : tables) {
            boolean marked = false;
            for (int i = 0; i < regions.size(); i++) {
                Region region = regions.get(i);
                if (region.type() != RegionType.FIGURE
                        && table.bbox().contains(region.bbox().center().x(), region.bbox().center().y())) {
                    regions.set(i, new Region(region.regionId(), region.bbox(), RegionType.TABLE,
                            Math.min(1f, region.confidence() + 0.1f)));
                    marked = true;
                }
            }
            if (!marked) {
                Region tableRegion = new Region(regions.size(), table.bbox(),
                        RegionType.TABLE, 1f);
                regions.add(tableRegion);
                readingOrder.add(tableRegion.regionId());
            }
        }

        for (Rect image : images) {
            boolean covered = false;
            for (Region region : regions) {
                float intersection = image.intersection(region.bbox()).area();
                if (intersection >= 0.5f * image.area()) {
                    covered = true;
                    break;
                }
            }
            if (!covered) {
                Region figure = new Region(regions.size(), image, RegionType.FIGURE, 1f);
                regions.add(figure);
                readingOrder.add(figure.regionId());
            }
        }

        if (regions.size() > config.maxRegions()) {
            throw new ResourceLimitException(
                    "region count " + regions.size() + " exceeds maxRegions " + config.maxRegions());
        }
        PageLayout pageLayout = new PageLayout(1, regions, readingOrder, tables);
        return new LayoutResult(List.of(pageLayout), warnings);
    }

    private static List<Block> validateAndCollect(LayoutInput input, PageSize page) {
        List<Block> blocks = new ArrayList<>();
        for (TextBlock textBlock : input.textBlocks()) {
            if (textBlock == null) {
                throw new InvalidInputException("text block is null");
            }
            validateInside(textBlock.bbox(), page);
            if (textBlock.text().isBlank()) {
                throw new InvalidInputException("text block text is blank",
                        java.util.Map.of("bbox", textBlock.bbox()));
            }
            blocks.add(new Block(textBlock, textBlock.bbox()));
        }
        return blocks;
    }

    private static List<Rect> validateImageBlocks(List<Rect> images, PageSize page) {
        List<Rect> out = new ArrayList<>(images.size());
        for (Rect image : images) {
            if (image == null) {
                throw new InvalidInputException("image block is null");
            }
            validateInside(image, page);
            out.add(image);
        }
        return out;
    }

    private static void validateInside(Rect rect, PageSize page) {
        if (rect.x1() < -EPS || rect.y1() < -EPS
                || rect.x2() > page.width() + EPS || rect.y2() > page.height() + EPS) {
            throw new InvalidInputException("block bbox " + rect + " is outside page "
                    + page.width() + "x" + page.height(),
                    java.util.Map.of("bbox", rect, "pageWidth", page.width(),
                            "pageHeight", page.height()));
        }
    }

    private static List<Group> xyCut(List<Block> blocks, float minGap, int depth) {
        if (blocks.size() <= 1 || depth > 64) {
            return List.of(group(blocks));
        }
        Split xSplit = bestXSplit(blocks, minGap);
        Split ySplit = bestYSplit(blocks, minGap);
        boolean horizontal;
        Split chosen;
        if (xSplit == null && ySplit == null) {
            return List.of(group(blocks));
        } else if (xSplit == null) {
            chosen = ySplit;
            horizontal = true;
        } else if (ySplit == null) {
            chosen = xSplit;
            horizontal = false;
        } else if (ySplit.gap() >= xSplit.gap()) {
            chosen = ySplit;
            horizontal = true;
        } else {
            chosen = xSplit;
            horizontal = false;
        }
        List<Block> sorted = new ArrayList<>(blocks);
        if (horizontal) {
            sorted.sort(Comparator.comparingDouble(b -> b.bbox().y1()));
        } else {
            sorted.sort(Comparator.comparingDouble(b -> b.bbox().x1()));
        }
        if (chosen.index() <= 0 || chosen.index() >= sorted.size()) {
            return List.of(group(blocks));
        }
        List<Block> first = new ArrayList<>(sorted.subList(0, chosen.index()));
        List<Block> second = new ArrayList<>(sorted.subList(chosen.index(), sorted.size()));
        List<Group> out = new ArrayList<>();
        out.addAll(xyCut(first, minGap, depth + 1));
        out.addAll(xyCut(second, minGap, depth + 1));
        return out;
    }

    private static Split bestXSplit(List<Block> blocks, float minGap) {
        List<Block> sorted = new ArrayList<>(blocks);
        sorted.sort(Comparator.comparingDouble(b -> b.bbox().x1()));
        float maxRight = sorted.get(0).bbox().x2();
        float bestGap = -1f;
        int bestIndex = -1;
        for (int i = 1; i < sorted.size(); i++) {
            float gap = sorted.get(i).bbox().x1() - maxRight;
            if (gap >= minGap && gap > bestGap) {
                bestGap = gap;
                bestIndex = i;
            }
            maxRight = Math.max(maxRight, sorted.get(i).bbox().x2());
        }
        return bestIndex < 0 ? null : new Split(bestIndex, bestGap);
    }

    private static Split bestYSplit(List<Block> blocks, float minGap) {
        List<Block> sorted = new ArrayList<>(blocks);
        sorted.sort(Comparator.comparingDouble(b -> b.bbox().y1()));
        float maxBottom = sorted.get(0).bbox().y2();
        float bestGap = -1f;
        int bestIndex = -1;
        for (int i = 1; i < sorted.size(); i++) {
            float gap = sorted.get(i).bbox().y1() - maxBottom;
            if (gap >= minGap && gap > bestGap) {
                bestGap = gap;
                bestIndex = i;
            }
            maxBottom = Math.max(maxBottom, sorted.get(i).bbox().y2());
        }
        return bestIndex < 0 ? null : new Split(bestIndex, bestGap);
    }

    private static Group group(List<Block> blocks) {
        float x1 = Float.MAX_VALUE;
        float y1 = Float.MAX_VALUE;
        float x2 = -Float.MAX_VALUE;
        float y2 = -Float.MAX_VALUE;
        for (Block block : blocks) {
            x1 = Math.min(x1, block.bbox().x1());
            y1 = Math.min(y1, block.bbox().y1());
            x2 = Math.max(x2, block.bbox().x2());
            y2 = Math.max(y2, block.bbox().y2());
        }
        return new Group(List.copyOf(blocks), new Rect(x1, y1, x2, y2));
    }

    private static RegionType classify(Group group, float medianFont, PageSize page) {
        float centerY = group.bbox().center().y();
        if (centerY < page.height() * 0.08f) {
            return RegionType.HEADER;
        }
        if (centerY > page.height() * 0.92f) {
            return RegionType.FOOTER;
        }
        float maxFont = 0f;
        for (Block block : group.blocks()) {
            maxFont = Math.max(maxFont, block.text().fontSize());
        }
        if (medianFont > 0f && maxFont >= medianFont * 1.3f
                && group.bbox().y1() <= page.height() * 0.4f) {
            return RegionType.TITLE;
        }
        return RegionType.PARAGRAPH;
    }

    private static float confidence(Group group) {
        float covered = 0f;
        for (Block block : group.blocks()) {
            covered += block.bbox().area();
        }
        float fill = Math.min(1f, covered / Math.max(group.bbox().area(), 1f));
        return 0.5f + 0.5f * fill;
    }

    private static float medianFontSize(List<Block> blocks) {
        List<Float> sizes = new ArrayList<>();
        for (Block block : blocks) {
            if (block.text().fontSize() > 0f) {
                sizes.add(block.text().fontSize());
            }
        }
        if (sizes.isEmpty()) {
            return 0f;
        }
        sizes.sort(Float::compare);
        return sizes.get(sizes.size() / 2);
    }

    private static List<Integer> reorder(List<Region> regions, List<Integer> ids, List<Group> order) {
        List<Integer> result = new ArrayList<>(order.size());
        for (Group group : order) {
            int index = indexOfGroup(regions, group);
            if (index >= 0) {
                result.add(ids.get(index));
            }
        }
        for (Integer id : ids) {
            if (!result.contains(id)) {
                result.add(id);
            }
        }
        return result;
    }

    private static int indexOfGroup(List<Region> regions, Group group) {
        for (int i = 0; i < regions.size(); i++) {
            Rect bbox = regions.get(i).bbox();
            if (Math.abs(bbox.x1() - group.bbox().x1()) < EPS
                    && Math.abs(bbox.y1() - group.bbox().y1()) < EPS
                    && Math.abs(bbox.x2() - group.bbox().x2()) < EPS
                    && Math.abs(bbox.y2() - group.bbox().y2()) < EPS) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Column-aware bottom-up ordering used for DOCSTRUM: text groups are first
     * merged into lines by vertical overlap, then lines are clustered into
     * columns by horizontal overlap, and columns are read left to right, top to
     * bottom.
     */
    private static List<Group> docstrumOrder(List<Group> groups) {
        List<Line> lines = new ArrayList<>();
        List<Group> sorted = new ArrayList<>(groups);
        sorted.sort(Comparator.comparingDouble((Group g) -> g.bbox().y1())
                .thenComparingDouble(g -> g.bbox().x1()));
        for (Group group : sorted) {
            Line target = null;
            for (Line line : lines) {
                if (verticalOverlapRatio(line.bbox(), group.bbox()) >= 0.5f) {
                    target = line;
                    break;
                }
            }
            if (target == null) {
                target = new Line();
                lines.add(target);
            }
            target.add(group);
        }
        for (Line line : lines) {
            line.groups.sort(Comparator.comparingDouble(g -> g.bbox().x1()));
        }
        List<Column> columns = new ArrayList<>();
        lines.sort(Comparator.comparingDouble(line -> line.bbox().x1()));
        for (Line line : lines) {
            Column target = null;
            for (Column column : columns) {
                if (horizontalOverlapRatio(column.bbox(), line.bbox()) >= 0.5f) {
                    target = column;
                    break;
                }
            }
            if (target == null) {
                target = new Column();
                columns.add(target);
            }
            target.add(line);
        }
        columns.sort(Comparator.comparingDouble(column -> column.bbox().x1()));
        List<Group> ordered = new ArrayList<>();
        for (Column column : columns) {
            column.lines.sort(Comparator.comparingDouble(line -> line.bbox().y1()));
            for (Line line : column.lines) {
                ordered.addAll(line.groups);
            }
        }
        return ordered;
    }

    /**
     * Voronoi-style ordering approximated by 1D k-means on the group centres:
     * the number of columns is chosen by penalised within-cluster variance, then
     * groups are read cell by cell.
     */
    private static List<Group> voronoiOrder(List<Group> groups) {
        int n = groups.size();
        if (n <= 1) {
            return new ArrayList<>(groups);
        }
        double[] centers = new double[n];
        for (int i = 0; i < n; i++) {
            centers[i] = groups.get(i).bbox().center().x();
        }
        double variance = variance(centers);
        int maxK = Math.min(4, n);
        int bestK = 1;
        int[] bestAssignment = new int[n];
        double bestScore = Double.POSITIVE_INFINITY;
        for (int k = 1; k <= maxK; k++) {
            KMeansResult result = kMeans1D(centers, k);
            double score = result.sse / (n * Math.max(variance, 1.0)) + 0.1 * k;
            if (score < bestScore) {
                bestScore = score;
                bestK = k;
                bestAssignment = result.assignment;
            }
        }
        double[] means = new double[bestK];
        int[] counts = new int[bestK];
        for (int i = 0; i < n; i++) {
            means[bestAssignment[i]] += centers[i];
            counts[bestAssignment[i]]++;
        }
        for (int k = 0; k < bestK; k++) {
            means[k] = counts[k] == 0 ? Double.MAX_VALUE : means[k] / counts[k];
        }
        final int chosenK = bestK;
        final int[] assignment = bestAssignment;
        Integer[] order = new Integer[chosenK];
        for (int k = 0; k < chosenK; k++) {
            order[k] = k;
        }
        java.util.Arrays.sort(order, Comparator.comparingDouble(k -> means[k]));
        List<Group> sorted = new ArrayList<>(groups);
        int[] rank = new int[chosenK];
        for (int i = 0; i < chosenK; i++) {
            rank[order[i]] = i;
        }
        sorted.sort(Comparator.comparingInt((Group g) -> rank[assignment[indexOf(groups, g)]])
                .thenComparingDouble(g -> g.bbox().y1())
                .thenComparingDouble(g -> g.bbox().x1()));
        return sorted;
    }

    private static int indexOf(List<Group> groups, Group group) {
        for (int i = 0; i < groups.size(); i++) {
            if (groups.get(i) == group) {
                return i;
            }
        }
        return 0;
    }

    private static double variance(double[] values) {
        double mean = 0.0;
        for (double value : values) {
            mean += value;
        }
        mean /= values.length;
        double sum = 0.0;
        for (double value : values) {
            double diff = value - mean;
            sum += diff * diff;
        }
        return sum / values.length;
    }

    private static KMeansResult kMeans1D(double[] values, int k) {
        double[] sorted = values.clone();
        java.util.Arrays.sort(sorted);
        double[] means = new double[k];
        for (int i = 0; i < k; i++) {
            means[i] = sorted[Math.min(sorted.length - 1, (i * 2 + 1) * sorted.length / (2 * k))];
        }
        int[] assignment = new int[values.length];
        for (int iteration = 0; iteration < 30; iteration++) {
            boolean changed = false;
            for (int i = 0; i < values.length; i++) {
                int best = 0;
                double bestDistance = Math.abs(values[i] - means[0]);
                for (int c = 1; c < k; c++) {
                    double distance = Math.abs(values[i] - means[c]);
                    if (distance < bestDistance) {
                        bestDistance = distance;
                        best = c;
                    }
                }
                if (assignment[i] != best) {
                    assignment[i] = best;
                    changed = true;
                }
            }
            double[] sums = new double[k];
            int[] counts = new int[k];
            for (int i = 0; i < values.length; i++) {
                sums[assignment[i]] += values[i];
                counts[assignment[i]]++;
            }
            for (int c = 0; c < k; c++) {
                if (counts[c] > 0) {
                    means[c] = sums[c] / counts[c];
                }
            }
            if (!changed) {
                break;
            }
        }
        double sse = 0.0;
        for (int i = 0; i < values.length; i++) {
            double diff = values[i] - means[assignment[i]];
            sse += diff * diff;
        }
        return new KMeansResult(assignment, sse);
    }

    private static float verticalOverlapRatio(Rect a, Rect b) {
        float overlap = Math.min(a.y2(), b.y2()) - Math.max(a.y1(), b.y1());
        if (overlap <= 0f) {
            return 0f;
        }
        return overlap / Math.max(EPS, Math.min(a.height(), b.height()));
    }

    private static float horizontalOverlapRatio(Rect a, Rect b) {
        float overlap = Math.min(a.x2(), b.x2()) - Math.max(a.x1(), b.x1());
        if (overlap <= 0f) {
            return 0f;
        }
        return overlap / Math.max(EPS, Math.min(a.width(), b.width()));
    }

    private static List<Table> tablesFromRules(List<LineSegment> rules, List<Block> blocks) {
        List<HRule> horizontals = new ArrayList<>();
        List<VRule> verticals = new ArrayList<>();
        for (LineSegment rule : rules) {
            float x1 = Math.min(rule.start().x(), rule.end().x());
            float x2 = Math.max(rule.start().x(), rule.end().x());
            float y1 = Math.min(rule.start().y(), rule.end().y());
            float y2 = Math.max(rule.start().y(), rule.end().y());
            float dx = x2 - x1;
            float dy = y2 - y1;
            if (dy <= 3f && dx >= 20f) {
                horizontals.add(new HRule((y1 + y2) * 0.5f, x1, x2));
            } else if (dx <= 3f && dy >= 20f) {
                verticals.add(new VRule((x1 + x2) * 0.5f, y1, y2));
            }
        }
        if (horizontals.isEmpty() || verticals.isEmpty()) {
            return List.of();
        }
        float tolerance = clusteringTolerance(horizontals.stream().map(HRule::y).toList());
        List<Float> rowCandidates = clusterPositions(
                horizontals.stream().map(HRule::y).toList(), tolerance);
        List<Float> colCandidates = clusterPositions(
                verticals.stream().map(VRule::x).toList(), tolerance);
        List<Float> rowLines = filterSupportedRows(rowCandidates, horizontals, verticals, tolerance);
        List<Float> colLines = filterSupportedColumns(colCandidates, horizontals, verticals, tolerance);
        if (rowLines.size() < 2 || colLines.size() < 2) {
            return List.of();
        }
        int rows = rowLines.size() - 1;
        int cols = colLines.size() - 1;
        List<TableCell> cells = mergedCells(rowLines, colLines, horizontals, verticals,
                tolerance, blocks);
        Rect bbox = new Rect(colLines.get(0), rowLines.get(0),
                colLines.get(colLines.size() - 1), rowLines.get(rowLines.size() - 1));
        Table outer = new Table(bbox, rows, cols, cells);
        List<Table> tables = new ArrayList<>();
        tables.add(outer);
        tables.addAll(nestedTables(horizontals, verticals, blocks, tolerance));
        return tables;
    }

    /**
     * Builds cells while honouring merged regions: an internal boundary that has
     * no ruling segment across the full cell edge means the two cells are one.
     * The grid lines themselves still come from the supported full-width lines,
     * so a merged cell does not remove its row or column from the grid.
     */
    private static List<TableCell> mergedCells(List<Float> rowLines, List<Float> colLines,
                                               List<HRule> horizontals, List<VRule> verticals,
                                               float tolerance, List<Block> blocks) {
        int rows = rowLines.size() - 1;
        int cols = colLines.size() - 1;
        boolean[][] consumed = new boolean[rows][cols];
        List<TableCell> cells = new ArrayList<>();
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                if (consumed[r][c]) {
                    continue;
                }
                int rowSpan = 1;
                while (r + rowSpan < rows && !hasHorizontalBoundary(horizontals,
                        rowLines.get(r + rowSpan), colLines.get(c), colLines.get(c + 1),
                        tolerance)) {
                    rowSpan++;
                }
                int colSpan = 1;
                boolean extend = true;
                while (extend && c + colSpan < cols) {
                    float boundary = colLines.get(c + colSpan);
                    for (int rr = r; rr < r + rowSpan; rr++) {
                        if (hasVerticalBoundary(verticals, boundary, rowLines.get(rr),
                                rowLines.get(rr + 1), tolerance)) {
                            extend = false;
                            break;
                        }
                    }
                    if (extend) {
                        colSpan++;
                    }
                }
                for (int rr = r; rr < r + rowSpan; rr++) {
                    for (int cc = c; cc < c + colSpan; cc++) {
                        consumed[rr][cc] = true;
                    }
                }
                Rect cell = new Rect(colLines.get(c), rowLines.get(r),
                        colLines.get(c + colSpan), rowLines.get(r + rowSpan));
                cells.add(new TableCell(r, c, rowSpan, colSpan, textInside(cell, blocks), cell));
            }
        }
        return cells;
    }

    private static boolean hasHorizontalBoundary(List<HRule> horizontals, float y,
                                                 float x1, float x2, float tolerance) {
        float required = 0.7f * (x2 - x1);
        for (HRule rule : horizontals) {
            if (Math.abs(rule.y - y) > tolerance) {
                continue;
            }
            float overlap = Math.min(rule.x2, x2) - Math.max(rule.x1, x1);
            if (overlap >= required) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasVerticalBoundary(List<VRule> verticals, float x,
                                               float y1, float y2, float tolerance) {
        float required = 0.7f * (y2 - y1);
        for (VRule rule : verticals) {
            if (Math.abs(rule.x - x) > tolerance) {
                continue;
            }
            float overlap = Math.min(rule.y2, y2) - Math.max(rule.y1, y1);
            if (overlap >= required) {
                return true;
            }
        }
        return false;
    }

    /**
     * Finds nested grids by grouping rules with identical local span: an inner
     * table produces at least three horizontal rules sharing a short x-range and
     * three vertical rules sharing a short y-range. The inner grid is returned as
     * its own {@link Table}; the outer grid may still include the inner lines, so
     * the caller must prefer the smaller table when both cover the same area.
     */
    private static List<Table> nestedTables(List<HRule> horizontals, List<VRule> verticals,
                                            List<Block> blocks, float tolerance) {
        List<Table> nested = new ArrayList<>();
        java.util.Map<String, List<HRule>> horizontalGroups = new java.util.LinkedHashMap<>();
        for (HRule rule : horizontals) {
            String key = Math.round(rule.x1) + ":" + Math.round(rule.x2);
            horizontalGroups.computeIfAbsent(key, ignored -> new ArrayList<>()).add(rule);
        }
        java.util.Map<String, List<VRule>> verticalGroups = new java.util.LinkedHashMap<>();
        for (VRule rule : verticals) {
            String key = Math.round(rule.y1) + ":" + Math.round(rule.y2);
            verticalGroups.computeIfAbsent(key, ignored -> new ArrayList<>()).add(rule);
        }
        float pageArea = 0f;
        if (!horizontals.isEmpty() && !verticals.isEmpty()) {
            float minX = Float.MAX_VALUE;
            float maxX = -Float.MAX_VALUE;
            float minY = Float.MAX_VALUE;
            float maxY = -Float.MAX_VALUE;
            for (HRule rule : horizontals) {
                minX = Math.min(minX, rule.x1);
                maxX = Math.max(maxX, rule.x2);
                minY = Math.min(minY, rule.y);
                maxY = Math.max(maxY, rule.y);
            }
            for (VRule rule : verticals) {
                minX = Math.min(minX, rule.x);
                maxX = Math.max(maxX, rule.x);
                minY = Math.min(minY, rule.y1);
                maxY = Math.max(maxY, rule.y2);
            }
            pageArea = Math.max(1f, (maxX - minX) * (maxY - minY));
        }
        for (List<HRule> hGroup : horizontalGroups.values()) {
            if (hGroup.size() < 3) {
                continue;
            }
            List<Float> rowLines = clusterPositions(
                    hGroup.stream().map(HRule::y).toList(), Math.max(tolerance, 1.5f));
            if (rowLines.size() < 3) {
                continue;
            }
            float x1 = hGroup.get(0).x1;
            float x2 = hGroup.get(0).x2;
            for (List<VRule> vGroup : verticalGroups.values()) {
                if (vGroup.size() < 3) {
                    continue;
                }
                float y1 = vGroup.get(0).y1;
                float y2 = vGroup.get(0).y2;
                if (y1 < rowLines.get(0) - 2f || y2 > rowLines.get(rowLines.size() - 1) + 2f
                        || vGroup.get(0).x < x1 - 2f
                        || vGroup.get(vGroup.size() - 1).x > x2 + 2f) {
                    continue;
                }
                List<Float> colLines = clusterPositions(
                        vGroup.stream().map(VRule::x).toList(), Math.max(tolerance, 1.5f));
                if (colLines.size() < 3) {
                    continue;
                }
                Rect bbox = new Rect(colLines.get(0), rowLines.get(0),
                        colLines.get(colLines.size() - 1), rowLines.get(rowLines.size() - 1));
                if (bbox.area() < 0.05f * pageArea || bbox.area() > 0.6f * pageArea) {
                    continue;
                }
                List<TableCell> cells = mergedCells(rowLines, colLines, hGroup, vGroup,
                        Math.max(tolerance, 1.5f), blocks);
                Table table = new Table(bbox, rowLines.size() - 1, colLines.size() - 1, cells);
                boolean duplicate = false;
                for (Table existing : nested) {
                    if (existing.bbox().intersection(bbox).area() > 0.9f * bbox.area()) {
                        duplicate = true;
                        break;
                    }
                }
                if (!duplicate) {
                    nested.add(table);
                }
            }
        }
        return nested;
    }

    /**
     * A line is only part of the grid when at least two perpendicular rules
     * cross it inside its own span. This removes stray short rules that the old
     * implementation promoted to full grid lines.
     */
    private static List<Float> filterSupportedRows(List<Float> candidates,
                                                   List<HRule> horizontals,
                                                   List<VRule> verticals,
                                                   float tolerance) {
        List<Float> kept = new ArrayList<>();
        for (float y : candidates) {
            int support = 0;
            for (HRule rule : horizontals) {
                if (Math.abs(rule.y - y) > tolerance) {
                    continue;
                }
                int crossings = 0;
                for (VRule vertical : verticals) {
                    if (vertical.x >= rule.x1 - 3f && vertical.x <= rule.x2 + 3f) {
                        crossings++;
                    }
                }
                support = Math.max(support, crossings);
            }
            if (support >= 2) {
                kept.add(y);
            }
        }
        return kept;
    }

    private static List<Float> filterSupportedColumns(List<Float> candidates,
                                                      List<HRule> horizontals,
                                                      List<VRule> verticals,
                                                      float tolerance) {
        List<Float> kept = new ArrayList<>();
        for (float x : candidates) {
            int support = 0;
            for (VRule rule : verticals) {
                if (Math.abs(rule.x - x) > tolerance) {
                    continue;
                }
                int crossings = 0;
                for (HRule horizontal : horizontals) {
                    if (horizontal.y >= rule.y1 - 3f && horizontal.y <= rule.y2 + 3f) {
                        crossings++;
                    }
                }
                support = Math.max(support, crossings);
            }
            if (support >= 2) {
                kept.add(x);
            }
        }
        return kept;
    }

    /**
     * Tolerance derived from the spacing between candidate lines: two rules
     * describing the same line are within a few pixels, while distinct grid
     * lines are far apart.
     */
    private static float clusteringTolerance(List<Float> values) {
        if (values.size() < 2) {
            return 1.5f;
        }
        List<Float> sorted = new ArrayList<>(values);
        sorted.sort(Float::compare);
        List<Float> gaps = new ArrayList<>();
        for (int i = 1; i < sorted.size(); i++) {
            float gap = sorted.get(i) - sorted.get(i - 1);
            if (gap > 0.5f) {
                gaps.add(gap);
            }
        }
        if (gaps.isEmpty()) {
            return 1.5f;
        }
        gaps.sort(Float::compare);
        float median = gaps.get(gaps.size() / 2);
        return Math.max(1.5f, Math.min(4f, median * 0.04f));
    }

    private static List<Float> clusterPositions(List<Float> values, float tolerance) {
        List<Float> sorted = new ArrayList<>(values);
        sorted.sort(Float::compare);
        List<Float> out = new ArrayList<>();
        double sum = 0.0;
        int count = 0;
        for (float value : sorted) {
            if (count == 0) {
                sum = value;
                count = 1;
                continue;
            }
            double mean = sum / count;
            if (value - mean <= tolerance) {
                sum += value;
                count++;
            } else {
                out.add((float) (sum / count));
                sum = value;
                count = 1;
            }
        }
        if (count > 0) {
            out.add((float) (sum / count));
        }
        return out;
    }

    private record HRule(float y, float x1, float x2) {
    }

    private record VRule(float x, float y1, float y2) {
    }

    private static String textInside(Rect cell, List<Block> blocks) {
        StringBuilder builder = new StringBuilder();
        for (Block block : blocks) {
            if (cell.contains(block.bbox().center().x(), block.bbox().center().y())) {
                if (builder.length() > 0) {
                    builder.append(' ');
                }
                builder.append(block.text().text());
            }
        }
        return builder.toString();
    }

    /**
     * Column geometry derived from the text itself rather than a fixed k-means
     * {@code k}: candidates are split at gaps larger than half the median text
     * width, columns supported by fewer than two rows are merged into their
     * nearest neighbour, and cell edges use the median of member edges so a
     * single outlier cannot stretch a column across the page.
     */
    private static Table alignedTable(List<Group> groups) {
        if (groups.size() < 4) {
            return null;
        }
        float rowTolerance = Math.max(2f, medianDimension(groups, true) * 0.5f);
        List<Row> rows = new ArrayList<>();
        List<Group> sorted = new ArrayList<>(groups);
        sorted.sort(Comparator.comparingDouble(g -> g.bbox().center().y()));
        for (Group group : sorted) {
            Row target = null;
            for (Row row : rows) {
                if (Math.abs(row.centerY - group.bbox().center().y()) <= rowTolerance) {
                    target = row;
                    break;
                }
            }
            if (target == null) {
                target = new Row(group.bbox().center().y(), rowTolerance);
                rows.add(target);
            }
            target.add(group);
        }
        if (rows.size() < 2) {
            return null;
        }
        int maxCells = 0;
        int multiCellRows = 0;
        for (Row row : rows) {
            maxCells = Math.max(maxCells, row.groups.size());
            if (row.groups.size() >= 2) {
                multiCellRows++;
            }
        }
        if (maxCells < 2 || multiCellRows < 2) {
            return null;
        }
        List<Group> flat = new ArrayList<>();
        for (Row row : rows) {
            flat.addAll(row.groups);
        }
        List<Float> centers = new ArrayList<>(flat.size());
        for (Group group : flat) {
            centers.add(group.bbox().center().x());
        }
        float columnTolerance = Math.max(2f, medianDimension(groups, false) * 0.5f);
        List<ColumnCluster> clusters = clusterColumns(flat, centers, columnTolerance);
        clusters = mergeUnsupported(clusters, columnTolerance);
        if (clusters.size() < 2) {
            return null;
        }
        int cols = clusters.size();
        int[] groupColumn = new int[flat.size()];
        for (int i = 0; i < flat.size(); i++) {
            groupColumn[i] = nearestCluster(clusters, centers.get(i));
        }
        boolean[][] occupied = new boolean[rows.size()][cols];
        String[][] texts = new String[rows.size()][cols];
        int index = 0;
        for (int r = 0; r < rows.size(); r++) {
            for (Group ignored : rows.get(r).groups) {
                int c = groupColumn[index];
                occupied[r][c] = true;
                texts[r][c] = (texts[r][c] == null ? "" : texts[r][c] + " ") + joinGroup(flat.get(index));
                index++;
            }
        }
        int nonEmpty = 0;
        for (boolean[] row : occupied) {
            for (boolean cell : row) {
                if (cell) {
                    nonEmpty++;
                }
            }
        }
        if (nonEmpty < 4 || nonEmpty < 0.3 * rows.size() * cols) {
            return null;
        }
        float[] columnLeft = new float[cols];
        float[] columnRight = new float[cols];
        for (int c = 0; c < cols; c++) {
            List<Float> left = new ArrayList<>();
            List<Float> right = new ArrayList<>();
            for (int i = 0; i < flat.size(); i++) {
                if (groupColumn[i] == c) {
                    left.add(flat.get(i).bbox().x1());
                    right.add(flat.get(i).bbox().x2());
                }
            }
            columnLeft[c] = median(left);
            columnRight[c] = median(right);
        }
        List<TableCell> cells = new ArrayList<>();
        for (int r = 0; r < rows.size(); r++) {
            float top = medianOfRow(rows.get(r), true);
            float bottom = medianOfRow(rows.get(r), false);
            for (int c = 0; c < cols; c++) {
                if (occupied[r][c]) {
                    Rect cellBbox = new Rect(columnLeft[c], top, columnRight[c], bottom);
                    cells.add(new TableCell(r, c, 1, 1,
                            texts[r][c] == null ? "" : texts[r][c].trim(), cellBbox));
                }
            }
        }
        Rect bbox = unionGroups(flat);
        return new Table(bbox, rows.size(), cols, cells);
    }

    private static List<ColumnCluster> clusterColumns(List<Group> flat, List<Float> centers,
                                                      float tolerance) {
        Integer[] order = new Integer[centers.size()];
        for (int i = 0; i < order.length; i++) {
            order[i] = i;
        }
        java.util.Arrays.sort(order, Comparator.comparingDouble(centers::get));
        List<ColumnCluster> clusters = new ArrayList<>();
        ColumnCluster current = null;
        for (int index : order) {
            float center = centers.get(index);
            if (current == null || center - current.mean > tolerance) {
                current = new ColumnCluster();
                clusters.add(current);
            }
            current.add(center);
        }
        return clusters;
    }

    private static List<ColumnCluster> mergeUnsupported(List<ColumnCluster> clusters,
                                                        float tolerance) {
        boolean changed = true;
        List<ColumnCluster> result = new ArrayList<>(clusters);
        while (changed && result.size() > 2) {
            changed = false;
            for (int i = 0; i < result.size(); i++) {
                if (result.get(i).support >= 2) {
                    continue;
                }
                int nearest = -1;
                double best = Double.MAX_VALUE;
                for (int j = 0; j < result.size(); j++) {
                    if (i == j) {
                        continue;
                    }
                    double distance = Math.abs(result.get(i).mean - result.get(j).mean);
                    if (distance < best) {
                        best = distance;
                        nearest = j;
                    }
                }
                if (nearest >= 0) {
                    result.get(nearest).merge(result.get(i));
                    result.remove(i);
                    changed = true;
                    break;
                }
            }
        }
        result.sort(Comparator.comparingDouble(cluster -> cluster.mean));
        return result;
    }

    private static int nearestCluster(List<ColumnCluster> clusters, float center) {
        int best = 0;
        double bestDistance = Double.MAX_VALUE;
        for (int i = 0; i < clusters.size(); i++) {
            double distance = Math.abs(clusters.get(i).mean - center);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = i;
            }
        }
        return best;
    }

    private static float medianDimension(List<Group> groups, boolean height) {
        List<Float> values = new ArrayList<>(groups.size());
        for (Group group : groups) {
            values.add(height ? group.bbox().height() : group.bbox().width());
        }
        return median(values);
    }

    private static float medianOfRow(Row row, boolean top) {
        List<Float> values = new ArrayList<>(row.groups.size());
        for (Group group : row.groups) {
            values.add(top ? group.bbox().y1() : group.bbox().y2());
        }
        return median(values);
    }

    private static float median(List<Float> values) {
        if (values.isEmpty()) {
            return 0f;
        }
        List<Float> sorted = new ArrayList<>(values);
        sorted.sort(Float::compare);
        return sorted.get(sorted.size() / 2);
    }

    private static final class ColumnCluster {
        private double sum;
        private int count;
        private int support;
        private float mean;

        private void add(float center) {
            sum += center;
            count++;
            support++;
            mean = (float) (sum / count);
        }

        private void merge(ColumnCluster other) {
            sum += other.sum;
            count += other.count;
            support += other.support;
            mean = (float) (sum / count);
        }
    }

    private static String joinGroup(Group group) {
        StringBuilder builder = new StringBuilder();
        for (Block block : group.blocks()) {
            if (builder.length() > 0) {
                builder.append(' ');
            }
            builder.append(block.text().text());
        }
        return builder.toString();
    }

    private static Rect unionGroups(List<Group> groups) {
        float x1 = Float.MAX_VALUE;
        float y1 = Float.MAX_VALUE;
        float x2 = -Float.MAX_VALUE;
        float y2 = -Float.MAX_VALUE;
        for (Group group : groups) {
            x1 = Math.min(x1, group.bbox().x1());
            y1 = Math.min(y1, group.bbox().y1());
            x2 = Math.max(x2, group.bbox().x2());
            y2 = Math.max(y2, group.bbox().y2());
        }
        return new Rect(x1, y1, x2, y2);
    }

    private record Block(TextBlock text, Rect bbox) {
    }

    private record Group(List<Block> blocks, Rect bbox) {
    }

    private record Split(int index, float gap) {
    }

    private record KMeansResult(int[] assignment, double sse) {
    }

    private static final class Line {
        private final List<Group> groups = new ArrayList<>();

        private void add(Group group) {
            groups.add(group);
        }

        private Rect bbox() {
            return unionGroups(groups);
        }
    }

    private static final class Column {
        private final List<Line> lines = new ArrayList<>();

        private void add(Line line) {
            lines.add(line);
        }

        private Rect bbox() {
            List<Group> groups = new ArrayList<>();
            for (Line line : lines) {
                groups.addAll(line.groups);
            }
            return unionGroups(groups);
        }
    }

    private static final class Row {
        private final double centerY;
        private final float tolerance;
        private final List<Group> groups = new ArrayList<>();

        private Row(double centerY, float tolerance) {
            this.centerY = centerY;
            this.tolerance = tolerance;
        }

        private void add(Group group) {
            groups.add(group);
        }

        private Rect bbox() {
            return unionGroups(groups);
        }
    }
}
