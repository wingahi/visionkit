package com.wgh.visionkit.media;

import com.wgh.visionkit.api.ErrorCode;
import com.wgh.visionkit.api.FrameMeta;
import com.wgh.visionkit.api.ImageFrame;
import com.wgh.visionkit.api.PixelFormat;
import com.wgh.visionkit.api.VisionException;

import org.jcodec.api.FrameGrab;
import org.jcodec.common.DemuxerTrackMeta;
import org.jcodec.common.Format;
import org.jcodec.common.JCodecUtil;
import org.jcodec.common.SeekableDemuxerTrack;
import org.jcodec.common.io.NIOUtils;
import org.jcodec.common.io.SeekableByteChannel;
import org.jcodec.common.model.ColorSpace;
import org.jcodec.common.model.Picture;
import org.jcodec.common.model.Size;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/**
 * Streaming video source backed by the pure-Java JCodec decoder.
 *
 * <p>Frames are decoded lazily: each {@link #next()} pulls one frame, optionally
 * skipping {@code sampleRate - 1} frames, and converts the luma plane to a
 * {@code GRAY8} {@link ImageFrame}. Only the current frame and one reusable
 * buffer are held, so memory does not grow with video length. The frame buffer
 * is reused between calls, exactly as the {@link com.wgh.visionkit.api.FrameSequence}
 * contract allows.</p>
 *
 * <p>Codec/container coverage is measured, not assumed: see
 * {@link MediaCapabilities#describeTable()}. Unsupported sample entries fail
 * with {@link ErrorCode#UNSUPPORTED_FORMAT} and name the codec; a mid-stream
 * decode failure reports the source frame index and codec in the exception
 * context.</p>
 */
public final class VideoFrameSequence implements com.wgh.visionkit.api.FrameSequence {
    private final SeekableByteChannel channel;
    private final FrameGrab grab;
    private Path temporaryFile;
    private final VideoSourceConfig config;
    private final String container;
    private final String codec;
    /** Display size as reported by the container; H.264 pads to macroblock size. */
    private final int reportedWidth;
    private final int reportedHeight;
    private final double fps;
    private final long totalFrames;
    private final long timeBaseNanos;
    private int width;
    private int height;
    private byte[] gray;

    private ImageFrame current;
    private long decodedFrames;
    private long emittedFrames;
    private boolean endOfStream;
    private boolean cancelled;

    private VideoFrameSequence(SeekableByteChannel channel, FrameGrab grab, Path temporaryFile,
                               VideoSourceConfig config, String container, String codec,
                               int width, int height, double fps, long totalFrames) {
        this.channel = channel;
        this.grab = grab;
        this.temporaryFile = temporaryFile;
        this.config = config;
        this.container = container;
        this.codec = codec;
        this.reportedWidth = width;
        this.reportedHeight = height;
        this.width = 0;
        this.height = 0;
        this.fps = fps;
        this.totalFrames = totalFrames;
        this.timeBaseNanos = fps > 0 ? Math.round(1_000_000_000.0 / fps) : 0L;
    }

