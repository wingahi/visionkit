package com.wgh.visionkit.task;

import java.util.List;
import java.util.Map;

/**
 * Appearance-based candidate grouping within one input.
 *
 * <p><b>This is not identity.</b> Groups are connected components of a
 * similarity graph over colour/texture/size descriptors. Two views of the same
 * object under strong illumination or viewpoint change can fall into different
 * groups, and two different objects with similar colours can be merged.</p>
 *
 * @param kind        {@code image-reid} or {@code video-reid}
 * @param groups      candidate groups; singleton groups have {@code pairCount == 0}
 * @param objects     extracted object summaries
 * @param paramsUsed  descriptor weights, thresholds and derived parameters
 * @param warnings    non-fatal issues such as no extracted objects
 * @param diagnostics runtime diagnostics
 */
public record ReIdResult(String kind, List<Group> groups, List<ObjectSummary> objects,
                         Map<String, Object> paramsUsed, List<AnalysisWarning> warnings,
                         AnalysisDiagnostics diagnostics) {
    public static final String CAVEAT =
            "candidate appearance groups, not identity; colour histogram + texture + size only; "
                    + "illumination, viewpoint, rotation and occlusion degrade similarity; "
                    + "no detector means objects come from saliency blobs";

    public ReIdResult {
        groups = groups == null ? List.of() : List.copyOf(groups);
        objects = objects == null ? List.of() : List.copyOf(objects);
        warnings = warnings == null ? List.of() : List.copyOf(warnings);
    }

    /** One candidate group. {@code meanSimilarity} is the mean pairwise descriptor score. */
    public record Group(int groupId, List<Integer> objectIds, double meanSimilarity,
                        double minSimilarity, int pairCount) {
        public Group {
            objectIds = objectIds == null ? List.of() : List.copyOf(objectIds);
        }
    }
}
