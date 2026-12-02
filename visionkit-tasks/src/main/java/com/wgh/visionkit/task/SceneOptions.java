package com.wgh.visionkit.task;

import com.wgh.visionkit.events.CrossLine;
import com.wgh.visionkit.events.Zone;

import java.util.List;

/**
 * Optional scene configuration. Only business geometry is configured here;
 * algorithm parameters are derived by the task layer and can be overridden
 * through {@link AnalysisOptions#overrides()}.
 *
 * <p>Zones, occupancy regions and crossing lines are in pixel coordinates of
 * the input frame. When they are absent the scene degrades explicitly: it
 * reports {@link SceneStatus#PARTIAL} and a warning such as
 * {@code NO_INTRUSION_ZONES} instead of inventing a business area.</p>
 */
public final class SceneOptions {
    private final List<Zone> zones;
    private final List<Zone> occupancyRegions;
    private final List<CrossLine> lines;
    private final AnalysisOptions analysis;

    private SceneOptions(Builder builder) {
        this.zones = List.copyOf(builder.zones);
        this.occupancyRegions = List.copyOf(builder.occupancyRegions);
        this.lines = List.copyOf(builder.lines);
        this.analysis = builder.analysis == null ? AnalysisOptions.defaults() : builder.analysis;
    }

    public static SceneOptions defaults() {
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

    public AnalysisOptions analysis() {
        return analysis;
    }

    public static final class Builder {
        private List<Zone> zones = List.of();
        private List<Zone> occupancyRegions = List.of();
        private List<CrossLine> lines = List.of();
        private AnalysisOptions analysis = AnalysisOptions.defaults();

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

        public Builder analysis(AnalysisOptions value) {
            analysis = value;
            return this;
        }

        public SceneOptions build() {
            return new SceneOptions(this);
        }
    }
}
