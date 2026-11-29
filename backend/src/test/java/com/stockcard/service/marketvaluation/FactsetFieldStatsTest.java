package com.stockcard.service.marketvaluation;

import static org.assertj.core.api.Assertions.assertThat;

import com.stockcard.entity.MvFactsetReport;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class FactsetFieldStatsTest {

    private static MvFactsetReport week(String friday, String missing) {
        MvFactsetReport r = new MvFactsetReport();
        r.setWeekFriday(LocalDate.parse(friday));
        r.setReportDate(LocalDate.parse(friday));
        r.setStatus("PARSED");
        r.setMissingFields(missing);
        return r;
    }

    private static FactsetFieldStats.FieldStat stat(List<FactsetFieldStats.FieldStat> stats, String code) {
        return stats.stream().filter(s -> s.code().equals(code)).findFirst().orElseThrow();
    }

    @Test
    void missStreaksCountTheNewestWeeksAndOnlyLongEnoughStreaksAlert() {
        List<MvFactsetReport> newestFirst = new ArrayList<>();
        newestFirst.add(week("2026-11-20", "FS_TTM_PE,FS_BEAT_EPS"));
        newestFirst.add(week("2026-11-13", "FS_TTM_PE,FS_BEAT_EPS"));
        newestFirst.add(week("2026-11-06", "FS_TTM_PE,FS_BEAT_EPS"));
        newestFirst.add(week("2026-10-30", "FS_TTM_PE,FS_BEAT_EPS"));
        newestFirst.add(week("2026-10-23", "FS_REV_G_Q"));
        newestFirst.add(week("2026-10-16", null));

        List<FactsetFieldStats.FieldStat> stats = FactsetFieldStats.of(newestFirst);

        FactsetFieldStats.FieldStat ttm = stat(stats, "FS_TTM_PE");
        assertThat(ttm.hits()).isEqualTo(2);
        assertThat(ttm.weeks()).isEqualTo(6);
        assertThat(ttm.missStreak()).isEqualTo(4);
        assertThat(ttm.lastHit()).isEqualTo(LocalDate.of(2026, 10, 23));
        assertThat(ttm.alert()).isTrue();
        assertThat(stat(stats, "FS_BEAT_EPS").alert())
                .as("seasonal: off-season weeks are expected")
                .isFalse();
        assertThat(stat(stats, "FS_REV_G_Q").missStreak())
                .as("an old miss is not a streak")
                .isZero();
        assertThat(stat(stats, "FS_FWD_PE").hits()).isEqualTo(6);
    }
}