    public static VideoFrameSequence open(Path file, VideoSourceConfig config) {
        if (file == null) {
            throw new VisionException(ErrorCode.INVALID_INPUT, "video file is null");
        }
        if (config == null) {
            config = VideoSourceConfig.defaults();
        }
        if (!Files.isReadable(file)) {
            throw new VisionException(ErrorCode.INVALID_INPUT, "video file is not readable",
                    Map.of("file", file.toString()), false, null);
        }
        Format format;
        try {
            format = JCodecUtil.detectFormat(file.toFile());
        } catch (IOException e) {
            throw new VisionException(ErrorCode.INVALID_IMAGE, "cannot read container header",
                    Map.of("file", file.toString()), false, e);
        }
        String container = containerName(format);
        if (format == null) {
            container = containerFromExtension(file);
        }
        String fourcc = null;
        if (format == Format.MOV) {
            try {
                fourcc = Mp4BoxScanner.sampleEntryFourcc(file);
            } catch (IOException e) {
                throw new VisionException(ErrorCode.INVALID_IMAGE, "cannot parse MP4 sample entry",
                        Map.of("file", file.toString()), false, e);
            }
            if (fourcc != null) {
                String reason = CodecTags.unsupportedReason(fourcc);
                if (reason != null) {
                    throw new VisionException(ErrorCode.UNSUPPORTED_FORMAT, reason,
                            Map.of("container", container, "codec", fourcc,
                                    "codecName", CodecTags.friendly(fourcc), "frameIndex", 0L),
                            false, null);
                }
            }
        }
        if (format == null || format == Format.RAW || format == Format.IMG) {
            throw new VisionException(ErrorCode.UNSUPPORTED_FORMAT,
                    "unsupported container: " + container,
                    Map.of("container", container, "file", file.toString()), false, null);
        }
        if (format != Format.MOV) {
            throw new VisionException(ErrorCode.UNSUPPORTED_FORMAT,
                    "container " + container + " is not supported by the pure-Java backend "
                            + "(JCodec " + format + " has no demuxer/decoder path in 0.2.5)",
                    Map.of("container", container, "format", String.valueOf(format),
                            "file", file.toString()), false, null);
        }
        SeekableByteChannel channel = null;
        try {
            channel = NIOUtils.readableChannel(file.toFile());
            FrameGrab grab = FrameGrab.createFrameGrab(channel);
            SeekableDemuxerTrack track = grab.getVideoTrack();
            DemuxerTrackMeta meta = track.getMeta();
            String codec = meta.getCodec() == null ? "unknown" : meta.getCodec().name();
            if (meta.getCodec() == null || !isDecodableCodec(meta.getCodec().name())) {
                NIOUtils.closeQuietly(channel);
                throw new VisionException(ErrorCode.UNSUPPORTED_FORMAT,
                        "unsupported video codec '" + codec + "' in container " + container,
                        Map.of("container", container, "codec", codec,
                                "sampleEntry", fourcc == null ? "unknown" : fourcc), false, null);
            }
            Size dim = grab.getMediaInfo() == null ? null : grab.getMediaInfo().getDim();
            if (dim == null || dim.getWidth() <= 0 || dim.getHeight() <= 0) {
                NIOUtils.closeQuietly(channel);
                throw new VisionException(ErrorCode.INVALID_IMAGE,
                        "video track has no usable dimensions",
                        Map.of("container", container, "codec", codec), false, null);
            }
            long total = meta.getTotalFrames();
            double duration = meta.getTotalDuration();
            double fps = total > 0 && duration > 0 ? total / duration : 25.0;
            return new VideoFrameSequence(channel, grab, null, config, container, codec,
                    dim.getWidth(), dim.getHeight(), fps, total > 0 ? total : -1);
        } catch (VisionException e) {
            throw e;
        } catch (Throwable t) {
            NIOUtils.closeQuietly(channel);
            String reason = fourcc == null ? null : CodecTags.unsupportedReason(fourcc);
            if (reason != null) {
                throw new VisionException(ErrorCode.UNSUPPORTED_FORMAT, reason,
                        Map.of("container", container, "codec", fourcc,
                                "codecName", CodecTags.friendly(fourcc)), false, t);
            }
            throw new VisionException(ErrorCode.UNSUPPORTED_FORMAT,
                    "cannot open video (" + container + "): " + t.getMessage(),
                    Map.of("container", container, "file", file.toString()), false, t);
        }
    }

    VideoFrameSequence withTemporaryFile(Path file) {
        this.temporaryFile = file;
        return this;
    }

    /** Probes metadata without decoding the whole stream. */
    public static MediaInfo probe(Path file) {
        VideoFrameSequence sequence = null;
        try {
            sequence = open(file, new VideoSourceConfig(Integer.MAX_VALUE, 1, null));
            // Decode the first frame so the reported size is the display size, not
            // the macroblock-padded size stored in the container header.
            if (sequence.next()) {
                sequence.emittedFrames--;
            }
            return new MediaInfo(MediaType.VIDEO, sequence.container, sequence.codec,
                    sequence.width, sequence.height, sequence.fps, sequence.totalFrames,
                    sequence.timeBaseNanos == 0 ? 0
                            : (sequence.totalFrames > 0
                            ? sequence.totalFrames * sequence.timeBaseNanos / 1_000_000L
                            : 0L),
                    true, "pure-Java JCodec");
        } catch (VisionException e) {
            return new MediaInfo(MediaType.VIDEO,
                    String.valueOf(e.context().getOrDefault("container", "unknown")),
                    String.valueOf(e.context().getOrDefault("codec", "unknown")),
                    0, 0, 0, -1, 0, false, e.getMessage());
        } finally {
            if (sequence != null) {
                sequence.close();
            }
        }
    }

    @Override
    public boolean next() {
        if (endOfStream || cancelled) {
            return false;
        }
        if (emittedFrames >= config.maxFrames()) {
            endOfStream = true;
            return false;
        }
        if (config.cancelled().getAsBoolean()) {
            cancelled = true;
            return false;
        }
        try {
            for (int skip = emittedFrames == 0 ? 0 : config.sampleRate() - 1; skip > 0; skip--) {
                if (grab.getNativeFrame() == null) {
                    endOfStream = true;
                    return false;
                }
                decodedFrames++;
            }
            Picture picture = grab.getNativeFrame();
            if (picture == null) {
                endOfStream = true;
                return false;
            }
            long sourceIndex = decodedFrames;
            decodedFrames++;
            current = toFrame(picture, sourceIndex, sourceIndex * timeBaseNanos);
            emittedFrames++;
            return true;
        } catch (VisionException e) {
            throw e;
        } catch (Throwable t) {
            throw new VisionException(ErrorCode.INVALID_IMAGE,
                    "video decode failed at source frame " + decodedFrames
                            + " (codec=" + codec + ", container=" + container + ")",
                    Map.of("frameIndex", decodedFrames, "codec", codec,
                            "container", container), false, t);
        }
    }

