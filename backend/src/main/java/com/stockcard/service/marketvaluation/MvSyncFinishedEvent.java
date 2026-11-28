package com.stockcard.service.marketvaluation;

import java.util.List;

/**
 * Published once a market valuation sync run has finished and released its lock; {@code failedSources} lists the sources that
 * ended FAILED. The dashboard cache listens for it (V-B2).
 */
public record MvSyncFinishedEvent(String runId, FetchMode mode, List<String> failedSources) {}
