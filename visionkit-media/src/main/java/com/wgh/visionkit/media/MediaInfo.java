package com.wgh.visionkit.media;

/**
 * Probed description of a media input.
 *
 * @param type          detected media kind
 * @param container     container name as reported by the decoder (e.g. {@code mp4}, {@code mov})
 * @param videoCodec    video codec name (e.g. {@code H264}); {@code "none"} for still images
 * @param width         decoded frame width, or image width
 * @param height        decoded frame height, or image height
 * @param fps           frame rate; {@code 0} when unknown (still images)
 * @param totalFrames   total frame count, {@code -1} when unknown
 * @param durationMillis duration in milliseconds, {@code 0} when unknown
 * @param decodable     whether the current pure-Java backend can decode the stream
 * @param detail        human-readable explanation, especially when not decodable
 */
public record MediaInfo(MediaType type, String container, String videoCodec,
                        int width, int height, double fps, long totalFrames,
                        long durationMillis, boolean decodable, String detail) {

    public static MediaInfo image(int width, int height) {
        return new MediaInfo(MediaType.IMAGE, "imageio", "none", width, height,
                0.0, 1, 0, true, "ImageIO still image");
    }

    public static MediaInfo unknown(String detail) {
        return new MediaInfo(MediaType.UNKNOWN, "unknown", "none", 0, 0,
                0.0, -1, 0, false, detail);
    }
}
