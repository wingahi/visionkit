package com.wgh.visionkit.events;

import java.util.List;

/** Static catalogue of event types and built-in rules, used by docs and diagnostics. */
public final class EventCatalog {
    private EventCatalog() {
    }

    public record RuleInfo(String id, EventType type, String description) {
    }

    public static List<RuleInfo> builtinRules() {
        return List.of(
                new RuleInfo("intrusion", EventType.INTRUSION,
                        "confirmed track centre enters a configured zone"),
                new RuleInfo("loitering", EventType.LOITERING,
                        "track stays within dwellRadius for dwellFrames"),
                new RuleInfo("region-occupancy", EventType.REGION_OCCUPIED,
                        "foreground coverage in a region crosses occupancy/vacancy thresholds"),
                new RuleInfo("wrong-way", EventType.WRONG_WAY,
                        "mean motion angle differs from allowedDirectionDegrees by more than wrongWayAngleDegrees"),
                new RuleInfo("direction-change", EventType.DIRECTION_CHANGE,
                        "velocity angle changes by more than directionChangeDegrees in directionChangeFrames"),
                new RuleInfo("running", EventType.RUNNING,
                        "speed stays above runningSpeed for runningFrames"),
                new RuleInfo("sudden-stop", EventType.SUDDEN_STOP,
                        "speed above priorRunningSpeed then below stopSpeed for stopFrames"),
                new RuleInfo("speed-anomaly", EventType.SPEED_ANOMALY,
                        "speed exceeds the track's own mean by speedZScore"),
                new RuleInfo("fall-candidate", EventType.FALL_CANDIDATE,
                        "bbox aspect flips from upright to wide for fallFrames"),
                new RuleInfo("following", EventType.FOLLOWING,
                        "two tracks stay within followDistance with velocity cosine >= followCosine"),
                new RuleInfo("camera-shift", EventType.CAMERA_SHIFT,
                        "global flow magnitude >= cameraShiftPx for cameraFrames"),
                new RuleInfo("camera-shake", EventType.CAMERA_SHAKE,
                        "global flow direction variance >= cameraShakeAngleVariance"),
                new RuleInfo("camera-obscured", EventType.CAMERA_OBSCURED,
                        "foreground coverage >= obscuredCoverage for cameraFrames"),
                new RuleInfo("scene-change", EventType.SCENE_CHANGE,
                        "foreground coverage changes by >= sceneChangeDelta between frames"),
                new RuleInfo("crowd", EventType.CROWD_GATHERING,
                        "confirmed track count in a region >= crowdMinCount for crowdFrames"),
                new RuleInfo("abandoned-object", EventType.ABANDONED_OBJECT,
                        "static blob >= minObjectArea without an owning track within ownerDistance"),
                new RuleInfo("object-removed", EventType.OBJECT_REMOVED,
                        "watched static blob disappears for removalFrames"),
                new RuleInfo("thrown-object", EventType.OBJECT_THROWN,
                        "small track reaches 3x runningSpeed with upward velocity"),
                new RuleInfo("surface-defect", EventType.SURFACE_DEFECT,
                        "RPCA defect score >= defectScoreThreshold"),
                new RuleInfo("track-lifecycle", EventType.TARGET_LOST,
                        "tracker LOST/REIDENTIFIED events; interrupted at finish"),
                new RuleInfo("occlusion", EventType.OCCLUSION,
                        "two confirmed track boxes overlap by >= occlusionIoU"),
                new RuleInfo("no-detection", EventType.NO_DETECTION,
                        "no tracks and foreground coverage <= noDetectionCoverage for noDetectionFrames"),
                new RuleInfo("counting", EventType.ENTRY,
                        "track centre crosses a CrossLine; PEAK_COUNT summary at finish"));
    }

    /** Complete event list with criteria, required inputs and known failure modes. */
    public static String describe() {
        StringBuilder builder = new StringBuilder();
        builder.append("event type | criteria | required inputs | unreliable when\n");
        builder.append("-----------|----------|-----------------|----------------\n");
        for (EventType type : EventType.values()) {
            builder.append(type.name()).append(" | ").append(type.criteria())
                    .append(" | ").append(type.requiredInputs())
                    .append(" | ").append(type.unreliableWhen()).append('\n');
        }
        return builder.toString();
    }
}
