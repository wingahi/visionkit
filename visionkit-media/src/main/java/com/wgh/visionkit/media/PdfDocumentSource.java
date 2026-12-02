package com.wgh.visionkit.media;

import com.wgh.visionkit.api.ImageFrame;
import com.wgh.visionkit.api.InvalidInputException;
import com.wgh.visionkit.api.PageSize;
import com.wgh.visionkit.awt.AwtImageFrames;
import com.wgh.visionkit.layout.LayoutInput;
import com.wgh.visionkit.pdfbox.PdfBoxTextBlockReader;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * PDF input: text-layer layout plus optional page rasterisation, reusing the
 * existing {@code visionkit-pdfbox} adapter.
 *
 * <p>PDFBox is an implementation dependency of this optional module; the core
 * never sees it. Page coordinates are converted to a top-left pixel convention
 * by {@link PdfBoxTextBlockReader}.</p>
 */
public final class PdfDocumentSource implements AutoCloseable {
    private final PDDocument document;
    private final Path temporaryFile;
    private final float layoutDpi;
    private final PDFRenderer renderer;

    private PdfDocumentSource(PDDocument document, Path temporaryFile, float layoutDpi) {
        this.document = document;
        this.temporaryFile = temporaryFile;
        this.layoutDpi = layoutDpi;
        this.renderer = new PDFRenderer(document);
    }

    public static PdfDocumentSource open(Path file) {
        return open(file, 96f);
    }

    public static PdfDocumentSource open(Path file, float layoutDpi) {
        if (file == null) {
            throw new InvalidInputException("pdf file is null");
        }
        if (layoutDpi <= 0f || Float.isNaN(layoutDpi)) {
            throw new InvalidInputException("layoutDpi must be positive");
        }
        try {
            return new PdfDocumentSource(Loader.loadPDF(file.toFile()), null, layoutDpi);
        } catch (IOException e) {
            throw new com.wgh.visionkit.api.VisionException(
                    com.wgh.visionkit.api.ErrorCode.INVALID_IMAGE,
                    "cannot open PDF: " + e.getMessage(),
                    java.util.Map.of("file", file.toString()), false, e);
        }
    }

    /** Spills the stream to a temporary file so PDFBox can seek; the file is deleted on close. */
    public static PdfDocumentSource open(InputStream stream, String name) {
        if (stream == null) {
            throw new InvalidInputException("pdf stream is null");
        }
        Path temp = null;
        try {
            temp = Files.createTempFile("visionkit-pdf-", ".pdf");
            Files.copy(stream, temp, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            PDDocument document = Loader.loadPDF(temp.toFile());
            return new PdfDocumentSource(document, temp, 96f);
        } catch (IOException e) {
            deleteQuietly(temp);
            throw new com.wgh.visionkit.api.VisionException(
                    com.wgh.visionkit.api.ErrorCode.INVALID_IMAGE,
                    "cannot open PDF stream " + name + ": " + e.getMessage(),
                    java.util.Map.of("name", name == null ? "stream" : name), false, e);
        }
    }

    public int pageCount() {
        return document.getNumberOfPages();
    }

    public PageSize pageSize(int pageIndex) {
        checkPage(pageIndex);
        PDPage page = document.getPage(pageIndex);
        PDRectangle box = page.getMediaBox();
        float scale = layoutDpi / 72f;
        return new PageSize(Math.max(1, Math.round(box.getWidth() * scale)),
                Math.max(1, Math.round(box.getHeight() * scale)));
    }

    public LayoutInput layoutInput(int pageIndex) {
        checkPage(pageIndex);
        try {
            return new PdfBoxTextBlockReader(layoutDpi).readPage(document, pageIndex);
        } catch (IOException e) {
            throw new com.wgh.visionkit.api.VisionException(
                    com.wgh.visionkit.api.ErrorCode.INVALID_IMAGE,
                    "cannot read PDF text layer on page " + pageIndex,
                    java.util.Map.of("page", pageIndex), false, e);
        }
    }

    public List<LayoutInput> allLayoutInputs() {
        List<LayoutInput> pages = new ArrayList<>(pageCount());
        for (int i = 0; i < pageCount(); i++) {
            pages.add(layoutInput(i));
        }
        return pages;
    }

    public ImageFrame renderPage(int pageIndex, float dpi) {
        checkPage(pageIndex);
        if (dpi <= 0f || Float.isNaN(dpi)) {
            throw new InvalidInputException("dpi must be positive");
        }
        try {
            BufferedImage image = renderer.renderImageWithDPI(pageIndex, dpi, ImageType.RGB);
            return AwtImageFrames.toImageFrame(image, pageIndex, 0L);
        } catch (IOException e) {
            throw new com.wgh.visionkit.api.VisionException(
                    com.wgh.visionkit.api.ErrorCode.INVALID_IMAGE,
                    "cannot rasterise PDF page " + pageIndex + " at " + dpi + " dpi",
                    java.util.Map.of("page", pageIndex, "dpi", dpi), false, e);
        }
    }

    private void checkPage(int pageIndex) {
        if (pageIndex < 0 || pageIndex >= pageCount()) {
            throw new InvalidInputException("page index out of range: " + pageIndex);
        }
    }

    @Override
    public void close() {
        try {
            document.close();
        } catch (IOException ignored) {
            // Closing a parsed document should not fail the caller.
        }
        deleteQuietly(temporaryFile);
    }

    private static void deleteQuietly(Path path) {
        if (path != null) {
            try {
                Files.deleteIfExists(path);
            } catch (IOException ignored) {
                // Best effort.
            }
        }
    }
}
