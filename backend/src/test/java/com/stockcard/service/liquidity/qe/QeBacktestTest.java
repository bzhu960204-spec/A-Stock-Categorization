package com.stockcard.service.liquidity.qe;

import static org.assertj.core.api.Assertions.assertThat;

import com.stockcard.repository.FedTextEventRepository;
import com.stockcard.service.common.SeriesPoint;
import com.stockcard.service.liquidity.LiquidityThresholdService;
import com.stockcard.service.liquidity.ThresholdRule;
import com.stockcard.service.liquidity.qe.QeLikelihood.Level;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Back-test of the stage engine and the likelihood over the 7 historical episodes (L-D3, test checklist of stage 4), on the real radar
 * inputs around each episode exported from the database ({@code liquidity/qe/episodes-*.csv}) and the default thresholds. A change of
 * the engine, the grouping or a default threshold that moves any of these results shows up here.
 */
class QeBacktestTest {

    private static QeRadarData.Data data;
    private static final Map<String, ThresholdRule> RULES = LiquidityThresholdService.defaultRules();
    private static final QeBacktest BACKTEST = new QeBacktest(new QeAssessmentService());

    @BeforeAll
    static void load() throws IOException {
        Map<String, List<SeriesPoint>> series = new HashMap<>();
        for (String line : lines("episodes-series.csv")) {
            String[] f = line.split(",");
            series.computeIfAbsent(f[0], k -> new ArrayList<>())
                    .add(new SeriesPoint(LocalDate.parse(f[1]), Double.parseDouble(f[2])));
        }
        series.values().forEach(points -> points.sort(Comparator.comparing(SeriesPoint::date)));
        Map<String, NavigableMap<LocalDate, Double>> byDate = new HashMap<>();
        series.forEach((code, points) -> {
            TreeMap<LocalDate, Double> m = new TreeMap<>();
            points.forEach(p -> m.put(p.date(), p.value()));
            byDate.put(code, m);
        });
        List<FedTextEventRepository.Summary> texts = new ArrayList<>();
        long id = 0;
        for (String line : lines("episodes-texts.csv")) {
            String[] f = line.split(",", -1);
            texts.add(new QeRadarData.TextRow(
                    ++id, LocalDate.parse(f[0]), "t", "u", f[1], f[2].replace(';', ','), 0, null, null));
        }
        texts.sort(Comparator.comparing(FedTextEventRepository.Summary::getDocDate)
                .reversed()); // newest first, as the repository returns
        data = new QeRadarData.Data(series, byDate, texts, QeStageEngine.Inputs.of(series));
    }

    private static List<String> lines(String file) throws IOException {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(
                Objects.requireNonNull(QeBacktestTest.class.getResourceAsStream("/liquidity/qe/" + file)),
                StandardCharsets.UTF_8))) {
            return r.lines().filter(l -> !l.isBlank() && !l.startsWith("#")).toList();
        }
    }

    /** id, highest likelihood in the 180 days before, lead days to the expected level (null = missed), highest stage afterwards. */
    static Stream<Arguments> episodes() {
        return Stream.of(
                Arguments.of("QE1_2008", Level.HIGH, 180L, 4),
                Arguments.of("QE2_2010", Level.HIGH, 180L, 4),
                Arguments.of(
                        "QE3_2012",
                        Level.LOW,
                        null,
                        4), // no stress in 2012: QE3 answered unemployment, the radar cannot see it
                Arguments.of("REPO_2019", Level.MEDIUM, 180L, 3),
                Arguments.of("COVID_2020", Level.HIGH, 17L, 4),
                Arguments.of("SVB_2023", Level.MEDIUM, 180L, 3), // L3 without L4: rescue, not QE
                Arguments.of("RMP_2025", Level.MEDIUM, 125L, 3)); // reaches L2; one year-end SRF spell also reads L3
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("episodes")
    void replaysEachEpisodeAsMeasured(String id, Level maxLikelihood, Long leadDays, int maxStage) {
        QeEpisodes.Episode ep = QeEpisodes.find(id).orElseThrow();

        QeBacktest.EpisodeResult r = BACKTEST.episode(ep, data, LocalDate.of(2026, 11, 28), RULES, true);

        assertThat(r.maxLikelihood()).isEqualTo(maxLikelihood);
        assertThat(r.leadDays()).isEqualTo(leadDays);
        assertThat(r.likelihoodHit()).isEqualTo(leadDays != null);
        assertThat(r.maxStage()).isEqualTo(maxStage);
        assertThat(r.stageHit())
                .as("stage engine reaches the expected rung (and below 4 never L4)")
                .isTrue();
    }
}
