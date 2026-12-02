package com.wgh.visionkit.media;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Set;

/**
 * Minimal ISO-BMFF box walker that reads the first visual sample entry FourCC
 * from {@code stsd}. Used to give a precise "unsupported codec" error before
 * JCodec fails with a generic "Not a video track".
 */
final class Mp4BoxScanner {
    private static final Set<String> CONTAINERS =
            Set.of("moov", "trak", "mdia", "minf", "stbl", "edts", "udta");

    private Mp4BoxScanner() {
    }

    static String sampleEntryFourcc(Path file) throws IOException {
        try (FileChannel channel = FileChannel.open(file, StandardOpenOption.READ)) {
            long size = channel.size();
            return scan(channel, 0, size, 0);
        }
    }

    private static String scan(FileChannel channel, long offset, long end, int depth)
            throws IOException {
        if (depth > 12) {
            return null;
        }
        long cursor = offset;
        while (cursor + 8 <= end) {
            ByteBuffer header = read(channel, cursor, 8);
            if (header == null) {
                return null;
            }
            long boxSize = header.getInt(0) & 0xFFFFFFFFL;
            String type = ascii(header, 4);
            int headerSize = 8;
            if (boxSize == 1) {
                ByteBuffer large = read(channel, cursor + 8, 8);
                if (large == null) {
                    return null;
                }
                boxSize = large.getLong(0);
                headerSize = 16;
            } else if (boxSize == 0) {
                boxSize = end - cursor;
            }
            if (boxSize < headerSize || cursor + boxSize > end) {
                return null;
            }
            long bodyStart = cursor + headerSize;
            long bodyEnd = cursor + boxSize;
            if ("stsd".equals(type)) {
                return firstSampleEntry(channel, bodyStart, bodyEnd);
            }
            if (CONTAINERS.contains(type)) {
                String found = scan(channel, bodyStart, bodyEnd, depth + 1);
                if (found != null) {
                    return found;
                }
            }
            cursor = bodyEnd;
        }
        return null;
    }

    private static String firstSampleEntry(FileChannel channel, long bodyStart, long bodyEnd)
            throws IOException {
        // FullBox: version(1) + flags(3) + entry_count(4), then sample entries.
        long cursor = bodyStart + 8;
        if (cursor + 8 > bodyEnd) {
            return null;
        }
        ByteBuffer header = read(channel, cursor, 8);
        if (header == null) {
            return null;
        }
        long entrySize = header.getInt(0) & 0xFFFFFFFFL;
        if (entrySize < 8) {
            return null;
        }
        return ascii(header, 4);
    }

    private static ByteBuffer read(FileChannel channel, long offset, int length) throws IOException {
        ByteBuffer buffer = ByteBuffer.allocate(length);
        int read = channel.read(buffer, offset);
        if (read < length) {
            return null;
        }
        return buffer;
    }

    private static String ascii(ByteBuffer buffer, int offset) {
        byte[] bytes = new byte[4];
        for (int i = 0; i < 4; i++) {
            bytes[i] = buffer.get(offset + i);
        }
        return new String(bytes, StandardCharsets.ISO_8859_1);
    }
}
