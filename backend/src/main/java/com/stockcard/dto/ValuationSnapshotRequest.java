package com.stockcard.dto;

import com.stockcard.entity.ValuationSnapshot;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import org.jspecify.annotations.Nullable;

/**
 * Editable valuation snapshot fields for create/update (same constraints as the entity). {@code id} / {@code
 * createdAt} are server-managed; unknown JSON properties sent by the client are ignored. Metrics are {@code null}
 * when not provided.
 */
public record ValuationSnapshotRequest(
        @NotBlank @Size(max = 20) String ticker,
        @NotBlank @Size(max = 100) String companyName,
        @NotNull LocalDate snapshotDate,
        @Nullable Double pe,
        @Nullable Double ps,
        @Nullable Double ntmPe,
        @Nullable Double ntmPs,
        @Nullable Double grossMargin,
        @Nullable Double grossMarginQ1,
        @Nullable Double grossMarginQ2,
        @Nullable Double grossMarginQ3,
        @Nullable Double grossMarginQ4,
        @Nullable Double netMargin,
        @Nullable Double nonGaapNetMargin,
        @Nullable Double netMarginQ1,
        @Nullable Double netMarginQ2,
        @Nullable Double netMarginQ3,
        @Nullable Double netMarginQ4,
        @Nullable Double fcfMultiple,
        @Nullable Double fwdFcfMultiple,
        @Nullable Double ttmRoicY1,
        @Nullable Double ttmRoicY2,
        @Nullable Double ttmRoicY3,
        @Nullable Double ttmRoicY4,
        @Size(max = 500) @Nullable String notes) {

    public ValuationSnapshot toEntity() {
        ValuationSnapshot v = new ValuationSnapshot();
        v.setTicker(ticker);
        v.setCompanyName(companyName);
        v.setSnapshotDate(snapshotDate);
        v.setPe(pe);
        v.setPs(ps);
        v.setNtmPe(ntmPe);
        v.setNtmPs(ntmPs);
        v.setGrossMargin(grossMargin);
        v.setGrossMarginQ1(grossMarginQ1);
        v.setGrossMarginQ2(grossMarginQ2);
        v.setGrossMarginQ3(grossMarginQ3);
        v.setGrossMarginQ4(grossMarginQ4);
        v.setNetMargin(netMargin);
        v.setNonGaapNetMargin(nonGaapNetMargin);
        v.setNetMarginQ1(netMarginQ1);
        v.setNetMarginQ2(netMarginQ2);
        v.setNetMarginQ3(netMarginQ3);
        v.setNetMarginQ4(netMarginQ4);
        v.setFcfMultiple(fcfMultiple);
        v.setFwdFcfMultiple(fwdFcfMultiple);
        v.setTtmRoicY1(ttmRoicY1);
        v.setTtmRoicY2(ttmRoicY2);
        v.setTtmRoicY3(ttmRoicY3);
        v.setTtmRoicY4(ttmRoicY4);
        v.setNotes(notes);
        return v;
    }
}
