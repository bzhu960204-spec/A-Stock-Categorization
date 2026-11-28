package com.stockcard.service.marketvaluation;

/** A manual series or one of its observations was created, changed or deleted; cached results built from them are out of date. */
public record MvManualDataChangedEvent(String code) {}
