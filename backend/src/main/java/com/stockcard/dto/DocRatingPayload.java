package com.stockcard.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/** Rating of a {@code DocEntry}, 0 (unrated) to 5. */
public record DocRatingPayload(@NotNull @Min(0) @Max(5) Integer rating) {}
