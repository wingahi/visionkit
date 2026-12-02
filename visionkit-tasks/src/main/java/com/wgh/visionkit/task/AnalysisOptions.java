package com.wgh.visionkit.task;

import com.wgh.visionkit.api.InvalidInputException;
import com.wgh.visionkit.events.EventConfig;

/**
 * Task-level options. Only input and (optionally) limits are required; every
 * algorithm parameter is derived from the input unless overridden through
 * {@link #overrides()}.
 */
public final class AnalysisOptions {
    private final int maxFrames;
    private final int sampleRate;
    private final float pdfDpi;
    private final boolean computeFlow;
    private final CancellationToken cancellationToken;
    private final ParamOverrides overrides;
    private final EventConfig eventConfig;
    private final int maxEvidence;
    private final int textMaxParagraphChars;
    private final int textMinParagraphChars;
    private final boolean collectAppearance;

    private AnalysisOptions(Builder builder) {
        this.collectAppearance = builder.collectAppearance;
        this.maxFrames = builder.maxFrames;
        this.sampleRate = builder.sampleRate;
        this.pdfDpi = builder.pdfDpi;
        this.computeFlow = builder.computeFlow;
        this.cancellationToken = builder.cancellationToken;
        this.overrides = builder.overrides;
        this.eventConfig = builder.eventConfig;
        this.maxEvidence = builder.maxEvidence;
        this.textMaxParagraphChars = builder.textMaxParagraphChars;
        this.textMinParagraphChars = builder.textMinParagraphChars;
        if (maxFrames < 1 || sampleRate < 1 || maxEvidence < 1
                || textMaxParagraphChars < 1 || textMinParagraphChars < 1
                || textMinParagraphChars > textMaxParagraphChars) {
            throw new InvalidInputException("analysis option limits are out of range");
        }
        if (pdfDpi <= 0f || Float.isNaN(pdfDpi)) {
            throw new InvalidInputException("pdfDpi must be positive");
        }
    }

    public static AnalysisOptions defaults() {
        return builder().build();
    }

    public static Builder builder() {
        return new Builder();
    }

    public int maxFrames() {
        return maxFrames;
    }

    public int sampleRate() {
        return sampleRate;
    }

    public float pdfDpi() {
        return pdfDpi;
    }

    public boolean computeFlow() {
        return computeFlow;
    }

    public CancellationToken cancellationToken() {
        return cancellationToken;
    }

    public ParamOverrides overrides() {
        return overrides;
    }

    public EventConfig eventConfig() {
        return eventConfig;
    }

    public int maxEvidence() {
        return maxEvidence;
    }

    public AnalysisOptions withCollectAppearance(boolean value) {
        return builder().maxFrames(maxFrames).sampleRate(sampleRate).pdfDpi(pdfDpi)
                .computeFlow(computeFlow).cancellationToken(cancellationToken)
                .overrides(overrides).eventConfig(eventConfig).maxEvidence(maxEvidence)
                .textParagraphs(textMaxParagraphChars, textMinParagraphChars)
                .collectAppearance(value).build();
    }

    public int textMaxParagraphChars() {
        return textMaxParagraphChars;
    }

    public int textMinParagraphChars() {
        return textMinParagraphChars;
    }

    public boolean collectAppearance() {
        return collectAppearance;
    }

    public static final class Builder {
        private int maxFrames = 300;
        private int sampleRate = 1;
        private float pdfDpi = 96f;
        private boolean computeFlow = true;
        private CancellationToken cancellationToken = CancellationToken.none();
        private ParamOverrides overrides = ParamOverrides.empty();
        private EventConfig eventConfig = EventConfig.defaults();
        private int maxEvidence = 64;
        private int textMaxParagraphChars = 800;
        private int textMinParagraphChars = 20;
        private boolean collectAppearance;

        public Builder maxFrames(int value) {
            maxFrames = value;
            return this;
        }

        public Builder sampleRate(int value) {
            sampleRate = value;
            return this;
        }

        public Builder pdfDpi(float value) {
            pdfDpi = value;
            return this;
        }

        public Builder computeFlow(boolean value) {
            computeFlow = value;
            return this;
        }

        public Builder cancellationToken(CancellationToken value) {
            cancellationToken = value == null ? CancellationToken.none() : value;
            return this;
        }

        public Builder overrides(ParamOverrides value) {
            overrides = value == null ? ParamOverrides.empty() : value;
            return this;
        }

        public Builder eventConfig(EventConfig value) {
            eventConfig = value == null ? EventConfig.defaults() : value;
            return this;
        }

        public Builder maxEvidence(int value) {
            maxEvidence = value;
            return this;
        }

        public Builder textParagraphs(int maxChars, int minChars) {
            textMaxParagraphChars = maxChars;
            textMinParagraphChars = minChars;
            return this;
        }

        /** Collects per-track colour/texture features for re-identification and comparison. */
        public Builder collectAppearance(boolean value) {
            collectAppearance = value;
            return this;
        }

        public AnalysisOptions build() {
            return new AnalysisOptions(this);
        }
    }
}
