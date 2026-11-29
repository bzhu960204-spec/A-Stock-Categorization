package com.stockcard.service.marketvaluation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.stockcard.entity.MvAlert;
import com.stockcard.entity.MvAlertRule;
import com.stockcard.entity.MvManualSeries;
import com.stockcard.entity.MvObservation;
import com.stockcard.repository.MvAlertRepository;
import com.stockcard.repository.MvAlertRuleRepository;
import com.stockcard.repository.MvManualSeriesRepository;
import com.stockcard.repository.MvObservationRepository;
import com.stockcard.service.AppConfigService;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.transaction.support.TransactionOperations;

@DataJpaTest
class MvAlertServiceTest {

    @Autowired
    MvAlertRuleRepository ruleRepo;

    @Autowired
    MvAlertRepository alertRepo;

    @Autowired
    MvManualSeriesRepository manualRepo;

    @Autowired
    MvObservationRepository obsRepo;

    private final MvStatsService stats = mock(MvStatsService.class);
    private final AppConfigService config = mock(AppConfigService.class);

    @BeforeEach
    void setUp() {
        when(config.resolveFredApiKey()).thenReturn("key");
    }

    /** The service as it runs on {@code day} (US date), with the thermometer reading {@code temperature}. */
    private MvAlertService on(String day, double temperature) {
        when(stats.temperature(any(), eq(MvAlertService.WINDOW), any(), anyBoolean()))
                .thenReturn(new MvStatsService.Temperature(
                        temperature, MvStatsService.level(temperature), List.of(), 5, 5, true, List.of()));
        Clock clock = Clock.fixed(LocalDate.parse(day).atTime(18, 0).toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
        return new MvAlertService(
                ruleRepo,
                alertRepo,
                manualRepo,
                new MvCalcService(obsRepo, manualRepo),
                stats,
                config,
                TransactionOperations.withoutTransaction(),
                clock);
    }

    private void observe(String code, String date, double value) {
        MvObservation o = new MvObservation();
        o.setSeriesCode(code);
        o.setObsDate(LocalDate.parse(date));
        o.setObsValue(value);
        o.setSource("MANUAL");
        o.setEstimate(false);
        o.setFetchedAt(LocalDateTime.now());
        obsRepo.save(o);
    }

    @Test
    void theBuiltInRulesAlertOnceAChangeIsConfirmedOnASecondDay() {
        on("2026-11-20", 83).evaluate(); // first run: records 昂贵 / ON, no alerts
        assertThat(alertRepo.count()).isZero();

        on("2026-11-23", 79).evaluate(); // inside both bands: nothing changes
        on("2026-11-24", 76).evaluate(); // out of both bands: pending
        assertThat(alertRepo.count()).isZero();

        on("2026-11-25", 76.5).evaluate(); // still out on a later day: confirmed
        List<MvAlert> alerts = alertRepo.findAllByOrderByIdDesc(org.springframework.data.domain.PageRequest.of(0, 10));
        assertThat(alerts).extracting(MvAlert::getAlertType).containsExactlyInAnyOrder("LEVEL_CHANGE", "THRESHOLD_OFF");
        assertThat(alerts).extracting(MvAlert::getTitle).contains("估值温度：昂贵 → 偏贵（76.50）", "估值温度 回到 76.50，解除「≥ 80」");
        assertThat(on("2026-11-25", 76.5).unreadCount()).isEqualTo(2);
    }

    @Test
    void anInconclusiveThermometerIsNotJudged() {
        MvAlertService service = on("2026-11-20", 83);
        service.evaluate();
        when(stats.temperature(any(), eq(MvAlertService.WINDOW), any(), anyBoolean()))
                .thenReturn(new MvStatsService.Temperature(40.0, null, List.of(), 2, 5, false, List.of()));
        service.evaluate();
        assertThat(ruleRepo.findAllByOrderByIdAsc().get(0).getPendingState()).isNull();
    }

    @Test
    void userRulesWatchAnySeriesAndCanBeEditedButBuiltInsCannotBeDeleted() {
        MvManualSeries m = new MvManualSeries();
        m.setCode("M_BUYBACK");
        m.setName("回购收益率");
        m.setUnit("%");
        manualRepo.save(m);
        observe("M_BUYBACK", "2026-09-30", 2.4);

        MvAlertRule rule = on("2026-11-20", 83).create("M_BUYBACK", "BELOW", 2.5, 0.1);
        on("2026-11-20", 83).evaluate();
        assertThat(ruleRepo.findById(rule.getId()).orElseThrow().getState()).isEqualTo("ON");

        observe("M_BUYBACK", "2026-10-31", 2.7);
        on("2026-11-21", 83).evaluate();
        on("2026-11-22", 83).evaluate();
        assertThat(alertRepo.findAll()).extracting(MvAlert::getTitle).containsExactly("回购收益率 回到 2.70%，解除「< 2.5」");

        MvAlertService.RuleView view = on("2026-11-22", 83).rules().stream()
                .filter(r -> r.id().equals(rule.getId()))
                .findFirst()
                .orElseThrow();
        assertThat(view.value()).isEqualTo(2.7);
        assertThat(view.name()).isEqualTo("回购收益率");

        MvAlertRule edited = on("2026-11-22", 83).update(rule.getId(), null, 3.0, null);
        assertThat(edited.getThreshold()).isEqualTo(3.0);
        assertThat(edited.getState()).isNull(); // starts afresh

        MvAlertService service = on("2026-11-22", 83);
        assertThatThrownBy(() -> service.create("NOPE", "ABOVE", 1.0, 0.0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.create("M_BUYBACK", "LEVEL_CHANGE", 1.0, 0.0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.create("M_BUYBACK", "ABOVE", 1.0, -1.0))
                .isInstanceOf(IllegalArgumentException.class);
        Long builtin = ruleRepo.findAllByOrderByIdAsc().get(0).getId();
        assertThatThrownBy(() -> service.delete(builtin)).isInstanceOf(IllegalArgumentException.class);
        service.delete(rule.getId());
        assertThat(ruleRepo.findById(rule.getId())).isEmpty();
    }
}
