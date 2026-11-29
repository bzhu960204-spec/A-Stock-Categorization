package com.stockcard.service.liquidity.qe;

import static com.stockcard.service.liquidity.LiquidityStatus.GREEN;
import static com.stockcard.service.liquidity.LiquidityStatus.NONE;
import static com.stockcard.service.liquidity.LiquidityStatus.RED;
import static com.stockcard.service.liquidity.LiquidityStatus.YELLOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.stockcard.repository.FedTextEventRepository;
import com.stockcard.service.liquidity.LiquidityStatus;
import com.stockcard.service.liquidity.qe.QeLikelihood.Group;
import com.stockcard.service.liquidity.qe.QeLikelihood.Level;
import com.stockcard.service.liquidity.qe.QeLikelihood.Signal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class QeLikelihoodTest {

    private static Signal p(String code, LiquidityStatus s) {
        return new Signal(code, QeLikelihood.GROUPS.getOrDefault(code, Group.FIN_STRESS), s, code + "（" + s + "）");
    }

    private static Signal i(String code, LiquidityStatus s) {
        return new Signal(code, Group.INTENT, s, code + "（" + s + "）");
    }

    @Test
    void highNeedsTwoRedPressureGroupsOrARedPressureGroupWithARedIntentGroupOrARedTextSignal() {
        assertThat(QeLikelihood.assess(List.of(p("VIX", RED), p("SOFR_IORB", RED)), false)
                        .level())
                .isEqualTo(Level.HIGH);
        assertThat(QeLikelihood.assess(List.of(p("VIX", RED), i("CUT_PRICING", RED), i("FFTR_HIGH", YELLOW)), false)
                        .level())
                .isEqualTo(Level.HIGH);
        assertThat(QeLikelihood.assess(List.of(i("TEXT_SIGNAL", RED)), false).level())
                .isEqualTo(Level.HIGH);
    }

    @Test
    void correlatedIndicatorsInOneGroupCountOnce() {
        // L-D3: four stress gauges red at once used to read HIGH; they are one financial-stress signal.
        assertThat(QeLikelihood.assess(
                                List.of(p("STLFSI4", RED), p("NFCI", RED), p("VIX", RED), p("HY_OAS", RED)), false)
                        .level())
                .isEqualTo(Level.MEDIUM);
        // the reserve ratio and both repo spreads are one funding signal
        assertThat(QeLikelihood.assess(
                                List.of(p("SOFR_IORB", RED), p("SOFR99_IORB", RED), p("LIQ_RATIO", YELLOW)), false)
                        .level())
                .isEqualTo(Level.MEDIUM);
        // three yellows in one group are still one yellow group: not enough for MEDIUM
        assertThat(QeLikelihood.assess(List.of(p("STLFSI4", YELLOW), p("NFCI", YELLOW), p("VIX", YELLOW)), false)
                        .level())
                .isEqualTo(Level.LOW);
    }

    @Test
    void mediumBranches() {
        assertThat(QeLikelihood.assess(List.of(p("VIX", RED)), false).level()).isEqualTo(Level.MEDIUM);
        assertThat(QeLikelihood.assess(List.of(p("VIX", YELLOW), p("SOFR_IORB", YELLOW)), false)
                        .level())
                .isEqualTo(Level.MEDIUM); // two pressure groups at yellow
        assertThat(QeLikelihood.assess(List.of(i("CUT_PRICING", RED), i("RATE_CHANGE_6M", YELLOW)), false)
                        .level())
                .isEqualTo(Level.MEDIUM);
    }

    @Test
    void aLoneRedIntentIndicatorIsOnlyAYellowIntentGroup() {
        // FFTR at the zero bound is red for years; on its own it must not keep the likelihood at MEDIUM.
        QeLikelihood.Result r = QeLikelihood.assess(List.of(i("FFTR_HIGH", RED), p("VIX", GREEN)), false);
        assertThat(r.level()).isEqualTo(Level.LOW);
        assertThat(r.groups())
                .filteredOn(g -> g.group() == Group.INTENT)
                .singleElement()
                .satisfies(g -> assertThat(g.status()).isEqualTo(YELLOW));
        // ...and so it no longer turns one red pressure group into HIGH
        assertThat(QeLikelihood.assess(List.of(i("FFTR_HIGH", RED), p("VIX", RED)), false)
                        .level())
                .isEqualTo(Level.MEDIUM);
    }

    @Test
    void lowWhenNothingStandsOutAndNoneIsNeverCounted() {
        assertThat(QeLikelihood.assess(List.of(p("VIX", YELLOW), i("CUT_PRICING", YELLOW)), false)
                        .level())
                .isEqualTo(Level.LOW);
        assertThat(QeLikelihood.assess(
                                List.of(p("VIX", NONE), p("NFCI", NONE), p("SAHM", NONE), p("SOFR_IORB", GREEN)), false)
                        .level())
                .isEqualTo(Level.LOW);
        assertThat(QeLikelihood.assess(List.of(p("VIX", NONE)), false).groups())
                .filteredOn(g -> g.group() == Group.FIN_STRESS)
                .singleElement()
                .satisfies(g -> assertThat(g.status()).isEqualTo(NONE));
    }

    @Test
    void reasonsAreGroupedAndMentionAMissingFredKey() {
        QeLikelihood.Result r =
                QeLikelihood.assess(List.of(p("VIX", YELLOW), p("SOFR_IORB", RED), p("NFCI", GREEN)), true);

        assertThat(r.reasons()).containsExactly("金融压力（黄）：VIX（YELLOW）", "资金面（红）：SOFR_IORB（RED）", "缺少 FRED 数据，部分指标未计入");
        assertThat(r.groups()).extracting(QeLikelihood.GroupState::status).containsExactly(YELLOW, RED, NONE, NONE);
    }

    @Test
    void everyRadarIndicatorHasAGroup() {
        for (String code : QeRadarService.PRESSURE)
            assertThat(QeLikelihood.GROUPS.get(code)).isNotNull().matches(Group::pressure);
        for (String code : QeRadarService.INTENT)
            assertThat(QeLikelihood.GROUPS.get(code)).isEqualTo(Group.INTENT);
    }

    @Test
    void nextStepHints() {
        Signal vixRed = p("VIX", RED);
        assertThat(QeLikelihood.nextSteps(1, Map.of("SOFR_IORB", RED), List.of()))
                .containsExactly("L2：加大短债购买（技术性补准备金）");
        assertThat(QeLikelihood.nextSteps(3, Map.of("SOFR_IORB", RED), List.of()))
                .containsExactly("维持现状"); // already above L2
        assertThat(QeLikelihood.nextSteps(1, Map.of("VIX", RED), List.of(vixRed)))
                .containsExactly("L3：启用紧急工具（SRF / 贴现窗口 / 互换）");
        assertThat(QeLikelihood.nextSteps(1, Map.of("FFTR_HIGH", RED, "SAHM", RED), List.of()))
                .containsExactly("L4：QE（利率空间耗尽）");
        assertThat(QeLikelihood.nextSteps(1, Map.of("FFTR_HIGH", RED), List.of()))
                .containsExactly("维持现状");
        assertThat(QeLikelihood.nextSteps(1, Map.of(), List.of())).containsExactly("维持现状");
    }

    // ---- the text signal ----

    private static FedTextEventRepository.Summary text(String date, String type, String categories) {
        FedTextEventRepository.Summary s = mock(FedTextEventRepository.Summary.class);
        when(s.getId()).thenReturn(1L);
        when(s.getDocDate()).thenReturn(LocalDate.parse(date));
        when(s.getDocType()).thenReturn(type);
        when(s.getCategories()).thenReturn(categories);
        when(s.getTitle()).thenReturn("t");
        return s;
    }

    @Test
    void theTextSignalLooksAtTheLast60DaysAndNeverAtMinutes() {
        LocalDate t = LocalDate.of(2026, 11, 22);
        List<FedTextEventRepository.Summary> texts = List.of(
                text("2026-11-18", "MINUTES", "QE_PURCHASE"), // minutes only recap: ignored
                text("2026-10-28", "IMPL_NOTE", "RMP"),
                text("2026-09-01", "STATEMENT", "QE_PURCHASE")); // 82 days ago: outside the window

        QeRadarService.TextSignal signal = QeAssessmentService.textSignal(texts, t);

        assertThat(signal.status()).isEqualTo(YELLOW);
        assertThat(signal.categories()).containsExactly("RMP");
        assertThat(QeAssessmentService.textSignal(List.of(texts.get(0)), t).status())
                .isEqualTo(NONE);
        assertThat(QeAssessmentService.textSignal(List.of(text("2026-11-01", "STATEMENT", "")), t)
                        .status())
                .isEqualTo(GREEN);
        assertThat(QeAssessmentService.textSignal(List.of(text("2026-11-01", "STATEMENT", "QE_PURCHASE,CUT")), t)
                        .status())
                .isEqualTo(RED);
        // evaluating a past week only sees the texts published by then
        assertThat(QeAssessmentService.textSignal(texts, LocalDate.of(2026, 10, 1))
                        .status())
                .isEqualTo(RED);
    }

    @Test
    void theTextSignalQuotesTheSentenceThatSetItsColourFromTheNewestDocumentCarryingIt() {
        FedTextEventRepository.Summary rmp = text("2026-11-10", "IMPL_NOTE", "RMP");
        when(rmp.getHits())
                .thenReturn(
                        "[{\"category\":\"RMP\",\"sentence\":\"Increase holdings through purchases of Treasury bills.\"}]");
        FedTextEventRepository.Summary dissent = text("2026-11-15", "STATEMENT", "DISSENT_TIGHTEN");

        QeRadarService.TextSignal signal =
                QeAssessmentService.textSignal(List.of(dissent, rmp), LocalDate.of(2026, 11, 22));

        assertThat(signal.status()).isEqualTo(YELLOW);
        assertThat(signal.doc()).isSameAs(rmp); // not the newer dissent-only statement
        assertThat(signal.sentence()).isEqualTo("Increase holdings through purchases of Treasury bills.");
        assertThat(QeAssessmentService.hitSentence(rmp, java.util.Set.of("QE_PURCHASE")))
                .isNull();
    }

    @Test
    void anAnnouncedPurchaseProgrammeIsFlaggedFor45DaysAndEmergencyToolsFor14_withoutChangingTheLevel() {
        List<FedTextEventRepository.Summary> texts = List.of(text("2020-03-23", "STATEMENT", "QE_PURCHASE,EMERGENCY"));

        QeRadarService.Announced a = QeAssessmentService.announced(texts, LocalDate.of(2020, 4, 20), 2);
        assertThat(a.level()).isEqualTo(4);
        assertThat(a.docDate()).isEqualTo(LocalDate.of(2020, 3, 23));
        assertThat(QeAssessmentService.announced(texts, LocalDate.of(2020, 4, 20), 4))
                .isNull(); // the data has caught up
        assertThat(QeAssessmentService.announced(texts, LocalDate.of(2020, 5, 20), 2))
                .isNull(); // too old
        assertThat(QeAssessmentService.announced(
                                List.of(text("2023-03-12", "OTHER", "EMERGENCY")), LocalDate.of(2023, 3, 20), 1)
                        .level())
                .isEqualTo(3);
        assertThat(QeAssessmentService.announced(
                        List.of(text("2023-03-12", "OTHER", "EMERGENCY")), LocalDate.of(2023, 4, 20), 1))
                .isNull();
    }
}
