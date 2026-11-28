package com.stockcard.service.common;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;

/**
 * The calendar the macro data lives on (C13): US releases are dated in New York, so "today" for a data window is the New York date,
 * not the server's (Asia/Shanghai is 12–13 hours ahead and would ask for a day that has not started there). Wall-clock timestamps
 * such as fetch-log times keep using the injected clock's own zone.
 */
public final class MarketDates {

    public static final ZoneId ZONE = ZoneId.of("America/New_York");

    private MarketDates() {}

    public static LocalDate today(Clock clock) {
        return LocalDate.now(clock.withZone(ZONE));
    }
}
