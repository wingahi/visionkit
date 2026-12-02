package com.wgh.visionkit.task;

/**
 * Outcome of a scene-level call.
 *
 * <ul>
 *   <li>{@code OK} — every input the scene needs was present and the run completed.</li>
 *   <li>{@code PARTIAL} — the run completed with derived defaults, a missing optional
 *       input, a frame budget or cancellation; read {@code warnings} and {@code limitations}.</li>
 *   <li>{@code EMPTY} — the input decoded to zero frames.</li>
 *   <li>{@code UNSUPPORTED} — the input type cannot be used by this scene (for example a
 *       still image for a tracking scene, or a video for still-frame surface inspection).</li>
 * </ul>
 */
public enum SceneStatus {
    OK,
    PARTIAL,
    EMPTY,
    UNSUPPORTED
}
