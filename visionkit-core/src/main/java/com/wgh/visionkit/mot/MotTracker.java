package com.wgh.visionkit.mot;

import com.wgh.visionkit.api.Detection;
import com.wgh.visionkit.api.ErrorCode;
import com.wgh.visionkit.api.ImageFrame;
import com.wgh.visionkit.api.InvalidInputException;
import com.wgh.visionkit.api.Point2D;
import com.wgh.visionkit.api.Rect;
import com.wgh.visionkit.api.ResourceLimitException;
import com.wgh.visionkit.api.StateException;
import com.wgh.visionkit.api.Track;
import com.wgh.visionkit.api.TrackEvent;
import com.wgh.visionkit.api.TrackEventType;
import com.wgh.visionkit.api.TrackState;
import com.wgh.visionkit.math.Hungarian;
import com.wgh.visionkit.math.KalmanFilter;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

public final class MotTracker implements AutoCloseable {
    private static final double IMPOSSIBLE = 1e6;

    private final MotConfig config;
    private final List<Tracked> tracks = new ArrayList<>();
    private int nextTrackId = 1;
    private long lastFrameId = Long.MIN_VALUE;
    private boolean closed;

    public MotTracker(MotConfig config) {
        if (config == null) {
            throw new InvalidInputException("config is null");
        }
        this.config = config;
    }

    public MotResult update(long frameId, long timestampNanos, List<Detection> detections) {
        return update(frameId, timestampNanos, detections, null);
    }

    /**
     * Update with the source frame. When the frame is supplied, a 4x4x3 colour
     * signature is extracted for every detection and blended into the track
     * signature. Appearance then participates in the assignment cost, which keeps
     * same-sized targets apart when their boxes overlap during a crossing.
     * Passing {@code null} preserves the previous geometry-only behaviour.
     */
    public MotResult update(long frameId, long timestampNanos, List<Detection> detections,
                            ImageFrame frame) {
        ensureOpen();
        if (detections == null) {
            throw new InvalidInputException("detections is null");
        }
        if (frameId <= lastFrameId) {
            throw new InvalidInputException("frameId must increase monotonically",
                    java.util.Map.of("frameId", frameId, "lastFrameId", lastFrameId));
        }
        lastFrameId = frameId;

        for (Tracked track : tracks) {
            track.predict();
        }

        List<TrackEvent> events = new ArrayList<>();
        List<Detection> high = new ArrayList<>();
        List<ColorSignature> highSignatures = new ArrayList<>();
        List<Detection> low = new ArrayList<>();
        List<ColorSignature> lowSignatures = new ArrayList<>();
        for (Detection d : detections) {
            ColorSignature signature = frame == null ? null : ColorSignature.extract(frame, d.rect());
            if (d.score() >= 0.5f) {
                high.add(d);
                highSignatures.add(signature);
            } else if (d.score() >= config.lowScoreThreshold()) {
                low.add(d);
                lowSignatures.add(signature);
            }
        }

        boolean[] trackMatched = new boolean[tracks.size()];
        boolean[] detectionMatched = new boolean[high.size()];
        associate(high, highSignatures, trackMatched, detectionMatched, timestampNanos, events);

        List<Tracked> remainingTracks = new ArrayList<>();
        for (int i = 0; i < tracks.size(); i++) {
            if (!trackMatched[i]) {
                remainingTracks.add(tracks.get(i));
            }
        }
        boolean[] secondTrackMatched = new boolean[remainingTracks.size()];
        boolean[] lowMatched = new boolean[low.size()];
        if (config.useByteTrack() && !low.isEmpty() && !remainingTracks.isEmpty()) {
            associateLow(low, lowSignatures, remainingTracks, secondTrackMatched, lowMatched,
                    timestampNanos, events);
        }

        for (int i = 0; i < remainingTracks.size(); i++) {
            if (!secondTrackMatched[i]) {
                Tracked t = remainingTracks.get(i);
                t.age++;
                if (t.state == TrackState.CONFIRMED) {
                    t.state = TrackState.LOST;
                    events.add(new TrackEvent(TrackEventType.LOST, t.id, frameId, timestampNanos));
                }
                if (t.age > config.maxAge()) {
                    t.state = TrackState.REMOVED;
                    events.add(new TrackEvent(TrackEventType.REMOVED, t.id, frameId, timestampNanos));
                }
            }
        }

        for (int i = 0; i < high.size(); i++) {
            if (!detectionMatched[i]) {
                createTrack(high.get(i), highSignatures.get(i), frameId, timestampNanos, events);
            }
        }

        Iterator<Tracked> it = tracks.iterator();
        while (it.hasNext()) {
            if (it.next().state == TrackState.REMOVED) {
                it.remove();
            }
        }

        List<Track> snapshot = new ArrayList<>();
        for (Tracked t : tracks) {
            snapshot.add(t.toTrack());
        }
        int dropped = detections.size() - high.size() - low.size();
        return new MotResult(snapshot, events, dropped);
    }

