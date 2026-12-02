package com.wgh.visionkit.pdfbox;

import com.wgh.visionkit.api.Rect;
import com.wgh.visionkit.layout.LayoutAnalyzer;
import com.wgh.visionkit.layout.LayoutConfig;
import com.wgh.visionkit.layout.LayoutInput;
import com.wgh.visionkit.layout.LayoutResult;
import com.wgh.visionkit.layout.TextBlock;
import com.wgh.visionkit.spi.VisionBackends;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;

import java.io.IOException;
import java.util.List;

/** Self checks for the optional PDFBox adapter. */
public final class PdfBoxSelfTest {
    private static int checks;

    private PdfBoxSelfTest() {
    }

    public static void main(String[] args) throws IOException {
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage(PDRectangle.LETTER);
            document.addPage(page);
            writeLines(document, page, "Hello VisionKit", "Second line");

            PdfBoxTextBlockReader reader = new PdfBoxTextBlockReader(72f);
            LayoutInput input = reader.readPage(document, 0);
            check(input.pageSize().width() == 612 && input.pageSize().height() == 792,
                    "letter page size");
            check(!input.textBlocks().isEmpty(), "text blocks extracted");
            String all = input.textBlocks().stream().map(TextBlock::text)
                    .reduce("", (a, b) -> a + " " + b);
            check(all.contains("Hello VisionKit"), "text content");
            for (TextBlock block : input.textBlocks()) {
                check(block.bbox().x1() >= 0 && block.bbox().y1() >= 0
                                && block.bbox().x2() <= input.pageSize().width()
                                && block.bbox().y2() <= input.pageSize().height(),
                        "block inside page " + block.bbox());
            }
            LayoutResult layout = new LayoutAnalyzer().analyze(input,
                    new LayoutConfig(1f, 8f,
                            com.wgh.visionkit.layout.ReadingOrderMode.XY_CUT, true, 100));
            check(layout.pages().size() == 1, "layout from pdf");
            check(!layout.pages().get(0).regions().isEmpty(), "pdf layout regions");

            document.addPage(new PDPage(PDRectangle.LETTER));
            List<LayoutInput> pages = reader.readAll(document);
            check(pages.size() == 2, "read all pages");
            check(pages.get(1).textBlocks().isEmpty(), "empty page has no text");

            check(new PdfBoxBackend().isAvailable(), "pdfbox backend available");
            check(VisionBackends.registry().find("pdfbox").isPresent(),
                    "pdfbox discovered by ServiceLoader");
        }
        System.out.println("PDFBOX SELF-CHECKS PASSED (" + checks + " assertions)");
    }

    private static void writeLines(PDDocument document, PDPage page, String first, String second)
            throws IOException {
        try (PDPageContentStream stream = new PDPageContentStream(document, page)) {
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            stream.beginText();
            stream.setFont(font, 12);
            stream.newLineAtOffset(72, 700);
            stream.showText(first);
            stream.endText();
            stream.beginText();
            stream.setFont(font, 12);
            stream.newLineAtOffset(72, 680);
            stream.showText(second);
            stream.endText();
        }
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
