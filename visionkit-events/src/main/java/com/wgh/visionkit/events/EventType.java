package com.wgh.visionkit.events;

/**
 * Event categories understood by the event layer.
 *
 * <p>Each constant documents the structured facts it needs and the conditions
 * under which it is known to be unreliable. The decision logic lives in the
 * built-in rules in {@code com.wgh.visionkit.events.rules}; the text here is the
 * contract shown to callers and in the design document.</p>
 */
public enum EventType {
    INTRUSION("region entry by a confirmed track",
            "tracks + intrusion zone",
            "camera motion, loose zone geometry and detector jitter all generate false entries"),
    LOITERING("a track stays inside a small radius longer than the configured dwell time",
            "tracks + dwell radius/time",
            "a stationary crowd member or a lost track that jitters in place can look like loitering"),
    CROWD_GATHERING("track count or foreground density in a region exceeds the configured baseline",
            "tracks and/or foreground blobs + region",
            "heavy occlusion under-counts people; a large foreground object inflates density"),
    WRONG_WAY("track motion direction opposes the configured allowed direction",
            "tracks + allowed motion axis",
            "a track crossing the axis briefly or a camera pan inverts the apparent direction"),
    DIRECTION_CHANGE("the track velocity angle changes abruptly within a short window",
            "tracks + velocity history",
            "detector box jitter on small objects produces large angle noise"),
    RUNNING("track speed stays above the running threshold for several frames",
            "tracks + calibrated pixel speed",
            "camera zoom or perspective change alters pixel speed without real running"),
    SUDDEN_STOP("a fast track drops to near-zero speed within a few frames",
            "tracks + speed history",
            "a detector miss or an occlusion start is indistinguishable from a real stop"),
    FALL_CANDIDATE("bbox aspect flips from upright to wide and the centre drops quickly",
            "tracks + bbox geometry",
            "sitting, bending and lying objects also flip the aspect ratio; this is a candidate, not a classifier"),
    OBJECT_THROWN("a small track accelerates sharply along an upward/inconsistent direction",
            "tracks + bbox size + speed history",
            "hand gestures and detector box jumps mimic a throw; unverified without a trajectory model"),
    ABANDONED_OBJECT("a static foreground blob persists without any owning track nearby",
            "foreground blobs + tracks",
            "a stationary person, a parked object or background-model absorption all break this assumption"),
    OBJECT_REMOVED("a previously static foreground blob disappears for several frames",
            "foreground blobs",
            "background learning, lighting change and camera motion remove blobs without a real removal"),
    REGION_OCCUPIED("foreground coverage in a region exceeds the occupancy threshold",
            "foreground mask + region",
            "shadows and illumination changes raise coverage"),
    REGION_VACANT("foreground coverage in a region stays below the vacancy threshold",
            "foreground mask + region",
            "a stationary object that the background model absorbed makes an occupied region look vacant"),
    TARGET_LOST("the tracker emitted a LOST event for a confirmed track",
            "track events",
            "a real exit and a temporary miss both produce LOST"),
    TARGET_REAPPEARED("the tracker re-identified a previously lost track",
            "track events",
            "identity may be re-assigned after a long occlusion"),
    TRACK_INTERRUPTED("a lost track was never re-identified before the stream ended",
            "track events",
            "end-of-stream truncation and permanent exits are indistinguishable"),
    OCCLUSION("two track boxes overlap beyond the occlusion IoU threshold",
            "tracks",
            "two people standing close together look like an occlusion; boxes are not segmentation masks"),
    CAMERA_SHAKE("global flow direction variance is high while the median per-point displacement is non-trivial",
            "optical flow",
            "independent object motion contaminates global flow when the scene is busy"),
    CAMERA_OBSCURED("foreground coverage approaches the whole frame for several frames",
            "foreground mask",
            "a large object passing close to the lens triggers the same signature"),
    CAMERA_SHIFT("global flow shows a sustained translation larger than the shift threshold",
            "optical flow",
            "a large moving object can bias the mean flow"),
    SCENE_CHANGE("foreground coverage changes abruptly between consecutive frames",
            "foreground mask / scene-change score",
            "a light switch or a fast object entering the frame mimics a cut"),
    NO_DETECTION("no tracks and almost no foreground for a long stretch",
            "tracks + foreground mask",
            "an empty scene is normal; this is an informational signal, not an alarm"),
    SPEED_ANOMALY("a track's speed exceeds its own recent mean by the configured z-score",
            "tracks + speed history",
            "the first frames have no history and are skipped; perspective distorts speed"),
    FOLLOWING("two tracks keep a small distance and correlated velocity for several frames",
            "tracks",
            "crowded scenes create accidental correlated pairs"),
    ENTRY("a track centre crosses a configured line into the entry side",
            "tracks + entry/exit line",
            "tracks that jitter across the line produce repeated crossings unless hysteresis is configured"),
    EXIT("a track centre crosses a configured line into the exit side",
            "tracks + entry/exit line",
            "same as ENTRY"),
    PEAK_COUNT("summary event reporting the maximum concurrent track count and line-crossing totals",
            "tracks + entry/exit lines",
            "peak count is only as accurate as the tracker; occluded targets are missed"),
    SURFACE_DEFECT("RPCA sparse-component defect ratio exceeds the configured threshold",
            "RPCA defect score/mask",
            "textured or low-contrast surfaces produce sparse noise; thresholds are material-specific");

    private final String criteria;
    private final String requiredInputs;
    private final String unreliableWhen;

    EventType(String criteria, String requiredInputs, String unreliableWhen) {
        this.criteria = criteria;
        this.requiredInputs = requiredInputs;
        this.unreliableWhen = unreliableWhen;
    }

    public String criteria() {
        return criteria;
    }

    public String requiredInputs() {
        return requiredInputs;
    }

    public String unreliableWhen() {
        return unreliableWhen;
    }
}