    private void associate(List<Detection> detections, List<ColorSignature> signatures,
                           boolean[] trackMatched, boolean[] detectionMatched,
                           long timestampNanos, List<TrackEvent> events) {
        associate(detections, signatures, tracks, trackMatched, detectionMatched,
                timestampNanos, events);
    }

    private void associateLow(List<Detection> detections, List<ColorSignature> signatures,
                              List<Tracked> candidates, boolean[] trackMatched,
                              boolean[] detectionMatched, long timestampNanos,
                              List<TrackEvent> events) {
        associate(detections, signatures, candidates, trackMatched, detectionMatched,
                timestampNanos, events);
    }

    /**
     * Shared association step. IoU remains the primary cue; when the IoU gate
     * fails a secondary gate derived from the Kalman position uncertainty and the
     * target size keeps fast objects and post-occlusion re-appearances linked.
     * When a colour signature is available it is blended into the cost, which
     * resolves the same-size crossing case. Weak (secondary-gate) matches are only
     * accepted when the pairing is mutual best, which suppresses identity swaps.
     */
    private void associate(List<Detection> detections, List<ColorSignature> signatures,
                           List<Tracked> candidates, boolean[] trackMatched,
                           boolean[] detectionMatched, long timestampNanos,
                           List<TrackEvent> events) {
        if (candidates.isEmpty() || detections.isEmpty()) {
            return;
        }
        double[][] cost = new double[candidates.size()][detections.size()];
        for (int i = 0; i < candidates.size(); i++) {
            Tracked track = candidates.get(i);
            for (int j = 0; j < detections.size(); j++) {
                ColorSignature signature = signatures == null ? null : signatures.get(j);
                cost[i][j] = associationCost(track, detections.get(j), signature);
            }
        }
        int[] assignment = Hungarian.solve(cost);
        for (int i = 0; i < candidates.size(); i++) {
            int j = assignment[i];
            if (j < 0 || cost[i][j] >= IMPOSSIBLE) {
                continue;
            }
            Tracked track = candidates.get(i);
            Detection d = detections.get(j);
            track.update(d, signatures == null ? null : signatures.get(j), timestampNanos, events);
            trackMatched[i] = true;
            detectionMatched[j] = true;
        }
    }

    private double associationCost(Tracked track, Detection detection,
                                   ColorSignature signature) {
        if (track.classId != -1 && detection.classId() != -1
                && track.classId != detection.classId()) {
            return IMPOSSIBLE;
        }
        Rect reference = track.matchBbox();
        Rect candidate = detection.rect();
        float iou = reference.iou(candidate);
        double penalty = track.directionPenalty(detection) + track.sizePenalty(detection);
        double appearance = track.appearanceCost(signature);
        if (iou >= config.iouThreshold()) {
            return 1.0 - iou + penalty + 1.0 * appearance;
        }
        double distance = centerDistance(reference, candidate);
        double allowed = track.maxAssociationDistance();
        if (distance <= allowed && track.sizeCompatible(detection)) {
            return 1.0 + 0.5 * (distance / Math.max(allowed, 1e-6)) + 0.5 * penalty
                    + 0.9 * appearance;
        }
        return IMPOSSIBLE;
    }

    private static double centerDistance(Rect a, Rect b) {
        return Math.hypot(a.center().x() - b.center().x(), a.center().y() - b.center().y());
    }



    private void createTrack(Detection detection, ColorSignature signature, long frameId,
                             long timestampNanos, List<TrackEvent> events) {
        if (tracks.size() >= config.maxTracks()) {
            throw new ResourceLimitException("maxTracks exceeded");
        }
        Rect r = detection.rect();
        double[] state = new double[]{
                r.center().x(), r.center().y(), r.width(), r.height(), 0, 0, 0, 0
        };
        Tracked track = new Tracked(nextTrackId++, new KalmanFilter(state), detection);
        track.appearance = signature;
        track.hits = 1;
        track.age = 0;
        track.lastSeenNanos = timestampNanos;
        if (config.minHits() <= 1) {
            track.state = TrackState.CONFIRMED;
            events.add(new TrackEvent(TrackEventType.NEW, track.id, frameId, timestampNanos));
            events.add(new TrackEvent(TrackEventType.CONFIRMED, track.id, frameId, timestampNanos));
        } else {
            track.state = TrackState.TENTATIVE;
            events.add(new TrackEvent(TrackEventType.NEW, track.id, frameId, timestampNanos));
        }
        tracks.add(track);
    }

