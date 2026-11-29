package com.stockcard.service.liquidity;

import com.stockcard.service.common.FredApi;
import com.stockcard.service.common.SeriesPoint;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** FRED (St. Louis Fed) API: IORB/IOER, reserves, bank and Fed assets, credit spread, stress and policy series (design §4.2). Needs a free key. */
@Component
public class FredClient implements LiquiditySourceClient {

    private static final LocalDate IOER_LAST_DAY = LocalDate.of(2021, 7, 28);
    private static final LocalDate IORB_FIRST_DAY = LocalDate.of(2021, 7, 29);

    /** One FRED series feeding one of our series; IOER and IORB are two FRED series merged into IORB. */
    private record Spec(String code, String fredId, LocalDate firstDay, LocalDate lastDay) {
        Spec(String code, String fredId) {
            this(code, fredId, null, null);
        }
    }

    private static final List<Spec> SPECS = List.of(
            new Spec("IORB", "IOER", null, IOER_LAST_DAY),
            new Spec("IORB", "IORB", IORB_FIRST_DAY, null),
            new Spec("RESERVES", "WRESBAL"),
            new Spec("BANK_ASSETS", "TLAACBW027SBOG"),
            new Spec("FED_ASSETS", "WALCL"),
            new Spec("HY_OAS", "BAMLH0A0HYM2"),
            new Spec("STLFSI4", "STLFSI4"),
            new Spec("NFCI", "NFCI"),
            new Spec("VIX", "VIXCLS"),
            new Spec("SAHM", "SAHMREALTIME"),
            new Spec("UST2Y", "DGS2"),
            new Spec("PRIMARY_CREDIT", "WLCFLPCL"),
            new Spec("CB_SWAPS", "SWPT"),
            new Spec("FED_REPO", "WORAL"),
            new Spec("TGA_WED", "WTREGEN"),
            new Spec("RRP_WED", "WLRRAOL"));

    private final FredApi fred;

    public FredClient(FredApi fred) {
        this.fred = fred;
    }

    @Override
    public LiquiditySource source() {
        return LiquiditySource.FRED;
    }

    @Override
    public Map<String, List<SeriesPoint>> fetch(LocalDate from, LocalDate to) {
        return fetch(from, to, SyncProgress.NONE);
    }

    @Override
    public Map<String, List<SeriesPoint>> fetch(LocalDate from, LocalDate to, SyncProgress progress) {
        String key = fred.requireKey();
        SeriesParsing.Collector all = new SeriesParsing.Collector();
        for (int i = 0; i < SPECS.size(); i++) {
            Spec spec = SPECS.get(i);
            LocalDate start = spec.firstDay() != null && spec.firstDay().isAfter(from) ? spec.firstDay() : from;
            LocalDate end = spec.lastDay() != null && spec.lastDay().isBefore(to) ? spec.lastDay() : to;
            if (start.isAfter(end)) continue;

            progress.onStep(i + 1, SPECS.size(), spec.fredId());
            for (SeriesPoint p : fred.observations(key, spec.fredId(), start, end))
                all.put(spec.code(), p.date(), p.value());
        }
        return all.build();
    }
}
