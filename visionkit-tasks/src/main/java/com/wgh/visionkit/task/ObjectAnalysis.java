package com.wgh.visionkit.task;

import com.wgh.visionkit.api.ImageFrame;
import com.wgh.visionkit.api.Rect;
import com.wgh.visionkit.segmentation.Blob;
import com.wgh.visionkit.segmentation.SegmentationResult;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Object extraction, appearance clustering and pairwise matching. */
final class ObjectAnalysis {
    static final double DEFAULT_CLUSTER_THRESHOLD = 0.72;
    static final double DEFAULT_MATCH_THRESHOLD = 0.60;
    private static final int MAX_OBJECTS = 128;
    private static final double MOVED_AREA_CHANGE = 0.35;

    private ObjectAnalysis() {
    }

    static List<Appearance.Features> fromImage(ImageFrame frame, ParamDeriver.Params params,
                                               List<AnalysisWarning> warnings, String source) {
        SegmentationResult segmentation = ImagePipeline.saliency(frame, params, warnings);
        List<Blob> blobs = new ArrayList<>(segmentation.blobs());
        blobs.sort(Comparator.comparingInt(Blob::area).reversed());
        List<Appearance.Features> features = new ArrayList<>();
        double frameArea = (double) frame.width() * frame.height();
        for (Blob blob : blobs) {
            if (features.size() >= MAX_OBJECTS) {
                warnings.add(AnalysisWarning.of("OBJECTS_TRUNCATED",
                        "more than " + MAX_OBJECTS + " blobs; only the largest were kept"));
                break;
            }
            if (blob.area() > frameArea * 0.4) {
                continue;
            }
            features.add(Appearance.extract(frame, blob.bbox(), source, frame.frameId()));
        }
        if (features.isEmpty()) {
            warnings.add(AnalysisWarning.of("NO_OBJECTS",
                    "no saliency blobs above the area threshold; re-identification has no input"));
        }
        return features;
    }

    static ReIdResult group(String kind, List<Appearance.Features> features, List<Integer> ids,
                            double threshold, Map<String, Object> baseParams,
                            List<AnalysisWarning> warnings, AnalysisDiagnostics diagnostics) {
        int n = features.size();
        double[][] similarity = new double[n][n];
        for (int i = 0; i < n; i++) {
            similarity[i][i] = 1.0;
            for (int j = i + 1; j < n; j++) {
                double value = Appearance.overall(features.get(i), features.get(j));
                similarity[i][j] = value;
                similarity[j][i] = value;
            }
        }
        int[] parent = new int[n];
        for (int i = 0; i < n; i++) {
            parent[i] = i;
        }
        for (int i = 0; i < n; i++) {
            for (int j = i + 1; j < n; j++) {
                if (similarity[i][j] >= threshold) {
                    union(parent, i, j);
                }
            }
        }
        Map<Integer, List<Integer>> members = new LinkedHashMap<>();
        for (int i = 0; i < n; i++) {
            members.computeIfAbsent(find(parent, i), ignored -> new ArrayList<>()).add(i);
        }
        List<ReIdResult.Group> groups = new ArrayList<>();
        List<List<Integer>> ordered = new ArrayList<>(members.values());
        ordered.sort((a, b) -> a.size() == b.size()
                ? Integer.compare(a.get(0), b.get(0))
                : Integer.compare(b.size(), a.size()));
        int groupId = 1;
        for (List<Integer> member : ordered) {
            double sum = 0.0;
            double min = 1.0;
            int pairs = 0;
            for (int i = 0; i < member.size(); i++) {
                for (int j = i + 1; j < member.size(); j++) {
                    double value = similarity[member.get(i)][member.get(j)];
                    sum += value;
                    min = Math.min(min, value);
                    pairs++;
                }
            }
            List<Integer> objectIds = new ArrayList<>();
            for (int index : member) {
                objectIds.add(ids.get(index));
            }
            groups.add(new ReIdResult.Group(groupId++, objectIds,
                    pairs == 0 ? 0.0 : sum / pairs, pairs == 0 ? 0.0 : min, pairs));
        }
        Map<String, Object> paramsUsed = new LinkedHashMap<>(baseParams);
        paramsUsed.put("clusterThreshold", threshold);
        paramsUsed.put("colorWeight", 0.55);
        paramsUsed.put("textureWeight", 0.25);
        paramsUsed.put("shapeWeight", 0.20);
        paramsUsed.put("objects", n);
        paramsUsed.put("groups", groups.size());
        return new ReIdResult(kind, groups, summaries(features, ids), paramsUsed, warnings,
                diagnostics);
    }