    private ImageFrame toFrame(Picture picture, long frameId, long timestampNanos) {
        if (picture.isHiBD()) {
            throw new VisionException(ErrorCode.UNSUPPORTED_FORMAT,
                    "10-bit video is not supported by the pure-Java gray conversion",
                    Map.of("frameIndex", frameId, "codec", codec, "container", container),
                    false, null);
        }
        int w = picture.getCroppedWidth();
        int h = picture.getCroppedHeight();
        if (width == 0) {
            width = w;
            height = h;
            gray = new byte[w * h];
        } else if (w != width || h != height) {
            throw new VisionException(ErrorCode.INVALID_IMAGE,
                    "decoded frame size changed", Map.of("expectedWidth", width,
                            "expectedHeight", height, "actualWidth", w, "actualHeight", h,
                            "frameIndex", frameId), false, null);
        }
        int startX = picture.getStartX();
        int startY = picture.getStartY();
        ColorSpace color = picture.getColor();
        byte[][] data = picture.getData();
        int planeWidth = picture.getPlaneWidth(0);
        if (color == ColorSpace.RGB || color == ColorSpace.BGR) {
            int rPlane = color == ColorSpace.RGB ? 0 : 2;
            int bPlane = color == ColorSpace.RGB ? 2 : 0;
            int gPlane = 1;
            for (int y = 0; y < h; y++) {
                int row = y * w;
                int source = (startY + y) * planeWidth + startX;
                for (int x = 0; x < w; x++) {
                    int r = data[rPlane][source + x] & 0xFF;
                    int g = data[gPlane][source + x] & 0xFF;
                    int b = data[bPlane][source + x] & 0xFF;
                    gray[row + x] = (byte) Math.round(0.299 * r + 0.587 * g + 0.114 * b);
                }
            }
        } else {
            byte[] luma = data[0];
            for (int y = 0; y < h; y++) {
                int source = (startY + y) * planeWidth + startX;
                System.arraycopy(luma, source, gray, y * w, w);
            }
        }
        return ImageFrame.wrap(width, height, width, PixelFormat.GRAY8,
                ByteBuffer.wrap(gray), frameId, timestampNanos);
    }

    @Override
    public ImageFrame current() {
        if (current == null) {
            throw new VisionException(ErrorCode.STATE_NOT_INITIALIZED,
                    "next() has not produced a frame yet");
        }
        return current;
    }

    @Override
    public FrameMeta meta() {
        return new FrameMeta(fps, totalFrames, timeBaseNanos);
    }

    @Override
    public void close() {
        NIOUtils.closeQuietly(channel);
        if (temporaryFile != null) {
            try {
                Files.deleteIfExists(temporaryFile);
            } catch (IOException ignored) {
                // Best effort: the caller may inspect the temp directory.
            }
        }
    }

    public boolean cancelled() {
        return cancelled;
    }

    public boolean exhausted() {
        return endOfStream;
    }

    public String container() {
        return container;
    }

    public String codec() {
        return codec;
    }

    public int width() {
        return width == 0 ? reportedWidth : width;
    }

    public int height() {
        return height == 0 ? reportedHeight : height;
    }

    public long decodedFrames() {
        return decodedFrames;
    }

    public long emittedFrames() {
        return emittedFrames;
    }

    private static boolean isDecodableCodec(String codec) {
        return switch (codec) {
            case "H264", "MPEG2", "VP8", "JPEG", "PRORES" -> true;
            default -> false;
        };
    }

    private static String containerFromExtension(Path file) {
        String name = file.getFileName().toString().toLowerCase(java.util.Locale.ROOT);
        int dot = name.lastIndexOf('.');
        if (dot < 0) {
            return "unknown";
        }
        return switch (name.substring(dot + 1)) {
            case "mp4", "m4v", "mov" -> "mp4/mov";
            case "mkv", "webm" -> "mkv";
            case "avi" -> "avi";
            case "ts", "m2ts" -> "mpeg-ts";
            case "mpg", "mpeg" -> "mpeg-ps";
            default -> "unknown";
        };
    }

    private static String containerName(Format format) {
        if (format == Format.MOV) {
            return "mp4/mov";
        }
        if (format == Format.MKV) {
            return "mkv";
        }
        if (format == Format.AVI) {
            return "avi";
        }
        if (format == Format.MPEG_PS) {
            return "mpeg-ps";
        }
        if (format == Format.MPEG_TS) {
            return "mpeg-ts";
        }
        if (format == Format.FLV) {
            return "flv";
        }
        if (format == Format.IVF) {
            return "ivf";
        }
        if (format == Format.MJPEG) {
            return "mjpeg";
        }
        if (format == Format.Y4M) {
            return "y4m";
        }
        return "unknown";
    }
}
