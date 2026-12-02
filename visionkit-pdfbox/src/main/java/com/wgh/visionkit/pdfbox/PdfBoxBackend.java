package com.wgh.visionkit.pdfbox;

import com.wgh.visionkit.api.BackendInfo;
import com.wgh.visionkit.spi.VisionBackend;

import org.apache.pdfbox.pdmodel.PDDocument;

/**
 * Optional PDFBox adapter backend. It has no effect on foreground or RPCA
 * algorithms; it marks the module as present for registry auditing.
 */
public final class PdfBoxBackend implements VisionBackend {

    @Override
    public String name() {
        return "pdfbox";
    }

    @Override
    public boolean isAvailable() {
        try {
            Class.forName("org.apache.pdfbox.pdmodel.PDDocument");
            Class.forName("org.apache.pdfbox.text.PDFTextStripper");
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    @Override
    public BackendInfo info() {
        Package pkg = PDDocument.class.getPackage();
        String version = pkg == null ? null : pkg.getImplementationVersion();
        return new BackendInfo("pdfbox", version == null ? "unknown" : version, false);
    }
}
