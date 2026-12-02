package com.wgh.visionkit.image;

import com.wgh.visionkit.api.InvalidInputException;
import com.wgh.visionkit.api.Mask;

/**
 * Binary morphology with a square structuring element.
 *
 * <p>Erosion and dilation with a square kernel are separable, so both are
 * implemented as a horizontal pass followed by a vertical pass over raw byte
 * arrays. Opening and closing chain the two passes without materialising an
 * intermediate {@link Mask}, which keeps the per-call allocation at three byte
 * arrays regardless of the number of passes. Pixels outside the mask are
 * treated as background ({@code false}), matching {@link Mask#get(int, int)}.</p>
 */
public final class Morphology {
    private Morphology() {
    }

    public static Mask erode(Mask src, int radius) {
        return filter(src, radius, true);
    }

    public static Mask dilate(Mask src, int radius) {
        return filter(src, radius, false);
    }

    public static Mask open(Mask src, int radius) {
        return chain(src, radius, true);
    }

    public static Mask close(Mask src, int radius) {
        return chain(src, radius, false);
    }

    private static Mask filter(Mask src, int radius, boolean erode) {
        validate(src, radius);
        if (radius == 0) {
            return src.copy();
        }
        int width = src.width();
        int height = src.height();
        byte[] data = src.toByteArray();
        byte[] output = pass(data, width, height, radius, erode);
        return new Mask(width, height, output);
    }

    private static Mask chain(Mask src, int radius, boolean erodeFirst) {
        validate(src, radius);
        if (radius == 0) {
            return src.copy();
        }
        int width = src.width();
        int height = src.height();
        byte[] data = pass(src.toByteArray(), width, height, radius, erodeFirst);
        data = pass(data, width, height, radius, !erodeFirst);
        return new Mask(width, height, data);
    }

    private static void validate(Mask src, int radius) {
        if (src == null) {
            throw new InvalidInputException("mask is null");
        }
        if (radius < 0) {
            throw new InvalidInputException("radius must be >= 0");
        }
    }

    private static byte[] pass(byte[] input, int width, int height, int radius, boolean erode) {
        byte[] horizontal = new byte[width * height];
        byte[] output = new byte[width * height];
        for (int y = 0; y < height; y++) {
            int row = y * width;
            for (int x = 0; x < width; x++) {
                boolean value = erode;
                int from = Math.max(0, x - radius);
                int to = Math.min(width - 1, x + radius);
                for (int k = from; k <= to; k++) {
                    boolean pixel = input[row + k] != 0;
                    if (erode && !pixel) {
                        value = false;
                        break;
                    }
                    if (!erode && pixel) {
                        value = true;
                        break;
                    }
                }
                horizontal[row + x] = (byte) (value ? 1 : 0);
            }
        }
        for (int y = 0; y < height; y++) {
            int from = Math.max(0, y - radius);
            int to = Math.min(height - 1, y + radius);
            int row = y * width;
            for (int x = 0; x < width; x++) {
                boolean value = erode;
                for (int k = from; k <= to; k++) {
                    boolean pixel = horizontal[k * width + x] != 0;
                    if (erode && !pixel) {
                        value = false;
                        break;
                    }
                    if (!erode && pixel) {
                        value = true;
                        break;
                    }
                }
                output[row + x] = (byte) (value ? 1 : 0);
            }
        }
        return output;
    }
}
