package com.stockcard.service.marketvaluation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.junit.jupiter.api.Test;

class ShillerClientTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 28);

    /** Mimics ie_data.xls: title rows, a header row starting with "Date", then one row per month (decimal-year dates). */
    private static byte[] workbook(int months, boolean withTrailingBlanks) throws IOException {
        try (HSSFWorkbook wb = new HSSFWorkbook();
                ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            wb.createSheet("Disclaimer");
            Sheet s = wb.createSheet("Data");
            s.createRow(1).createCell(0).setCellValue("Stock Market Data Used in \"Irrational Exuberance\"");
            Row header = s.createRow(7);
            String[] names = {
                "Date",
                "P",
                "D",
                "E",
                "CPI",
                "Fraction",
                "Rate GS10",
                "Price",
                "Dividend",
                "Price",
                "Earnings",
                "Earnings",
                "CAPE"
            };
            for (int c = 0; c < names.length; c++) header.createCell(c).setCellValue(names[c]);
            YearMonth ym = YearMonth.of(1871, 1);
            for (int i = 0; i < months; i++, ym = ym.plusMonths(1)) {
                Row r = s.createRow(8 + i);
                r.createCell(0).setCellValue(ym.getYear() + ym.getMonthValue() / 100.0);
                r.createCell(1).setCellValue(100);
                boolean last = i == months - 1;
                if (!(withTrailingBlanks && last)) {
                    r.createCell(2).setCellValue(2);
                    r.createCell(3).setCellValue(5);
                }
                if (i >= 120) r.createCell(12).setCellValue(20);
                else r.createCell(12).setCellValue("NA");
            }
            s.createRow(8 + months).createCell(1).setCellValue("Nov price is Nov 12th close");
            wb.write(out);
            return out.toByteArray();
        }
    }

    @Test
    void parsesCapePeYieldAndEpsWithMultplDateConventions() throws IOException {
        // 1871-01 .. 1871-01 + 1199 months; CAPE only from the 121st month (Shiller writes "NA" before ten years of
        // earnings exist)
        Map<String, List<MvPoint>> out = ShillerClient.parse(workbook(1200, true), TODAY);

        List<MvPoint> cape = out.get("SH_CAPE");
        assertThat(cape).hasSize(1080);
        assertThat(cape.get(0).date()).isEqualTo(LocalDate.of(1881, 1, 1));
        assertThat(out.get("SH_PE").get(0).value()).isCloseTo(20.0, within(1e-9));
        assertThat(out.get("SH_DY").get(0).date()).isEqualTo(LocalDate.of(1871, 1, 31));
        assertThat(out.get("SH_DY").get(0).value()).isCloseTo(2.0, within(1e-9));
        assertThat(out.get("SH_EPS")).hasSize(1199); // the last month has no earnings yet
    }

    @Test
    void decimalYearsAreReadAsMonths() {
        assertThat(ShillerClient.month(2026.1)).isEqualTo(YearMonth.of(2026, 10));
        assertThat(ShillerClient.month(2026.01)).isEqualTo(YearMonth.of(2026, 1));
        assertThat(ShillerClient.month(2026.12)).isEqualTo(YearMonth.of(2026, 12));
        assertThat(ShillerClient.month(null)).isNull();
    }

    @Test
    void aTruncatedSheetIsRejectedInsteadOfWritingPartialHistory() throws IOException {
        byte[] small = workbook(200, false);

        assertThatThrownBy(() -> ShillerClient.parse(small, TODAY)).hasMessageContaining("有效行数过少");
    }

    @Test
    void theVersionedDownloadLinkIsFoundOnTheLandingPage() {
        String html =
                "<a href=\"//img1.wsimg.com/blobby/go/abc/downloads/def/ie_data.xls?ver=1794837439406\">US Stock Markets</a>"
                        + "<a href=\"//img1.wsimg.com/blobby/go/abc/downloads/xyz/Fig3-1%20(1).xls?ver=1\">Fig</a>";

        URI link = ShillerClient.findDataLink(html, URI.create("https://shillerdata.com/"));

        assertThat(link.toString())
                .isEqualTo("https://img1.wsimg.com/blobby/go/abc/downloads/def/ie_data.xls?ver=1794837439406");
        assertThatThrownBy(() -> ShillerClient.findDataLink("<html></html>", URI.create("https://shillerdata.com/")))
                .hasMessageContaining("ie_data.xls");
    }
}
