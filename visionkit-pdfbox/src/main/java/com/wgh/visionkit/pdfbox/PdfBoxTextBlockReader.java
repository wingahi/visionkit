package com.wgh.visionkit.pdfbox;

import com.wgh.visionkit.api.InvalidInputException;
import com.wgh.visionkit.api.PageSize;
import com.wgh.visionkit.api.Rect;
import com.wgh.visionkit.layout.LayoutInput;
import com.wgh.visionkit.layout.TextBlock;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.text.TextPosition;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Converts a PDF text layer into {@link LayoutInput} for
 * {@link com.wgh.visionkit.layout.LayoutAnalyzer}.
 *
 * <p>Coordinates are converted from PDF points to pixels with
 * {@code scale = dpi / 72}; the origin is flipped to the top-left convention
 * used by the core library. One line of text becomes one {@link TextBlock}.</p>
 *
 * <p>This adapter performs I/O and therefore exposes checked
 * {@link IOException}; the core API stays unchecked.</p>
 */
public final class PdfBoxTextBlockReader {
    private final float dpi;

    public PdfBoxTextBlockReader() {
        this(72f);
    }

    public PdfBoxTextBlockReader(float dpi) {
        if (Float.isNaN(dpi) || dpi <= 0f) {
            throw new InvalidInputException("dpi must be positive");
        }
        this.dpi = dpi;
    }

    public LayoutInput readPage(PDDocument document, int pageIndex) throws IOException {
        if (document == null) {
            throw new InvalidInputException("document is null");
        }
        if (pageIndex < 0 || pageIndex >= document.getNumberOfPages()) {
            throw new InvalidInputException("page index out of range: " + pageIndex);
        }
        PDPage page = document.getPage(pageIndex);
        PDRectangle mediaBox = page.getMediaBox();
        float scale = dpi / 72f;
        float pageWidth = mediaBox.getWidth() * scale;
        float pageHeight = mediaBox.getHeight() * scale;

        PositionAwareStripper stripper = new PositionAwareStripper();
        stripper.setStartPage(pageIndex + 1);
        stripper.setEndPage(pageIndex + 1);
        stripper.setSortByPosition(true);
        stripper.getText(document);

        List<TextBlock> blocks = new ArrayList<>();
        for (PositionAwareStripper.LineRecord line : stripper.lines()) {
            float minX = Float.MAX_VALUE;
            float minY = Float.MAX_VALUE;
            float maxX = -Float.MAX_VALUE;
            float maxY = -Float.MAX_VALUE;
            float fontSize = 0f;
            for (TextPosition position : line.positions()) {
                float x = position.getXDirAdj();
                float y = position.getYDirAdj();
                float width = position.getWidthDirAdj();
                float height = position.getHeightDir();
                minX = Math.min(minX, x);
                minY = Math.min(minY, y);
                maxX = Math.max(maxX, x + width);
                maxY = Math.max(maxY, y + height);
                fontSize = Math.max(fontSize, position.getFontSizeInPt());
            }
            if (maxX <= minX || maxY <= minY) {
                continue;
            }
            float x1 = clamp(minX * scale, 0f, pageWidth);
            float y1 = clamp(minY * scale, 0f, pageHeight);
            float x2 = clamp(maxX * scale, 0f, pageWidth);
            float y2 = clamp(maxY * scale, 0f, pageHeight);
            if (x2 <= x1 || y2 <= y1) {
                continue;
            }
            blocks.add(new TextBlock(line.text().trim(), new Rect(x1, y1, x2, y2),
                    fontSize * scale, 1f));
        }
        PageSize pageSize = new PageSize(Math.max(1, Math.round(pageWidth)),
                Math.max(1, Math.round(pageHeight)));
        return new LayoutInput(pageSize, blocks, List.of(), List.of());
    }

    public List<LayoutInput> readAll(PDDocument document) throws IOException {
        if (document == null) {
            throw new InvalidInputException("document is null");
        }
        List<LayoutInput> pages = new ArrayList<>(document.getNumberOfPages());
        for (int i = 0; i < document.getNumberOfPages(); i++) {
            pages.add(readPage(document, i));
        }
        return pages;
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}