    static CompareResult compare(String mode, List<Appearance.Features> a,
                                 List<Appearance.Features> b, List<Integer> idsA,
                                 List<Integer> idsB, Map<String, Integer> countsA,
                                 Map<String, Integer> countsB, List<Rect> eventRegions,
                                 double threshold, Map<String, Object> baseParams,
                                 List<AnalysisWarning> warnings,
                                 AnalysisDiagnostics diagnostics) {
        record Candidate(int i, int j, double similarity) {
        }
        List<Candidate> candidates = new ArrayList<>();
        for (int i = 0; i < a.size(); i++) {
            for (int j = 0; j < b.size(); j++) {
                double value = Appearance.overall(a.get(i), b.get(j));
                if (value >= threshold) {
                    candidates.add(new Candidate(i, j, value));
                }
            }
        }
        candidates.sort((first, second) -> Double.compare(second.similarity, first.similarity));
        boolean[] usedA = new boolean[a.size()];
        boolean[] usedB = new boolean[b.size()];
        List<CompareResult.Pair> matched = new ArrayList<>();
        List<CompareResult.Pair> moved = new ArrayList<>();
        for (Candidate candidate : candidates) {
            if (usedA[candidate.i] || usedB[candidate.j]) {
                continue;
            }
            usedA[candidate.i] = true;
            usedB[candidate.j] = true;
            Appearance.Features first = a.get(candidate.i);
            Appearance.Features second = b.get(candidate.j);
            double shift = Math.hypot(first.bbox().center().x() - second.bbox().center().x(),
                    first.bbox().center().y() - second.bbox().center().y());
            double areaChange = Math.abs(first.areaRatio() - second.areaRatio())
                    / Math.max(1e-6, Math.max(first.areaRatio(), second.areaRatio()));
            double normalizer = Math.max(8.0, 0.25 * Math.max(first.bbox().width(),
                    first.bbox().height()));
            CompareResult.Pair pair = new CompareResult.Pair(idsA.get(candidate.i),
                    idsB.get(candidate.j), candidate.similarity,
                    Appearance.colorSimilarity(first, second),
                    Appearance.textureSimilarity(first, second),
                    Appearance.shapeSimilarity(first, second), (float) shift,
                    (float) areaChange, first.bbox(), second.bbox());
            if (shift > normalizer || areaChange > MOVED_AREA_CHANGE) {
                moved.add(pair);
            } else {
                matched.add(pair);
            }
        }
        List<ObjectSummary> summariesA = summaries(a, idsA);
        List<ObjectSummary> summariesB = summaries(b, idsB);
        List<ObjectSummary> onlyA = new ArrayList<>();
        for (int i = 0; i < summariesA.size(); i++) {
            if (!usedA[i]) {
                onlyA.add(summariesA.get(i));
            }
        }
        List<ObjectSummary> onlyB = new ArrayList<>();
        for (int j = 0; j < summariesB.size(); j++) {
            if (!usedB[j]) {
                onlyB.add(summariesB.get(j));
            }
        }
        Map<String, Integer> delta = new LinkedHashMap<>();
        for (String key : unionKeys(countsA, countsB)) {
            int difference = countsB.getOrDefault(key, 0) - countsA.getOrDefault(key, 0);
            if (difference != 0) {
                delta.put(key, difference);
            }
        }
        List<Rect> changeRegions = new ArrayList<>();
        for (Rect region : eventRegions) {
            addRegion(changeRegions, region);
        }
        for (CompareResult.Pair pair : moved) {
            addRegion(changeRegions, pair.regionB());
        }
        Map<String, Object> paramsUsed = new LinkedHashMap<>(baseParams);
        paramsUsed.put("matchThreshold", threshold);
        paramsUsed.put("matching", "greedy-one-to-one");
        paramsUsed.put("matched", matched.size());
        paramsUsed.put("movedOrDeformed", moved.size());
        paramsUsed.put("onlyA", onlyA.size());
        paramsUsed.put("onlyB", onlyB.size());
        paramsUsed.put("movedAreaChangeThreshold", MOVED_AREA_CHANGE);
        return new CompareResult(mode, matched, moved, onlyA, onlyB, countsA, countsB, delta,
                changeRegions, paramsUsed, warnings, diagnostics);
    }

    static List<ObjectSummary> summaries(List<Appearance.Features> features, List<Integer> ids) {
        List<ObjectSummary> summaries = new ArrayList<>(features.size());
        for (int i = 0; i < features.size(); i++) {
            Appearance.Features f = features.get(i);
            summaries.add(new ObjectSummary(ids.get(i), f.source(), f.frameId(), f.bbox(),
                    f.areaRatio(), f.aspect()));
        }
        return summaries;
    }

    static List<Integer> identityIds(int count) {
        List<Integer> ids = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            ids.add(i + 1);
        }
        return ids;
    }

    static Map<String, Integer> eventCounts(List<com.wgh.visionkit.events.Event> events) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (com.wgh.visionkit.events.Event event : events) {
            counts.merge(event.type().name(), 1, Integer::sum);
        }
        return counts;
    }

    static void addRegion(List<Rect> regions, Rect candidate) {
        if (candidate == null || candidate.width() <= 0 || candidate.height() <= 0) {
            return;
        }
        for (Rect existing : regions) {
            if (existing.iou(candidate) > 0.5f) {
                return;
            }
        }
        if (regions.size() < 32) {
            regions.add(candidate);
        }
    }

    private static List<String> unionKeys(Map<String, Integer> a, Map<String, Integer> b) {
        List<String> keys = new ArrayList<>();
        for (String key : a.keySet()) {
            keys.add(key);
        }
        for (String key : b.keySet()) {
            if (!keys.contains(key)) {
                keys.add(key);
            }
        }
        return keys;
    }

    private static int find(int[] parent, int value) {
        while (parent[value] != value) {
            parent[value] = parent[parent[value]];
            value = parent[value];
        }
        return value;
    }

    private static void union(int[] parent, int first, int second) {
        int a = find(parent, first);
        int b = find(parent, second);
        if (a != b) {
            parent[b] = a;
        }
    }

}
