package com.wgh.visionkit.events;

import com.wgh.visionkit.api.InvalidInputException;
import com.wgh.visionkit.api.Rect;

/** Named rectangular zone used by intrusion/occupancy/loitering rules. */
public record Zone(String id, Rect rect) {
    public Zone {
        if (id == null || id.isBlank()) {
            throw new InvalidInputException("zone id is blank");
        }
        if (rect == null) {
            throw new InvalidInputException("zone rect is null");
        }
    }
}
