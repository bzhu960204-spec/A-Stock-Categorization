package com.stockcard.dto;

import jakarta.validation.constraints.NotNull;

public record MoveRequest(@NotNull Long targetSectorId) {
}