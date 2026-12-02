package com.wgh.visionkit.flow;

/** Per-point quality classification produced by {@link LucasKanadeFlow#estimateDetailed}. */
public enum FlowStatus {
    /** Well-conditioned structure tensor; displacement is reliable. */
    OK,
    /** Local window is flat: no gradient evidence at all. */
    LOW_TEXTURE,
    /** Motion is only observable along one direction (aperture problem). */
    APERTURE,
    /** Window crosses the image border; no flow is produced for this point. */
    BORDER,
    /** Forward/backward consistency failed: the point is likely occluded or uncovered. */
    OCCLUDED
}
