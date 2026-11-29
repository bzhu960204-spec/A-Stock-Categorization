package com.stockcard.dto;

import jakarta.validation.constraints.Size;

/** Create / rename a {@code DocCategory}. A blank name is rejected on create (400) and ignored on rename. */
public record DocCategoryPayload(@Size(max = 100) String name) {}
