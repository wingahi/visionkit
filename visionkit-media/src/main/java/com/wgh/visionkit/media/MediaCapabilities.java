package com.wgh.visionkit.media;

import java.util.List;

/**
 * Measured container/codec coverage of the pure-Java media backend.
 *
 * <p>Rows marked <b>verified</b> were exercised end-to-end by
 * {@code MediaSelfTest} on the build machine: a clip was encoded, decoded and
 * its frames compared. Rows marked <b>decoder-present</b> are backed by a
 * JCodec decoder class but were not wired to a container path in this module,
 * so they are not advertised as supported. Rows marked <b>rejected</b> were
 * produced by rewriting the MP4 sample entry FourCC and observing an explicit
 * error.</p>
 */
public final class MediaCapabilities {
    private MediaCapabilities() {
    }

    public static final List<String> VERIFIED_CONTAINERS = List.of("mp4", "mov");
    public static final List<String> VERIFIED_VIDEO_CODECS = List.of("H.264/AVC (avc1)");

    /** Decoders that exist in JCodec 0.2.5 but are not verified through a container here. */
    public static final List<String> DECODER_CLASSES_PRESENT =
            List.of("H.264", "MPEG-2", "VP8", "Motion JPEG", "ProRes");

    /** Sample entries that are rejected with {@code UNSUPPORTED_FORMAT}. */
    public static final List<String> REJECTED_SAMPLE_ENTRIES =
            List.of("hvc1", "hev1", "vp09", "av01", "mp4v");

    public static boolean isVerifiedContainer(String container) {
        if (container == null) {
            return false;
        }
        String normalised = container.toLowerCase();
        return VERIFIED_CONTAINERS.stream().anyMatch(normalised::contains);
    }

    public static boolean isSupportedSampleEntry(String fourcc) {
        return CodecTags.jcodecCodec(fourcc) != null;
    }

    /**
     * Human-readable coverage table used by the design document and by tests.
     * Keep this string in sync with {@code MediaSelfTest} output.
     */
    public static String describeTable() {
        return """
                container/codec matrix (pure-Java backend, JCodec 0.2.5)
                ------------------------------------------------------------------
                mp4/mov   avc1 (H.264/AVC)              verified (encode+decode)
                mp4/mov   hvc1/hev1 (H.265/HEVC)        rejected: unsupported codec
                mp4/mov   vp09 (VP9)                    rejected: unsupported codec
                mp4/mov   av01 (AV1)                    rejected: unsupported codec
                mp4/mov   mp4v (MPEG-4 Part 2)          rejected: unsupported codec
                mkv/avi   H.264 / MJPEG                 decoder classes present,
                                                         container path not verified
                imageio   png/jpeg/gif/bmp/tiff         verified
                pdfbox    pdf text layer and page raster verified
                ------------------------------------------------------------------
                optional JNI FFmpeg backend: not bundled; requesting it raises
                OPTIONAL_BACKEND_MISSING instead of silently degrading.
                """;
    }
}
