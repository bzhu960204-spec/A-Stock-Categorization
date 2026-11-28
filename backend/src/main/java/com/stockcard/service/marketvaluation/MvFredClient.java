package com.stockcard.service.marketvaluation;

import com.stockcard.service.common.FredApi;
import com.stockcard.service.common.SeriesPoint;
import com.stockcard.service.common.ThrottledHttp;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** FRED: GDP, Z.1 equity market values, corporate profits and the 10-year yields (design §3.1.5, §4.5). Needs the shared free key. */
@Component
public class MvFredClient implements MvSourceClient {

    /** {@code stockSeries}: Z.1 levels are dated the first day of the quarter but hold the quarter-end stock, so they move to quarter end. */
    private record Spec(String code, String fredId, boolean stockSeries) {}

    private static final List<Spec> SPECS = List.of(
            new Spec("GDP", "GDP", false),
            new Spec("EQ_NONFIN", "NCBEILQ027S", true),
            new Spec("EQ_FIN", "FBCELLQ027S", true),
            new Spec("NW_NONFIN", "TNWMVBSNNCB", true),
            new Spec("CP_AFTER_TAX", "CPATAX", false),
            new Spec("UST10Y", "DGS10", false),
            new Spec("TIPS10Y", "DFII10", false),
            new Spec("PX_SPX_FRED", "SP500", false),
            new Spec("VIX_FRED", "VIXCLS", false));

    private final FredApi fred;

    public MvFredClient(FredApi fred) {
        this.fred = fred;
    }

    @Override
    public MvSource source() {
        return MvSource.FRED;
    }

    @Override
    public Map<String, List<MvPoint>> fetch(LocalDate from, LocalDate to, FetchMode mode) {
        return fetchDetailed(from, to, mode, SyncProgress.NONE).points();
    }

    /** A series FRED rejects (e.g. an ID that does not exist) is reported as a warning and does not stop the others. */
    @Override
    public MvFetchResult fetchDetailed(LocalDate from, LocalDate to, FetchMode mode, SyncProgress progress) {
        String key = fred.requireKey();
        Map<String, List<MvPoint>> out = new LinkedHashMap<>();
        List<String> warnings = new ArrayList<>();
        for (int i = 0; i < SPECS.size(); i++) {
            Spec spec = SPECS.get(i);
            progress.onStep(i + 1, SPECS.size(), spec.fredId());
            try {
                out.put(spec.code(), toPoints(fred.observations(key, spec.fredId(), from, to), spec.stockSeries()));
            } catch (RuntimeException e) {
                warnings.add(spec.fredId() + ": " + ThrottledHttp.redact(e.getMessage()));
            }
        }
        if (out.isEmpty()) throw new IllegalStateException("FRED 全部序列失败：" + String.join("；", warnings));
        return new MvFetchResult(out, warnings);
    }

    static List<MvPoint> toPoints(List<SeriesPoint> parsed, boolean stockSeries) {
        List<MvPoint> out = new ArrayList<>(parsed.size());
        for (SeriesPoint p : parsed) {
            LocalDate date = stockSeries ? p.date().plusMonths(3).minusDays(1) : p.date();
            out.add(new MvPoint(date, p.value(), false));
        }
        return out;
    }
}
