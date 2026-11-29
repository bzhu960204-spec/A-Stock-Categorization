package com.stockcard.service.liquidity.qe;

import com.stockcard.repository.FedTextEventRepository;
import com.stockcard.service.AppConfigService;
import com.stockcard.service.common.SeriesPoint;
import com.stockcard.service.liquidity.LiquidityCalcService;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Set;
import java.util.TreeMap;
import org.springframework.stereotype.Component;

/** Loads what the radar works on: every indicator from 2007 and the newest Fed texts (split out of QeRadarService, L-B6). */
@Component
class QeRadarData {

    private static final LocalDate TEXTS_FROM = LocalDate.of(1990, 1, 1);

    /** Everything up to one date: the series, the same indexed by date, the texts (newest first) and the stage-engine inputs. */
    record Data(
            Map<String, List<SeriesPoint>> series,
            Map<String, NavigableMap<LocalDate, Double>> byDate,
            List<FedTextEventRepository.Summary> texts,
            QeStageEngine.Inputs inputs) {}

    private final LiquidityCalcService calc;
    private final FedTextEventRepository textRepo;
    private final AppConfigService config;

    QeRadarData(LiquidityCalcService calc, FedTextEventRepository textRepo, AppConfigService config) {
        this.calc = calc;
        this.textRepo = textRepo;
        this.config = config;
    }

    Data load(LocalDate to) {
        Set<String> codes = new LinkedHashSet<>();
        codes.addAll(QeRadarService.PRESSURE);
        codes.addAll(QeRadarService.INTENT);
        codes.addAll(QeRadarService.ACTION);
        Map<String, List<SeriesPoint>> series = calc.getSeries(codes, QeRadarService.HISTORY_START, to);
        Map<String, NavigableMap<LocalDate, Double>> byDate = new HashMap<>();
        series.forEach((code, points) -> {
            TreeMap<LocalDate, Double> m = new TreeMap<>();
            points.forEach(p -> m.put(p.date(), p.value()));
            byDate.put(code, m);
        });
        // Every text up to the date, by date range (L-D8): a "newest N" page would silently drop the early texts once N
        // is exceeded.
        // Copied out of the Spring Data projection proxies, whose getters are slow when the back-test reads them
        // thousands of times.
        List<FedTextEventRepository.Summary> texts =
                textRepo.findByDocDateBetweenOrderByDocDateDescIdDesc(TEXTS_FROM, to).stream()
                        .<FedTextEventRepository.Summary>map(TextRow::of)
                        .toList();
        return new Data(series, byDate, texts, QeStageEngine.Inputs.of(series));
    }

    /** A plain copy of a text summary. */
    record TextRow(
            Long getId,
            LocalDate getDocDate,
            String getTitle,
            String getUrl,
            String getDocType,
            String getCategories,
            double getStance,
            String getDirectiveChanges,
            String getHits)
            implements FedTextEventRepository.Summary {
        static TextRow of(FedTextEventRepository.Summary s) {
            return new TextRow(
                    s.getId(),
                    s.getDocDate(),
                    s.getTitle(),
                    s.getUrl(),
                    s.getDocType(),
                    s.getCategories(),
                    s.getStance(),
                    s.getDirectiveChanges(),
                    s.getHits());
        }
    }

    boolean fredConfigured() {
        return !config.resolveFredApiKey().isBlank();
    }

    /** The IORB / FFTR cross-check (L-D7), null when consistent. */
    String iorbWarning(LocalDate today) {
        return calc.iorbWarning(today);
    }
}
