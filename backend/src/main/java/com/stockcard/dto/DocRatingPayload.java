package com.stockcard.dto;

/**
 * Rating of a {@code DocEntry}. Checked by the controller (missing or outside 0-5 → 400 with an empty body), unlike
 * {@link RatingRequest} which goes through Bean Validation.
 */
public record DocRatingPayload(Integer rating) {}