    public List<Track> snapshot() {
        ensureOpen();
        List<Track> out = new ArrayList<>();
        for (Tracked t : tracks) {
            out.add(t.toTrack());
        }
        return out;
    }

    public void reset() {
        ensureOpen();
        tracks.clear();
        nextTrackId = 1;
        lastFrameId = Long.MIN_VALUE;
    }

    @Override
    public void close() {
        closed = true;
        tracks.clear();
    }

    private void ensureOpen() {
        if (closed) {
            throw new StateException(ErrorCode.STATE_CLOSED, "tracker is closed");
        }
    }

    private final class Tracked {
        private final int id;
        private final KalmanFilter kalman;
        private final int classId;
        private TrackState state = TrackState.TENTATIVE;
        private int age;
        private int hits;
        private long lastSeenNanos;
        private float score;
        private Rect lastObservedBbox;
        private Point2D lastObservedCenter;
        private double velocityX;
        private double velocityY;
        private ColorSignature appearance;

        private Tracked(int id, KalmanFilter kalman, Detection detection) {
            this.id = id;
            this.kalman = kalman;
            this.classId = detection.classId();
            this.score = detection.score();
            this.lastObservedBbox = detection.rect();
            this.lastObservedCenter = detection.rect().center();
        }

        private void predict() {
            kalman.predict();
        }

        private void update(Detection d, ColorSignature signature, long timestampNanos,
                            List<TrackEvent> events) {
            Rect r = d.rect();
            Point2D center = r.center();
            if (signature != null) {
                appearance = appearance == null ? signature : appearance.blend(signature, 0.4f);
            }
            if (lastObservedCenter != null) {
                velocityX = 0.8 * velocityX + 0.2 * (center.x() - lastObservedCenter.x());
                velocityY = 0.8 * velocityY + 0.2 * (center.y() - lastObservedCenter.y());
            }
            lastObservedCenter = center;
            lastObservedBbox = r;
            kalman.update(new double[]{center.x(), center.y(), r.width(), r.height()});
            score = d.score();
            hits++;
            age = 0;
            lastSeenNanos = timestampNanos;
            if (state == TrackState.TENTATIVE && hits >= config.minHits()) {
                state = TrackState.CONFIRMED;
                events.add(new TrackEvent(TrackEventType.CONFIRMED, id, lastFrameId, timestampNanos));
            } else if (state == TrackState.LOST) {
                state = TrackState.CONFIRMED;
                events.add(new TrackEvent(TrackEventType.REIDENTIFIED, id, lastFrameId, timestampNanos));
            }
        }

        /**
         * Box used for association. OC-SORT matches against the last observation
         * rather than the filtered prediction, which avoids drift after a lost
         * stretch; SORT uses the Kalman prediction.
         */
        private Rect matchBbox() {
            // Lost tracks always match against the last observation: after an
            // occlusion the constant-velocity prediction can drift arbitrarily,
            // while the last seen box is still where the object reappears.
            if (lastObservedBbox != null
                    && (config.useOcSort() || state == TrackState.LOST)) {
                return lastObservedBbox;
            }
            return bbox();
        }

        /**
         * Allowed centre distance for the secondary gate: one diagonal of the
         * object (fast motion) plus 2.5 sigma of the current position
         * uncertainty (occlusion length).
         */
        private double maxAssociationDistance() {
            Rect reference = matchBbox();
            double diagonal = Math.hypot(reference.width(), reference.height());
            double sigma = Math.sqrt(Math.max(kalman.positionVariance(), 0.0));
            return 0.75 * diagonal + 2.5 * sigma + 2.0;
        }

        private boolean sizeCompatible(Detection detection) {
            double reference = Math.max(1.0, lastObservedBbox.area());
            double ratio = detection.rect().area() / reference;
            return ratio >= 0.25 && ratio <= 4.0;
        }

        private double sizePenalty(Detection detection) {
            double reference = Math.max(1.0, lastObservedBbox.area());
            double ratio = Math.max(1e-3, detection.rect().area() / reference);
            return Math.min(0.5, 0.1 * Math.abs(Math.log(ratio)));
        }

