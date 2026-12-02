package com.wgh.visionkit.events;

import com.wgh.visionkit.api.InvalidInputException;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Tunable parameters for the built-in event rules. Every threshold is explicit;
 * nothing is hidden in the rule code. Use {@link #builder()} to override only
 * the values that matter for a scene.
 */
public final class EventConfig {
    private final List<Zone> zones;
    private final List<Zone> occupancyRegions;
    private final List<CrossLine> lines;
    private final Set<String> disabledRules;

    private final int dwellFrames;
    private final double dwellRadius;
    private final int crowdMinCount;
    private final int crowdFrames;
    private final Zone crowdRegion;
    private final double allowedDirectionDegrees;
    private final double wrongWayAngleDegrees;
    private final double minDirectionSpeed;
    private final int directionWindow;
    private final double directionChangeDegrees;
    private final int directionChangeFrames;
    private final double runningSpeed;
    private final int runningFrames;
    private final double stopSpeed;
    private final double priorRunningSpeed;
    private final int stopFrames;
    private final double fallAspectRatio;
    private final double uprightAspectRatio;
    private final int fallFrames;
    private final double minObjectArea;
    private final double staticMovementPx;
    private final int abandonedFrames;
    private final int removalFrames;
    private final double ownerDistance;
    private final double occupiedCoverage;
    private final double vacantCoverage;
    private final int occupancyFrames;
    private final int trackInterruptedFrames;
    private final double occlusionIoU;
    private final double cameraShiftPx;
    private final double cameraShakeAngleVariance;
    private final double obscuredCoverage;
    private final int cameraFrames;
    private final double sceneChangeDelta;
    private final int noDetectionFrames;
    private final double noDetectionCoverage;
    private final double speedZScore;
    private final int speedHistory;
    private final double followDistance;
    private final double followCosine;
    private final int followFrames;
    private final double defectScoreThreshold;
    private final int mergeGapFrames;
    private final int duplicateCooldownFrames;

    private EventConfig(Builder b) {
        this.zones = List.copyOf(b.zones);
        this.occupancyRegions = List.copyOf(b.occupancyRegions);
        this.lines = List.copyOf(b.lines);
        this.disabledRules = Set.copyOf(b.disabledRules);
        this.dwellFrames = b.dwellFrames;
        this.dwellRadius = b.dwellRadius;
        this.crowdMinCount = b.crowdMinCount;
        this.crowdFrames = b.crowdFrames;
        this.crowdRegion = b.crowdRegion;
        this.allowedDirectionDegrees = b.allowedDirectionDegrees;
        this.wrongWayAngleDegrees = b.wrongWayAngleDegrees;
        this.minDirectionSpeed = b.minDirectionSpeed;
        this.directionWindow = b.directionWindow;
        this.directionChangeDegrees = b.directionChangeDegrees;
        this.directionChangeFrames = b.directionChangeFrames;
        this.runningSpeed = b.runningSpeed;
        this.runningFrames = b.runningFrames;
        this.stopSpeed = b.stopSpeed;
        this.priorRunningSpeed = b.priorRunningSpeed;
        this.stopFrames = b.stopFrames;
        this.fallAspectRatio = b.fallAspectRatio;
        this.uprightAspectRatio = b.uprightAspectRatio;
        this.fallFrames = b.fallFrames;
        this.minObjectArea = b.minObjectArea;
        this.staticMovementPx = b.staticMovementPx;
        this.abandonedFrames = b.abandonedFrames;
        this.removalFrames = b.removalFrames;
        this.ownerDistance = b.ownerDistance;
        this.occupiedCoverage = b.occupiedCoverage;
        this.vacantCoverage = b.vacantCoverage;
        this.occupancyFrames = b.occupancyFrames;
        this.trackInterruptedFrames = b.trackInterruptedFrames;
        this.occlusionIoU = b.occlusionIoU;
        this.cameraShiftPx = b.cameraShiftPx;
        this.cameraShakeAngleVariance = b.cameraShakeAngleVariance;
        this.obscuredCoverage = b.obscuredCoverage;
        this.cameraFrames = b.cameraFrames;
        this.sceneChangeDelta = b.sceneChangeDelta;
        this.noDetectionFrames = b.noDetectionFrames;
        this.noDetectionCoverage = b.noDetectionCoverage;
        this.speedZScore = b.speedZScore;
        this.speedHistory = b.speedHistory;
        this.followDistance = b.followDistance;
        this.followCosine = b.followCosine;
        this.followFrames = b.followFrames;
        this.defectScoreThreshold = b.defectScoreThreshold;
        this.mergeGapFrames = b.mergeGapFrames;
        this.duplicateCooldownFrames = b.duplicateCooldownFrames;
        validate();
    }

    private void validate() {
        if (dwellFrames < 1 || crowdFrames < 1 || runningFrames < 1 || stopFrames < 1
                || fallFrames < 1 || abandonedFrames < 1 || removalFrames < 1
                || occupancyFrames < 1 || cameraFrames < 1 || noDetectionFrames < 1
                || followFrames < 1 || mergeGapFrames < 0 || duplicateCooldownFrames < 0
                || directionWindow < 2 || speedHistory < 2) {
            throw new InvalidInputException("frame-count parameters are out of range");
        }
        if (dwellRadius < 0 || minDirectionSpeed < 0 || runningSpeed <= 0 || stopSpeed < 0
                || priorRunningSpeed < 0 || minObjectArea < 0 || staticMovementPx < 0
                || ownerDistance < 0 || occupiedCoverage < 0 || occupiedCoverage > 1
                || vacantCoverage < 0 || vacantCoverage > 1 || occlusionIoU < 0 || occlusionIoU > 1
                || cameraShiftPx < 0 || cameraShakeAngleVariance < 0
                || obscuredCoverage < 0 || obscuredCoverage > 1
                || noDetectionCoverage < 0 || noDetectionCoverage > 1
                || speedZScore <= 0 || followDistance < 0 || followCosine < -1
                || followCosine > 1 || defectScoreThreshold < 0) {
            throw new InvalidInputException("threshold parameters are out of range");
        }
        if (wrongWayAngleDegrees < 0 || wrongWayAngleDegrees > 180
                || directionChangeDegrees < 0 || directionChangeDegrees > 180) {
            throw new InvalidInputException("angle thresholds must be in [0,180]");
        }
        if (vacantCoverage > occupiedCoverage) {
            throw new InvalidInputException("vacantCoverage must be <= occupiedCoverage");
        }
    }

    public static EventConfig defaults() {
        return builder().build();
    }

    public static Builder builder() {
        return new Builder();
    }

    public List<Zone> zones() {
        return zones;
    }

    public List<Zone> occupancyRegions() {
        return occupancyRegions;
    }

    public List<CrossLine> lines() {
        return lines;
    }

    public boolean isRuleEnabled(String ruleId) {
        return !disabledRules.contains(ruleId);
    }

    /** Immutable set of disabled rule ids, used when copying a config. */
    public Set<String> disabledRules() {
        return disabledRules;
    }

    public int dwellFrames() {
        return dwellFrames;
    }

    public double dwellRadius() {
        return dwellRadius;
    }

    public int crowdMinCount() {
        return crowdMinCount;
    }

    public int crowdFrames() {
        return crowdFrames;
    }

    public Zone crowdRegion() {
        return crowdRegion;
    }

    public double allowedDirectionDegrees() {
        return allowedDirectionDegrees;
    }

    public double wrongWayAngleDegrees() {
        return wrongWayAngleDegrees;
    }

    public double minDirectionSpeed() {
        return minDirectionSpeed;
    }

    public int directionWindow() {
        return directionWindow;
    }

    public double directionChangeDegrees() {
        return directionChangeDegrees;
    }

    public int directionChangeFrames() {
        return directionChangeFrames;
    }

    public double runningSpeed() {
        return runningSpeed;
    }

    public int runningFrames() {
        return runningFrames;
    }

    public double stopSpeed() {
        return stopSpeed;
    }

    public double priorRunningSpeed() {
        return priorRunningSpeed;
    }

    public int stopFrames() {
        return stopFrames;
    }

    public double fallAspectRatio() {
        return fallAspectRatio;
    }

    public double uprightAspectRatio() {
        return uprightAspectRatio;
    }

    public int fallFrames() {
        return fallFrames;
    }

    public double minObjectArea() {
        return minObjectArea;
    }

    public double staticMovementPx() {
        return staticMovementPx;
    }

    public int abandonedFrames() {
        return abandonedFrames;
    }

    public int removalFrames() {
        return removalFrames;
    }

    public double ownerDistance() {
        return ownerDistance;
    }

    public double occupiedCoverage() {
        return occupiedCoverage;
    }

    public double vacantCoverage() {
        return vacantCoverage;
    }

    public int occupancyFrames() {
        return occupancyFrames;
    }

    public int trackInterruptedFrames() {
        return trackInterruptedFrames;
    }

    public double occlusionIoU() {
        return occlusionIoU;
    }

    public double cameraShiftPx() {
        return cameraShiftPx;
    }

    public double cameraShakeAngleVariance() {
        return cameraShakeAngleVariance;
    }

    public double obscuredCoverage() {
        return obscuredCoverage;
    }

    public int cameraFrames() {
        return cameraFrames;
    }

    public double sceneChangeDelta() {
        return sceneChangeDelta;
    }

    public int noDetectionFrames() {
        return noDetectionFrames;
    }

    public double noDetectionCoverage() {
        return noDetectionCoverage;
    }

    public double speedZScore() {
        return speedZScore;
    }

    public int speedHistory() {
        return speedHistory;
    }

    public double followDistance() {
        return followDistance;
    }

    public double followCosine() {
        return followCosine;
    }

    public int followFrames() {
        return followFrames;
    }

    public double defectScoreThreshold() {
        return defectScoreThreshold;
    }

    public int mergeGapFrames() {
        return mergeGapFrames;
    }

    public int duplicateCooldownFrames() {
        return duplicateCooldownFrames;
    }

    public static final class Builder {
        private List<Zone> zones = List.of();
        private List<Zone> occupancyRegions = List.of();
        private List<CrossLine> lines = List.of();
        private Set<String> disabledRules = new HashSet<>();
        private int dwellFrames = 75;
        private double dwellRadius = 24;
        private int crowdMinCount = 5;
        private int crowdFrames = 15;
        private Zone crowdRegion;
        private double allowedDirectionDegrees = 0;
        private double wrongWayAngleDegrees = 120;
        private double minDirectionSpeed = 1.0;
        private int directionWindow = 5;
        private double directionChangeDegrees = 90;
        private int directionChangeFrames = 3;
        private double runningSpeed = 8.0;
        private int runningFrames = 8;
        private double stopSpeed = 0.8;
        private double priorRunningSpeed = 5.0;
        private int stopFrames = 3;
        private double fallAspectRatio = 1.6;
        private double uprightAspectRatio = 0.9;
        private int fallFrames = 5;
        private double minObjectArea = 200;
        private double staticMovementPx = 3;
        private int abandonedFrames = 45;
        private int removalFrames = 20;
        private double ownerDistance = 60;
        private double occupiedCoverage = 0.15;
        private double vacantCoverage = 0.02;
        private int occupancyFrames = 15;
        private int trackInterruptedFrames = 150;
        private double occlusionIoU = 0.3;
        private double cameraShiftPx = 3.0;
        private double cameraShakeAngleVariance = 0.8;
        private double obscuredCoverage = 0.85;
        private int cameraFrames = 5;
        private double sceneChangeDelta = 0.25;
        private int noDetectionFrames = 60;
        private double noDetectionCoverage = 0.01;
        private double speedZScore = 3.0;
        private int speedHistory = 60;
        private double followDistance = 80;
        private double followCosine = 0.85;
        private int followFrames = 10;
        private double defectScoreThreshold = 0.002;
        private int mergeGapFrames = 5;
        private int duplicateCooldownFrames = 30;

        public Builder zones(List<Zone> value) {
            zones = value == null ? List.of() : value;
            return this;
        }

        public Builder occupancyRegions(List<Zone> value) {
            occupancyRegions = value == null ? List.of() : value;
            return this;
        }

        public Builder lines(List<CrossLine> value) {
            lines = value == null ? List.of() : value;
            return this;
        }

        public Builder disableRules(String... ruleIds) {
            if (ruleIds != null) {
                for (String id : ruleIds) {
                    disabledRules.add(id);
                }
            }
            return this;
        }

        public Builder dwell(int frames, double radius) {
            dwellFrames = frames;
            dwellRadius = radius;
            return this;
        }

        public Builder crowd(int minCount, int frames, Zone region) {
            crowdMinCount = minCount;
            crowdFrames = frames;
            crowdRegion = region;
            return this;
        }

        public Builder direction(double allowedDegrees, double wrongWayDegrees,
                                 double minSpeed, int window) {
            allowedDirectionDegrees = allowedDegrees;
            wrongWayAngleDegrees = wrongWayDegrees;
            minDirectionSpeed = minSpeed;
            directionWindow = window;
            return this;
        }

        public Builder directionChange(double degrees, int frames) {
            directionChangeDegrees = degrees;
            directionChangeFrames = frames;
            return this;
        }

        public Builder running(double speed, int frames, double stopSpeedValue, double priorSpeed,
                               int stopFrameCount) {
            runningSpeed = speed;
            runningFrames = frames;
            stopSpeed = stopSpeedValue;
            priorRunningSpeed = priorSpeed;
            stopFrames = stopFrameCount;
            return this;
        }

        public Builder fall(double aspect, double uprightAspect, int frames) {
            fallAspectRatio = aspect;
            uprightAspectRatio = uprightAspect;
            fallFrames = frames;
            return this;
        }

        public Builder objects(double minArea, double staticMovement, int abandoned,
                               int removal, double ownerDistanceValue) {
            minObjectArea = minArea;
            staticMovementPx = staticMovement;
            abandonedFrames = abandoned;
            removalFrames = removal;
            ownerDistance = ownerDistanceValue;
            return this;
        }

        public Builder occupancy(double occupied, double vacant, int frames) {
            occupiedCoverage = occupied;
            vacantCoverage = vacant;
            occupancyFrames = frames;
            return this;
        }

        public Builder trackLifecycle(int interruptedFrames) {
            trackInterruptedFrames = interruptedFrames;
            return this;
        }

        public Builder occlusion(double iou) {
            occlusionIoU = iou;
            return this;
        }

        public Builder camera(double shiftPx, double shakeVariance, double obscured,
                              int frames, double sceneChange) {
            cameraShiftPx = shiftPx;
            cameraShakeAngleVariance = shakeVariance;
            obscuredCoverage = obscured;
            cameraFrames = frames;
            sceneChangeDelta = sceneChange;
            return this;
        }

        public Builder noDetection(int frames, double maxCoverage) {
            noDetectionFrames = frames;
            noDetectionCoverage = maxCoverage;
            return this;
        }

        public Builder speedAnomaly(double zScore, int history) {
            speedZScore = zScore;
            speedHistory = history;
            return this;
        }

        public Builder following(double maxDistance, double minCosine, int frames) {
            followDistance = maxDistance;
            followCosine = minCosine;
            followFrames = frames;
            return this;
        }

        public Builder defect(double scoreThreshold) {
            defectScoreThreshold = scoreThreshold;
            return this;
        }

        public Builder merging(int gapFrames, int cooldownFrames) {
            mergeGapFrames = gapFrames;
            duplicateCooldownFrames = cooldownFrames;
            return this;
        }

        public EventConfig build() {
            return new EventConfig(this);
        }
    }
}
