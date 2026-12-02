package com.wgh.visionkit.media;

import com.wgh.visionkit.api.ErrorCode;
import com.wgh.visionkit.api.ImageFrame;
import com.wgh.visionkit.api.InvalidInputException;
import com.wgh.visionkit.api.VisionException;
import com.wgh.visionkit.awt.AwtImageFrames;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Entry points of the optional media layer: still images through ImageIO, PDF
 * pages through {@code visionkit-pdfbox}, and video through the pure-Java
 * JCodec decoder.
 *
 * <p>The core module never depends on this class. Every method either succeeds
 * with a real decoded artefact or raises a {@link VisionException} with a
 * specific {@link ErrorCode}; unsupported formats are never silently degraded.</p>
 */
public final class MediaInputs {
    private MediaInputs() {
    }

    // ------------------------------------------------------------------ type

    public static MediaType detectType(Path file) {
        if (file == null) {
            throw new InvalidInputException("file is null");
        }
        byte[] header = new byte[16];
        int read = 0;
        try (InputStream in = Files.newInputStream(file)) {
            read = in.readNBytes(header, 0, header.length);
        } catch (IOException e) {
            throw new VisionException(ErrorCode.INVALID_INPUT, "cannot read file header",
                    Map.of("file", file.toString()), false, e);
        }
        MediaType type = detectType(header, read);
        if (type != MediaType.UNKNOWN) {
            return type;
        }
        return byExtension(file.getFileName().toString());
    }

    public static MediaType detectType(byte[] header, int length) {
        if (header == null || length <= 0) {
            return MediaType.UNKNOWN;
        }
        String ascii = new String(header, 0, Math.min(length, header.length),
                java.nio.charset.StandardCharsets.ISO_8859_1);
        if (ascii.startsWith("%PDF-")) {
            return MediaType.PDF;
        }
        if (ascii.startsWith("\u0089PNG") || ascii.startsWith("\u00FF\u00D8\u00FF")
                || ascii.startsWith("GIF87a") || ascii.startsWith("GIF89a")
                || ascii.startsWith("BM") || ascii.startsWith("II*\u0000")
                || ascii.startsWith("MM\u0000*")
                || (ascii.startsWith("RIFF") && ascii.length() >= 12
                && ascii.substring(8, 12).equals("WEBP"))) {
            return MediaType.IMAGE;
        }
        if (length >= 8 && (ascii.substring(4, 8).equals("ftyp")
                || ascii.substring(4, 8).equals("moov") || ascii.substring(4, 8).equals("mdat"))) {
            return MediaType.VIDEO;
        }
        if (ascii.startsWith("RIFF") && ascii.length() >= 12 && ascii.substring(8, 12).equals("AVI ")) {
            return MediaType.VIDEO;
        }
        if (length >= 4 && (header[0] & 0xFF) == 0x1A && (header[1] & 0xFF) == 0x45
                && (header[2] & 0xFF) == 0xDF && (header[3] & 0xFF) == 0xA3) {
            return MediaType.VIDEO;
        }
        return MediaType.UNKNOWN;
    }