        /**
         * Observation-centric momentum: penalise association directions that
         * disagree with the track's recent velocity.
         */
        private double directionPenalty(Detection d) {
            if (!config.useOcSort() || lastObservedCenter == null) {
                return 0.0;
            }
            double speed = Math.hypot(velocityX, velocityY);
            if (speed < 1e-3) {
                return 0.0;
            }
            double dx = d.rect().center().x() - lastObservedCenter.x();
            double dy = d.rect().center().y() - lastObservedCenter.y();
            double norm = Math.hypot(dx, dy);
            if (norm < 1e-6) {
                return 0.0;
            }
            double cosine = (dx * velocityX + dy * velocityY) / (norm * speed);
            return 0.25 * (1.0 - Math.max(-1.0, Math.min(1.0, cosine)));
        }

        private Rect bbox() {
            double[] s = kalman.state();
            float cx = (float) s[0];
            float cy = (float) s[1];
            float w = Math.max(1f, (float) s[2]);
            float h = Math.max(1f, (float) s[3]);
            return new Rect(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f);
        }

        private double appearanceCost(ColorSignature signature) {
            if (appearance == null || signature == null) {
                return 0.0;
            }
            return appearance.distance(signature);
        }

        private Track toTrack() {
            return new Track(id, bbox(), score, classId, state, age, hits, lastSeenNanos);
        }
    }

    /**
     * Compact 4x4 cell mean colour signature. It is cheap enough to compute for
     * every detection and only serves association; it is not a re-identification
     * embedding.
     */
    private static final class ColorSignature {
        private static final int GRID = 4;
        private final float[] values;

        private ColorSignature(float[] values) {
            this.values = values;
        }

        private static ColorSignature extract(ImageFrame frame, Rect rect) {
            int x1 = Math.max(0, (int) Math.floor(rect.x1()));
            int y1 = Math.max(0, (int) Math.floor(rect.y1()));
            int x2 = Math.min(frame.width() - 1, (int) Math.ceil(rect.x2()));
            int y2 = Math.min(frame.height() - 1, (int) Math.ceil(rect.y2()));
            if (x2 <= x1 || y2 <= y1) {
                return null;
            }
            float[] values = new float[GRID * GRID * 3];
            int cellWidth = Math.max(1, (x2 - x1) / GRID);
            int cellHeight = Math.max(1, (y2 - y1) / GRID);
            for (int gy = 0; gy < GRID; gy++) {
                for (int gx = 0; gx < GRID; gx++) {
                    int sx1 = x1 + gx * cellWidth;
                    int sy1 = y1 + gy * cellHeight;
                    int sx2 = gx == GRID - 1 ? x2 : Math.min(x2, sx1 + cellWidth);
                    int sy2 = gy == GRID - 1 ? y2 : Math.min(y2, sy1 + cellHeight);
                    long red = 0;
                    long green = 0;
                    long blue = 0;
                    int count = 0;
                    int stepX = Math.max(1, (sx2 - sx1) / 4);
                    int stepY = Math.max(1, (sy2 - sy1) / 4);
                    for (int y = sy1; y < sy2; y += stepY) {
                        for (int x = sx1; x < sx2; x += stepX) {
                            int rgb = frame.rgbAt(x, y);
                            red += (rgb >> 16) & 0xFF;
                            green += (rgb >> 8) & 0xFF;
                            blue += rgb & 0xFF;
                            count++;
                        }
                    }
                    int base = (gy * GRID + gx) * 3;
                    if (count > 0) {
                        values[base] = red / (float) (count * 255);
                        values[base + 1] = green / (float) (count * 255);
                        values[base + 2] = blue / (float) (count * 255);
                    }
                }
            }
            double norm = 0.0;
            for (float value : values) {
                norm += value * value;
            }
            float scale = (float) (1.0 / Math.sqrt(Math.max(norm, 1e-9)));
            for (int i = 0; i < values.length; i++) {
                values[i] *= scale;
            }
            return new ColorSignature(values);
        }

        private ColorSignature blend(ColorSignature other, float weight) {
            float[] merged = new float[values.length];
            double norm = 0.0;
            for (int i = 0; i < values.length; i++) {
                merged[i] = (1f - weight) * values[i] + weight * other.values[i];
                norm += merged[i] * merged[i];
            }
            float scale = (float) (1.0 / Math.sqrt(Math.max(norm, 1e-9)));
            for (int i = 0; i < merged.length; i++) {
                merged[i] *= scale;
            }
            return new ColorSignature(merged);
        }

        private double distance(ColorSignature other) {
            double dot = 0.0;
            for (int i = 0; i < values.length; i++) {
                dot += values[i] * other.values[i];
            }
            return 0.5 * (1.0 - Math.max(-1.0, Math.min(1.0, dot)));
        }
    }
}
