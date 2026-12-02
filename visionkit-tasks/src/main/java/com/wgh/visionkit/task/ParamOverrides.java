package com.wgh.visionkit.task;

/**
 * Optional advanced-parameter overrides. A {@code null} field means "derive
 * this value from the input"; only non-null fields replace the derived value.
 * The values actually used are always reported in
 * {@link AnalysisResult#paramsUsed()}.
 */
public final class ParamOverrides {
    private final Integer tileSize;
    private final Double varThreshold;
    private final Double learningRate;
    private final Double minBlobArea;
    private final Integer maxAge;
    private final Double iouThreshold;
    private final Integer flowWindow;
    private final Integer rpcaMaxIterations;
    private final Double rpcaTolerance;
    private final Double rpcaThreshold;
    private final Double layoutGap;
    private final Double minRegionArea;
    private final Double titleFontScale;
    private final Double defectScoreThreshold;
    private final Integer maxEvidenceMasks;
    private final Double clusterThreshold;
    private final Double matchThreshold;

    private ParamOverrides(Builder builder) {
        this.tileSize = builder.tileSize;
        this.varThreshold = builder.varThreshold;
        this.learningRate = builder.learningRate;
        this.minBlobArea = builder.minBlobArea;
        this.maxAge = builder.maxAge;
        this.iouThreshold = builder.iouThreshold;
        this.flowWindow = builder.flowWindow;
        this.rpcaMaxIterations = builder.rpcaMaxIterations;
        this.rpcaTolerance = builder.rpcaTolerance;
        this.rpcaThreshold = builder.rpcaThreshold;
        this.layoutGap = builder.layoutGap;
        this.minRegionArea = builder.minRegionArea;
        this.titleFontScale = builder.titleFontScale;
        this.defectScoreThreshold = builder.defectScoreThreshold;
        this.maxEvidenceMasks = builder.maxEvidenceMasks;
        this.clusterThreshold = builder.clusterThreshold;
        this.matchThreshold = builder.matchThreshold;
    }

    public static ParamOverrides empty() {
        return builder().build();
    }

    public static Builder builder() {
        return new Builder();
    }

    public Integer tileSize() {
        return tileSize;
    }

    public Double varThreshold() {
        return varThreshold;
    }

    public Double learningRate() {
        return learningRate;
    }

    public Double minBlobArea() {
        return minBlobArea;
    }

    public Integer maxAge() {
        return maxAge;
    }

    public Double iouThreshold() {
        return iouThreshold;
    }

    public Integer flowWindow() {
        return flowWindow;
    }

    public Integer rpcaMaxIterations() {
        return rpcaMaxIterations;
    }

    public Double rpcaTolerance() {
        return rpcaTolerance;
    }

    public Double rpcaThreshold() {
        return rpcaThreshold;
    }

    public Double layoutGap() {
        return layoutGap;
    }

    public Double minRegionArea() {
        return minRegionArea;
    }

    public Double titleFontScale() {
        return titleFontScale;
    }

    public Double defectScoreThreshold() {
        return defectScoreThreshold;
    }

    public Integer maxEvidenceMasks() {
        return maxEvidenceMasks;
    }

    public Double clusterThreshold() {
        return clusterThreshold;
    }

    public Double matchThreshold() {
        return matchThreshold;
    }

    public static final class Builder {
        private Integer tileSize;
        private Double varThreshold;
        private Double learningRate;
        private Double minBlobArea;
        private Integer maxAge;
        private Double iouThreshold;
        private Integer flowWindow;
        private Integer rpcaMaxIterations;
        private Double rpcaTolerance;
        private Double rpcaThreshold;
        private Double layoutGap;
        private Double minRegionArea;
        private Double titleFontScale;
        private Double defectScoreThreshold;
        private Integer maxEvidenceMasks;
        private Double clusterThreshold;
        private Double matchThreshold;

        public Builder tileSize(int value) {
            tileSize = value;
            return this;
        }

        public Builder varThreshold(double value) {
            varThreshold = value;
            return this;
        }

        public Builder learningRate(double value) {
            learningRate = value;
            return this;
        }

        public Builder minBlobArea(double value) {
            minBlobArea = value;
            return this;
        }

        public Builder maxAge(int value) {
            maxAge = value;
            return this;
        }

        public Builder iouThreshold(double value) {
            iouThreshold = value;
            return this;
        }

        public Builder flowWindow(int value) {
            flowWindow = value;
            return this;
        }

        public Builder rpca(int maxIterations, double tolerance, double threshold) {
            rpcaMaxIterations = maxIterations;
            rpcaTolerance = tolerance;
            rpcaThreshold = threshold;
            return this;
        }

        public Builder layout(double gap, double minArea, double titleScale) {
            layoutGap = gap;
            minRegionArea = minArea;
            titleFontScale = titleScale;
            return this;
        }

        public Builder defect(double scoreThreshold) {
            defectScoreThreshold = scoreThreshold;
            return this;
        }

        public Builder maxEvidenceMasks(int value) {
            maxEvidenceMasks = value;
            return this;
        }

        public Builder clusterThreshold(double value) {
            clusterThreshold = value;
            return this;
        }

        public Builder matchThreshold(double value) {
            matchThreshold = value;
            return this;
        }

        public ParamOverrides build() {
            return new ParamOverrides(this);
        }
    }
}
