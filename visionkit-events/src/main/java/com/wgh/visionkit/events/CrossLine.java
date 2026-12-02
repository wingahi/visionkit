package com.wgh.visionkit.events;

import com.wgh.visionkit.api.InvalidInputException;
import com.wgh.visionkit.api.Point2D;

/**
 * Directed line for entry/exit counting. The positive side is the left side of
 * the vector {@code a -> b}; {@code entryIntoPositiveSide} decides which
 * crossing is an ENTRY.
 */
public record CrossLine(String id, Point2D a, Point2D b, boolean entryIntoPositiveSide) {
    public CrossLine {
        if (id == null || id.isBlank()) {
            throw new InvalidInputException("cross-line id is blank");
        }
        if (a == null || b == null) {
            throw new InvalidInputException("cross-line endpoints are null");
        }
        if (Math.hypot(b.x() - a.x(), b.y() - a.y()) < 1e-3) {
            throw new InvalidInputException("cross-line has zero length");
        }
    }

    /** Signed area of the point relative to the line; sign selects the side. */
    public double side(Point2D point) {
        return (b.x() - a.x()) * (point.y() - a.y()) - (b.y() - a.y()) * (point.x() - a.x());
    }
}
