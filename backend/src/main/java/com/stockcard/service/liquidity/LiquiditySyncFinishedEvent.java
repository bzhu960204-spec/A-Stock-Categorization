package com.stockcard.service.liquidity;

import java.util.List;

/**
 * Published once a sync run has finished and released its lock, whatever the outcome of the individual sources.
 * {@code failedSources} lists the sources that ended FAILED in this run (a skipped source, e.g. no API key, is not a failure);
 * {@code runId} identifies the run in the fetch log (C3).
 */
public record LiquiditySyncFinishedEvent(LiquiditySyncService.Mode mode, List<String> failedSources, String runId) {

    public LiquiditySyncFinishedEvent(LiquiditySyncService.Mode mode) {
        this(mode, List.of(), null);
    }

    public LiquiditySyncFinishedEvent(LiquiditySyncService.Mode mode, List<String> failedSources) {
        this(mode, failedSources, null);
    }

    public boolean allSucceeded() {
        return failedSources.isEmpty();
    }
}
