package com.wgh.visionkit.pdfbox;

import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Text stripper that retains the glyph positions of every emitted line.
 * Package-private: callers use {@link PdfBoxTextBlockReader}.
 */
final class PositionAwareStripper extends PDFTextStripper {
    private final List<LineRecord> lines = new ArrayList<>();

    PositionAwareStripper() throws IOException {
        super();
        setSortByPosition(true);
    }

    @Override
    protected void writeString(String text, List<TextPosition> positions) throws IOException {
        if (text == null || text.isBlank() || positions == null || positions.isEmpty()) {
            return;
        }
        lines.add(new LineRecord(text, new ArrayList<>(positions)));
    }

    List<LineRecord> lines() {
        return lines;
    }

    record LineRecord(String text, List<TextPosition> positions) {
    }
}
