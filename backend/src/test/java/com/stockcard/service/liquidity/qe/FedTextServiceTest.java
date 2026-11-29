package com.stockcard.service.liquidity.qe;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.stockcard.entity.FedTextEvent;
import com.stockcard.entity.QeRadarAlert;
import com.stockcard.repository.FedTextEventRepository;
import com.stockcard.repository.QeRadarAlertRepository;
import com.stockcard.repository.QeRadarStateRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import tools.jackson.databind.ObjectMapper;

@DataJpaTest
class FedTextServiceTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-22T10:00:00Z"), ZoneOffset.UTC);
    private static final String PREFIX = FedTextClient.ALLOWED_PREFIX + "monetary";
    private static final String QUIET =
            "The Committee decided to maintain the target range for the federal funds rate.";

    @Autowired
    FedTextEventRepository repo;

    @Autowired
    QeRadarAlertRepository alertRepo;

    @Autowired
    QeRadarStateRepository stateRepo;

    private final FedTextClient client = mock(FedTextClient.class);

    private FedTextService service() {
        return new FedTextService(client, repo, alertRepo, stateRepo, new ObjectMapper(), CLOCK);
    }

    private static FedDocument doc(String id, String date, FedDocType type, String body) {
        return new FedDocument(PREFIX + id + ".htm", LocalDate.parse(date), "Title " + id, type, body);
    }

    private void returning(FedDocument... docs) {
        when(client.fetch(anySet(), anyBoolean())).thenReturn(List.of(docs));
    }

    @Test
    void storesNewDocumentsWithTheirClassificationAndSkipsStoredUrls() {
        FedDocument first = doc("20260101a", "2026-01-01", FedDocType.STATEMENT, QUIET);
        returning(first);
        assertThat(service().sync(false)).isEqualTo(1);

        returning(first, doc("20261028a1", "2026-10-28", FedDocType.IMPL_NOTE, FedFixtures.body("20261028a1")));
        assertThat(service().sync(false)).isEqualTo(1); // the first one is already stored

        FedTextEvent note = repo.findAll().stream()
                .filter(e -> e.getDocType().equals("IMPL_NOTE"))
                .findFirst()
                .orElseThrow();
        assertThat(note.getCategories()).isEqualTo("RMP");
        assertThat(note.getStance()).isEqualTo(2.0);
        assertThat(note.getDirective()).contains("Treasury bills");
        assertThat(note.getHits()).contains("\"category\":\"RMP\"");
        assertThat(repo.count()).isEqualTo(2);
    }

    @Test
    void theFirstRunBackfillsWithoutRaisingAlertsAndAsksForTheHistoricalPages() {
        returning(doc("20261028a1", "2026-10-28", FedDocType.IMPL_NOTE, FedFixtures.body("20261028a1")));

        service().sync(false);

        verify(client).fetch(anySet(), org.mockito.ArgumentMatchers.eq(true)); // empty table -> history included
        assertThat(repo.count()).isEqualTo(1);
        assertThat(alertRepo.count()).isZero();
    }

    @Test
    void recentNotableDocumentsRaiseATextAlertButOldOnesAndMinutesDoNot() {
        returning(doc("20260101a", "2026-01-01", FedDocType.STATEMENT, QUIET));
        service().sync(false); // non-empty table from here on

        String rmp = FedFixtures.body("20261028a1");
        returning(
                doc("20260301a", "2026-03-01", FedDocType.STATEMENT, rmp), // 266 days old
                doc("20261118a", "2026-11-18", FedDocType.MINUTES, rmp), // minutes never alert
                doc("20261028a1", "2026-10-28", FedDocType.IMPL_NOTE, rmp)); // 25 days old
        service().sync(false);

        List<QeRadarAlert> alerts = alertRepo.findAll();
        assertThat(alerts).hasSize(1);
        assertThat(alerts.get(0).getAlertType()).isEqualTo("TEXT_HIT");
        assertThat(alerts.get(0).getRefDate()).isEqualTo(LocalDate.of(2026, 10, 28));
        assertThat(alerts.get(0).getTitle()).contains("购买短债");
        assertThat(alerts.get(0).isAcknowledged()).isFalse();
        assertThat(repo.findAll().stream()
                        .filter(e -> e.getDocType().equals("MINUTES"))
                        .findFirst()
                        .orElseThrow()
                        .getStance())
                .isZero();
    }

    @Test
    void aChangedImplementationNoteInstructionIsRecordedAndAlerted() {
        returning(doc("20251210a1", "2025-12-10", FedDocType.IMPL_NOTE, FedFixtures.body("20251210a1")));
        service().sync(false);

        returning(doc("20261028a1", "2026-10-28", FedDocType.IMPL_NOTE, FedFixtures.body("20261028a1")));
        service().sync(false);

        FedTextEvent latest = repo.findAll().stream()
                .filter(e -> e.getDocDate().equals(LocalDate.of(2026, 10, 28)))
                .findFirst()
                .orElseThrow();
        assertThat(latest.getDirectiveChanges()).contains("\"added\"").contains("When appropriate");
        assertThat(repo.findAll().stream()
                        .filter(e -> e.getDocDate().equals(LocalDate.of(2025, 12, 10)))
                        .findFirst()
                        .orElseThrow()
                        .getDirectiveChanges())
                .isNull();
        assertThat(alertRepo.findAll()).hasSize(1);
    }

    @Test
    void storedTextsAreReclassifiedOnceWhenTheRulesChangeWithoutRaisingAlerts() {
        returning(doc("20260101a", "2026-01-01", FedDocType.STATEMENT, QUIET));
        service().sync(false);
        FedTextEvent row = repo.findAll().get(0);
        // as the old rules stored it: the bare word "facility" made a routine SRF sentence an emergency
        row.setBody("The Federal Reserve will continue to conduct operations through the Standing Repo Facility.");
        row.setCategories("EMERGENCY");
        row.setStance(2);
        repo.save(row);

        assertThat(service().reclassifyIfOutdated()).isEqualTo(1);
        FedTextEvent after = repo.findById(row.getId()).orElseThrow();
        assertThat(after.getCategories()).isEmpty();
        assertThat(after.getStance()).isZero();
        assertThat(stateRepo
                        .findById("fedtext_classifier_version")
                        .orElseThrow()
                        .getStateValue())
                .isEqualTo(String.valueOf(FedTextClassifier.VERSION));
        assertThat(alertRepo.count()).isZero();

        after.setCategories("EMERGENCY");
        repo.save(after);
        assertThat(service().reclassifyIfOutdated()).isZero(); // same version: nothing is re-read
        assertThat(repo.findById(row.getId()).orElseThrow().getCategories()).isEqualTo("EMERGENCY");
    }

    @Test
    void documentsOutsideThePressReleaseWhitelistAreDropped() {
        returning(new FedDocument(
                "https://evil.example/newsevents/pressreleases/monetary20260101a.htm",
                LocalDate.of(2026, 1, 1),
                "x",
                FedDocType.OTHER,
                QUIET));

        assertThat(service().sync(false)).isZero();
        assertThat(repo.count()).isZero();
    }

    @Test
    void aPageWithoutExtractableTextIsReportedByUrlAfterTheOthersAreStored() {
        returning(
                doc("20260101a", "2026-01-01", FedDocType.STATEMENT, QUIET),
                doc("20260201a", "2026-02-01", FedDocType.OTHER, " "));

        assertThatThrownBy(() -> service().sync(false))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(PREFIX + "20260201a.htm");
        assertThat(repo.findAllUrls()).containsExactly(PREFIX + "20260101a.htm");
    }
}
