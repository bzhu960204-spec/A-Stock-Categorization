package com.stockcard.service.marketvaluation;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class MvAlertRulesTest {

    private static final LocalDate DAY1 = LocalDate.of(2026, 11, 20);
    private static final LocalDate DAY2 = DAY1.plusDays(1);

    @Test
    void thresholdsSwitchBackOnlyOutsideTheHysteresisBand() {
        assertThat(MvAlertRules.thresholdState("ABOVE", 80, 3, "OFF", 79.9)).isEqualTo("OFF");
        assertThat(MvAlertRules.thresholdState("ABOVE", 80, 3, "OFF", 80)).isEqualTo("ON");
        assertThat(MvAlertRules.thresholdState("ABOVE", 80, 3, "ON", 77.5)).isEqualTo("ON");
        assertThat(MvAlertRules.thresholdState("ABOVE", 80, 3, "ON", 76.9)).isEqualTo("OFF");

        assertThat(MvAlertRules.thresholdState("BELOW", 0, 0.25, "OFF", -0.01)).isEqualTo("ON");
        assertThat(MvAlertRules.thresholdState("BELOW", 0, 0.25, "ON", 0.2)).isEqualTo("ON");
        assertThat(MvAlertRules.thresholdState("BELOW", 0, 0.25, "ON", 0.3)).isEqualTo("OFF");
    }

    @Test
    void theLevelIsKeptUntilTheValueIsClearlyInAnotherOne() {
        assertThat(MvAlertRules.levelState(null, 83, 2)).isEqualTo("昂贵");
        assertThat(MvAlertRules.levelState("昂贵", 78.5, 2)).isEqualTo("昂贵");
        assertThat(MvAlertRules.levelState("昂贵", 77.9, 2)).isEqualTo("偏贵");
        assertThat(MvAlertRules.levelState("昂贵", 96.9, 2)).isEqualTo("昂贵");
        assertThat(MvAlertRules.levelState("昂贵", 97, 2)).isEqualTo("历史极端");
    }

    @Test
    void aNewStateNeedsASecondDayAndTheFirstEvaluationNeverAlerts() {
        assertThat(MvAlertRules.debounce(null, null, "ON", DAY1)).isEqualTo(new MvAlertRules.Step("ON", null, null));

        MvAlertRules.Step pending = MvAlertRules.debounce("OFF", null, "ON", DAY1);
        assertThat(pending).isEqualTo(new MvAlertRules.Step("OFF", "ON|2026-11-20", null));
        // Seen again the same day: still pending.
        assertThat(MvAlertRules.debounce("OFF", pending.pending(), "ON", DAY1)).isEqualTo(pending);
        // Seen on a later day: confirmed, and the previous state is reported.
        assertThat(MvAlertRules.debounce("OFF", pending.pending(), "ON", DAY2))
                .isEqualTo(new MvAlertRules.Step("ON", null, "OFF"));
        // Back to the confirmed state: the pending one is dropped silently.
        assertThat(MvAlertRules.debounce("OFF", pending.pending(), "OFF", DAY2))
                .isEqualTo(new MvAlertRules.Step("OFF", null, null));
    }
}