    private static MediaType byExtension(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".pdf")) {
            return MediaType.PDF;
        }
        if (lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg")
                || lower.endsWith(".gif") || lower.endsWith(".bmp") || lower.endsWith(".tif")
                || lower.endsWith(".tiff") || lower.endsWith(".webp")) {
            return MediaType.IMAGE;
        }
        if (lower.endsWith(".mp4") || lower.endsWith(".mov") || lower.endsWith(".m4v")
                || lower.endsWith(".mkv") || lower.endsWith(".avi") || lower.endsWith(".webm")) {
            return MediaType.VIDEO;
        }
        if (lower.endsWith(".txt") || lower.endsWith(".md")) {
            return MediaType.TEXT;
        }
        return MediaType.UNKNOWN;
    }

    // ----------------------------------------------------------------- image

    public static ImageFrame readImage(Path file) {
        if (file == null) {
            throw new InvalidInputException("image file is null");
        }
        BufferedImage image;
        try {
            image = ImageIO.read(file.toFile());
        } catch (IOException e) {
            throw new VisionException(ErrorCode.INVALID_IMAGE, "cannot read image",
                    Map.of("file", file.toString()), false, e);
        }
        return toFrame(image, file.toString(), 0L);
    }

    public static ImageFrame readImage(InputStream stream, String name) {
        if (stream == null) {
            throw new InvalidInputException("image stream is null");
        }
        try {
            return toFrame(ImageIO.read(stream), name, 0L);
        } catch (IOException e) {
            throw new VisionException(ErrorCode.INVALID_IMAGE, "cannot read image stream",
                    Map.of("name", name == null ? "stream" : name), false, e);
        }
    }

    /** Reads every frame/page of a multi-image file (animated GIF, multi-page TIFF). */
    public static List<ImageFrame> readImageSequence(Path file) {
        if (file == null) {
            throw new InvalidInputException("image file is null");
        }
        List<ImageFrame> frames = new ArrayList<>();
        try (ImageInputStream input = ImageIO.createImageInputStream(file.toFile())) {
            if (input == null) {
                throw new VisionException(ErrorCode.UNSUPPORTED_FORMAT,
                        "no ImageIO reader for " + file,
                        Map.of("file", file.toString()), false, null);
            }
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                throw new VisionException(ErrorCode.UNSUPPORTED_FORMAT,
                        "no ImageIO reader for " + file,
                        Map.of("file", file.toString()), false, null);
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(input, false, false);
                int count = reader.getNumImages(true);
                for (int i = 0; i < count; i++) {
                    frames.add(AwtImageFrames.toImageFrame(reader.read(i), i, 0L));
                }
            } finally {
                reader.dispose();
            }
        } catch (IOException e) {
            throw new VisionException(ErrorCode.INVALID_IMAGE, "cannot read image sequence",
                    Map.of("file", file.toString()), false, e);
        }
        return frames;
    }

    private static ImageFrame toFrame(BufferedImage image, String name, long frameId) {
        if (image == null) {
            throw new VisionException(ErrorCode.UNSUPPORTED_FORMAT,
                    "ImageIO returned no image for " + name,
                    Map.of("name", name == null ? "stream" : name), false, null);
        }
        return AwtImageFrames.toImageFrame(image, frameId, 0L);
    }

    // ------------------------------------------------------------------- pdf

    public static PdfDocumentSource openPdf(Path file) {
        return PdfDocumentSource.open(file);
    }

    public static PdfDocumentSource openPdf(InputStream stream, String name) {
        return PdfDocumentSource.open(stream, name);
    }

    // ----------------------------------------------------------------- video

    public static VideoFrameSequence openVideo(Path file, VideoSourceConfig config) {
        return VideoFrameSequence.open(file, config);
    }

    public static VideoFrameSequence openVideo(InputStream stream, String name,
                                               VideoSourceConfig config) {
        if (stream == null) {
            throw new InvalidInputException("video stream is null");
        }
        Path temp = null;
        try {
            temp = Files.createTempFile("visionkit-video-", ".bin");
            Files.copy(stream, temp, StandardCopyOption.REPLACE_EXISTING);
            return VideoFrameSequence.open(temp, config).withTemporaryFile(temp);
        } catch (VisionException e) {
            deleteQuietly(temp);
            throw e;
        } catch (IOException e) {
            deleteQuietly(temp);
            throw new VisionException(ErrorCode.INVALID_INPUT, "cannot buffer video stream",
                    Map.of("name", name == null ? "stream" : name), false, e);
        }
    }

    public static MediaInfo probe(Path file) {
        MediaType type = detectType(file);
        return switch (type) {
            case IMAGE -> {
                ImageFrame frame = readImage(file);
                yield MediaInfo.image(frame.width(), frame.height());
            }
            case PDF -> {
                try (PdfDocumentSource pdf = openPdf(file)) {
                    var size = pdf.pageSize(0);
                    yield new MediaInfo(MediaType.PDF, "pdf", "none", size.width(), size.height(),
                            0, pdf.pageCount(), 0, true, "PDF text layer + raster");
                }
            }
            case VIDEO -> VideoFrameSequence.probe(file);
            default -> MediaInfo.unknown("unsupported or unknown media type for " + file);
        };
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
