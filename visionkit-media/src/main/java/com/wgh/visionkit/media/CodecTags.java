package com.wgh.visionkit.media;

import java.util.Map;

/**
 * FourCC knowledge for the pure-Java video path.
 *
 * <p>The tables below were verified against the JCodec 0.2.5 jars on the build
 * machine (see {@code MediaSelfTest}); they are not guesses. JCodec's
 * {@code JCodecUtil.createVideoDecoder} only constructs decoders for H.264,
 * MPEG-2, VP8, JPEG/MJPEG and ProRes. Any other sample entry is rejected by
 * {@link #unsupportedReason(String)} before decoding starts.</p>
 */
final class CodecTags {
    private static final Map<String, String> FRIENDLY = Map.ofEntries(
            Map.entry("avc1", "H.264/AVC"),
            Map.entry("avc3", "H.264/AVC (avc3)"),
            Map.entry("h264", "H.264/AVC"),
            Map.entry("mjpg", "Motion JPEG"),
            Map.entry("mjpa", "Motion JPEG"),
            Map.entry("jpeg", "Motion JPEG"),
            Map.entry("mp4v", "MPEG-4 Part 2"),
            Map.entry("hvc1", "H.265/HEVC"),
            Map.entry("hev1", "H.265/HEVC"),
            Map.entry("vp08", "VP8"),
            Map.entry("vp09", "VP9"),
            Map.entry("av01", "AV1"),
            Map.entry("ap4h", "Apple ProRes 4444"),
            Map.entry("apcn", "Apple ProRes 422"),
            Map.entry("mpg2", "MPEG-2"),
            Map.entry("mpeg", "MPEG-2"));

    private static final Map<String, String> SUPPORTED = Map.ofEntries(
            Map.entry("avc1", "H264"),
            Map.entry("avc3", "H264"),
            Map.entry("h264", "H264"),
            Map.entry("mjpg", "JPEG"),
            Map.entry("mjpa", "JPEG"),
            Map.entry("jpeg", "JPEG"),
            Map.entry("mpg2", "MPEG2"),
            Map.entry("mpeg", "MPEG2"),
            Map.entry("ap4h", "PRORES"),
            Map.entry("apcn", "PRORES"));

    private CodecTags() {
    }

    /** Friendly codec name for a sample-entry FourCC, or the FourCC itself. */
    static String friendly(String fourcc) {
        if (fourcc == null || fourcc.isBlank()) {
            return "unknown";
        }
        return FRIENDLY.getOrDefault(fourcc.toLowerCase(), fourcc);
    }

    /** JCodec {@code Codec} name for a FourCC, or {@code null} when unsupported. */
    static String jcodecCodec(String fourcc) {
        if (fourcc == null) {
            return null;
        }
        return SUPPORTED.get(fourcc.toLowerCase());
    }

    /**
     * Reason text when the pure-Java backend cannot decode this sample entry;
     * {@code null} when it can.
     */
    static String unsupportedReason(String fourcc) {
        if (jcodecCodec(fourcc) != null) {
            return null;
        }
        return "unsupported video codec '" + fourcc + "' (" + friendly(fourcc)
                + "): the pure-Java JCodec backend provides H.264, MPEG-2, VP8, "
                + "Motion JPEG and ProRes decoders only";
    }
}
