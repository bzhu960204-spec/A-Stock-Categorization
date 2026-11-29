package com.stockcard.dto;

import org.jspecify.annotations.NullMarked;

/** One ticker in the valuation snapshots, with the company name of its earliest snapshot. */
@NullMarked
public record ValuationCompany(String ticker, String companyName) {}
