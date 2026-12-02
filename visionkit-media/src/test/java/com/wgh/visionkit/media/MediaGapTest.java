package com.wgh.visionkit.media;

import com.wgh.visionkit.api.ErrorCode;
import com.wgh.visionkit.api.VisionException;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Real-container check for MKV and AVI: both are recognised as video, and both
 * must be rejected explicitly because JCodec 0.2.5 only wires MP4/MOV into
 * FrameGrab. The AVI is a complete uncompressed-RGB RIFF file, not just a magic
 * header, so the rejection is about the missing decoder path rather than a
 * malformed input.
 */
public final class MediaGapTest {
    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("visionkit-media-gap");
        try {
            Path avi = dir.resolve("sample.avi");
            Files.write(avi, aviFile(32, 24, 2));
            Path mkv = dir.resolve("sample.mkv");
            Files.write(mkv, mkvHeader());

            MediaType aviType = MediaInputs.detectType(avi);
            MediaType mkvType = MediaInputs.detectType(mkv);
            VisionException aviError = openError(avi);
            VisionException mkvError = openError(mkv);
            System.out.println("MEDIA containers: avi detect=" + aviType + " open="
                    + aviError.code() + " container=" + aviError.context().get("container")
                    + " | mkv detect=" + mkvType + " open=" + mkvError.code()
                    + " container=" + mkvError.context().get("container"));
            check(aviType == MediaType.VIDEO, "AVI detected as video");
            check(mkvType == MediaType.VIDEO, "MKV detected as video");
            check(aviError.code() == ErrorCode.UNSUPPORTED_FORMAT, "AVI rejected explicitly");
            check(mkvError.code() == ErrorCode.UNSUPPORTED_FORMAT, "MKV rejected explicitly");
        } finally {
            delete(dir);
        }
    }

    private static VisionException openError(Path file) {
        try (VideoFrameSequence sequence = MediaInputs.openVideo(file,
                VideoSourceConfig.defaults())) {
            throw new AssertionError("expected rejection for " + file);
        } catch (VisionException e) {
            return e;
        }
    }

    private static byte[] aviFile(int width, int height, int frames) {
        int frameSize = width * height * 3;
        byte[] frame = new byte[frameSize];
        ByteArrayOutputStream chunks = new ByteArrayOutputStream();
        ByteArrayOutputStream index = new ByteArrayOutputStream();
        int offset = 4;
        for (int i = 0; i < frames; i++) {
            writeFourcc(chunks, "00db");
            writeLe32(chunks, frameSize);
            chunks.writeBytes(frame);
            writeFourcc(index, "00db");
            writeLe32(index, 0x10);
            writeLe32(index, offset);
            writeLe32(index, frameSize);
            offset += 8 + frameSize;
        }
        byte[] moviBody = chunks.toByteArray();
        byte[] idx = index.toByteArray();

        ByteArrayOutputStream hdrlBody = new ByteArrayOutputStream();
        hdrlBody.writeBytes(list("avih", avih(width, height, frames, frameSize)));
        ByteArrayOutputStream strh = new ByteArrayOutputStream();
        writeFourcc(strh, "vids");
        writeFourcc(strh, "DIB ");
        writeLe32(strh, 0);
        writeLe16(strh, 0);
        writeLe16(strh, 0);
        writeLe32(strh, 0);
        writeLe32(strh, 1);
        writeLe32(strh, 10);
        writeLe32(strh, 0);
        writeLe32(strh, frames);
        writeLe32(strh, frameSize);
        writeLe32(strh, 0);
        writeLe32(strh, frameSize);
        writeLe16(strh, 0);
        writeLe16(strh, 0);
        writeLe16(strh, width);
        writeLe16(strh, height);
        ByteArrayOutputStream strf = new ByteArrayOutputStream();
        writeLe32(strf, 40);
        writeLe32(strf, width);
        writeLe32(strf, height);
        writeLe16(strf, 1);
        writeLe16(strf, 24);
        writeLe32(strf, 0);
        writeLe32(strf, frameSize);
        writeLe32(strf, 0);
        writeLe32(strf, 0);
        writeLe32(strf, 0);
        writeLe32(strf, 0);
        ByteArrayOutputStream strlBody = new ByteArrayOutputStream();
        strlBody.writeBytes(list("strh", strh.toByteArray()));
        strlBody.writeBytes(list("strf", strf.toByteArray()));
        ByteArrayOutputStream strl = new ByteArrayOutputStream();
        writeFourcc(strl, "LIST");
        writeLe32(strl, strlBody.size() + 4);
        writeFourcc(strl, "strl");
        strl.writeBytes(strlBody.toByteArray());
        hdrlBody.writeBytes(strl.toByteArray());

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeFourcc(out, "RIFF");
        int riffSize = 4 + (8 + 4 + hdrlBody.size()) + (8 + 4 + moviBody.length)
                + (8 + idx.length);
        writeLe32(out, riffSize);
        writeFourcc(out, "AVI ");
        writeFourcc(out, "LIST");
        writeLe32(out, hdrlBody.size() + 4);
        writeFourcc(out, "hdrl");
        out.writeBytes(hdrlBody.toByteArray());
        writeFourcc(out, "LIST");
        writeLe32(out, moviBody.length + 4);
        writeFourcc(out, "movi");
        out.writeBytes(moviBody);
        writeFourcc(out, "idx1");
        writeLe32(out, idx.length);
        out.writeBytes(idx);
        return out.toByteArray();
    }

    private static byte[] avih(int width, int height, int frames, int frameSize) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeLe32(out, 100_000);
        writeLe32(out, frameSize * 10);
        writeLe32(out, 0);
        writeLe32(out, 0x10);
        writeLe32(out, frames);
        writeLe32(out, 0);
        writeLe32(out, 1);
        writeLe32(out, frameSize);
        writeLe32(out, width);
        writeLe32(out, height);
        for (int i = 0; i < 4; i++) {
            writeLe32(out, 0);
        }
        return out.toByteArray();
    }

    private static byte[] list(String type, byte[] body) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeFourcc(out, type);
        writeLe32(out, body.length);
        out.writeBytes(body);
        return out.toByteArray();
    }

    private static byte[] mkvHeader() {
        byte[] header = new byte[512];
        header[0] = 0x1A;
        header[1] = 0x45;
        header[2] = (byte) 0xDF;
        header[3] = (byte) 0xA3;
        return header;
    }

    private static void writeFourcc(ByteArrayOutputStream out, String value) {
        out.writeBytes(value.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
    }

    private static void writeLe16(ByteArrayOutputStream out, int value) {
        out.write(value & 0xFF);
        out.write((value >>> 8) & 0xFF);
    }

    private static void writeLe32(ByteArrayOutputStream out, int value) {
        out.write(value & 0xFF);
        out.write((value >>> 8) & 0xFF);
        out.write((value >>> 16) & 0xFF);
        out.write((value >>> 24) & 0xFF);
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static void delete(Path dir) throws Exception {
        try (var stream = Files.walk(dir)) {
            stream.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (Exception ignored) {
                    // best effort
                }
            });
        }
    }
}
