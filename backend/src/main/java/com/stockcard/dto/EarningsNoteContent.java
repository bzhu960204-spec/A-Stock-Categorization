package com.stockcard.dto;

import org.jspecify.annotations.NullMarked;

/** An earnings note's content; empty when there is no note. */
@NullMarked
public record EarningsNoteContent(String content) {}
