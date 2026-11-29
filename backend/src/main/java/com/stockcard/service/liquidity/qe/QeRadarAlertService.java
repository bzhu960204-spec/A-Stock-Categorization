package com.stockcard.service.liquidity.qe;

import com.stockcard.entity.QeRadarAlert;
import com.stockcard.entity.QeRadarState;
import com.stockcard.repository.QeRadarAlertRepository;
import com.stockcard.repository.QeRadarStateRepository;
import com.stockcard.service.common.MarketDates;
import com.stockcard.service.liquidity.LiquiditySyncFinishedEvent;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

/** In-app notifications: a change of the ladder stage or of the upgrade likelihood after a sync (qe-radar §5.5). */
@Service
public class QeRadarAlertService {

    private static final Logger log = LoggerFactory.getLogger(QeRadarAlertService.class);
    private static final String STAGE = "stage";
    private static final String LIKELIHOOD = "likelihood";
    private static final String LIKELIHOOD_PENDING = "likelihood_pending";
    private static final String MUTE_LIKELIHOOD = "mute_likelihood";
    private static final String LIKELIHOOD_CHANGE = "LIKELIHOOD_CHANGE";
    private static final Map<String, String> LIKELIHOOD_NAMES = Map.of("LOW", "低", "MEDIUM", "中", "HIGH", "高");
    private static final int MAX_DETAIL = 2000;

    private final QeRadarService radar;
    private final QeRadarStateRepository stateRepo;
    private final QeRadarAlertRepository alertRepo;
    private final TransactionOperations tx;
    private final Clock clock;

    @Autowired
    public QeRadarAlertService(
            QeRadarService radar,
            QeRadarStateRepository stateRepo,
            QeRadarAlertRepository alertRepo,
            PlatformTransactionManager txManager,
            Clock clock) {
        this(radar, stateRepo, alertRepo, new TransactionTemplate(txManager), clock);
    }

    /** Tests already run inside a transaction. */
    QeRadarAlertService(
            QeRadarService radar, QeRadarStateRepository stateRepo, QeRadarAlertRepository alertRepo, Clock clock) {
        this(radar, stateRepo, alertRepo, TransactionOperations.withoutTransaction(), clock);
    }

    private QeRadarAlertService(
            QeRadarService radar,
            QeRadarStateRepository stateRepo,
            QeRadarAlertRepository alertRepo,
            TransactionOperations tx,
            Clock clock) {
        this.radar = radar;
        this.stateRepo = stateRepo;
        this.alertRepo = alertRepo;
        this.tx = tx;
        this.clock = clock;
    }

    /** Runs on the sync thread; it swallows every failure so that an alert problem can never fail a sync. */
    @EventListener
    public void onSyncFinished(LiquiditySyncFinishedEvent event) {
        if (!event.allSucceeded()) {
            // Missing inputs would read as "no signal" and flip the likelihood down, then back up on the next good
            // sync.
            log.info("QE radar alert evaluation skipped: source(s) {} failed in this sync", event.failedSources());
            return;
        }
        try {
            evaluate();
        } catch (Exception e) {
            log.warn("QE radar alert evaluation failed: {}", e.getMessage());
        }
    }

    /**
     * The assessment is computed first (read-only, the slow part); the state rows and the alerts it leads to are then written in one
     * transaction (L-B5), so a failure half-way can neither lose an alert nor record a state change without its alert.
     */
    void evaluate() {
        LocalDate today = MarketDates.today(clock);
        QeRadarService.Assessment a = radar.assessAt(today);
        tx.executeWithoutResult(status -> record(a, today));
    }

    private void record(QeRadarService.Assessment a, LocalDate today) {

        String stage = String.valueOf(a.stage().level());
        replaceState(STAGE, stage)
                .filter(old -> !old.equals(stage))
                .ifPresent(old -> save(
                        "STAGE_CHANGE",
                        "放水阶段：" + stageLabel(old) + " → " + stageLabel(stage),
                        String.join("\n", a.stage().triggers()),
                        today));

        String likelihood = a.likelihood().level().name();
        // The debounce state keeps tracking while muted, so un-muting does not fire a stale change.
        Optional<String> likelihoodChange = confirmedLikelihoodChange(likelihood, today);
        if (likelihoodMuted()) return;
        likelihoodChange.ifPresent(old -> save(
                LIKELIHOOD_CHANGE,
                "升级可能性：" + LIKELIHOOD_NAMES.getOrDefault(old, old) + " → "
                        + LIKELIHOOD_NAMES.getOrDefault(likelihood, likelihood),
                String.join("\n", a.likelihood().reasons()),
                today));
    }

    /**
     * Debounces the likelihood: one yellow day on a daily indicator must not raise an alert. A new level first becomes "pending"
     * (value|first-seen date) and is only confirmed - returning the previous confirmed level - when it is still the level on a
     * later day. Going back to the confirmed level cancels the pending one silently.
     */
    Optional<String> confirmedLikelihoodChange(String current, LocalDate today) {
        Optional<String> confirmed = stateRepo.findById(LIKELIHOOD).map(QeRadarState::getStateValue);
        if (confirmed.isEmpty()) {
            replaceState(LIKELIHOOD, current);
            return Optional.empty();
        }
        Optional<String> pending = stateRepo.findById(LIKELIHOOD_PENDING).map(QeRadarState::getStateValue);
        if (confirmed.get().equals(current)) {
            pending.ifPresent(p -> stateRepo.deleteById(LIKELIHOOD_PENDING));
            return Optional.empty();
        }
        String[] parts = pending.map(p -> p.split("\\|", 2)).orElse(new String[0]);
        if (parts.length == 2
                && parts[0].equals(current)
                && LocalDate.parse(parts[1]).isBefore(today)) {
            stateRepo.deleteById(LIKELIHOOD_PENDING);
            replaceState(LIKELIHOOD, current);
            return confirmed;
        }
        if (parts.length != 2 || !parts[0].equals(current)) replaceState(LIKELIHOOD_PENDING, current + "|" + today);
        return Optional.empty();
    }

    /** Stores the new value and returns the previous one; empty on the very first run, which must not raise an alert. */
    private Optional<String> replaceState(String key, String value) {
        Optional<QeRadarState> existing = stateRepo.findById(key);
        Optional<String> previous = existing.map(QeRadarState::getStateValue);
        QeRadarState row = existing.orElseGet(QeRadarState::new);
        row.setStateKey(key);
        row.setStateValue(value);
        row.setUpdatedAt(LocalDateTime.now(clock));
        stateRepo.save(row);
        return previous;
    }

    private static String stageLabel(String level) {
        try {
            int n = Integer.parseInt(level);
            return "L" + n + " " + QeStageEngine.NAMES[n];
        } catch (RuntimeException e) {
            return level;
        }
    }

    private void save(String type, String title, String detail, LocalDate refDate) {
        QeRadarAlert alert = new QeRadarAlert();
        alert.setAlertType(type);
        alert.setTitle(title);
        alert.setDetail(
                detail == null || detail.isBlank()
                        ? null
                        : detail.length() > MAX_DETAIL ? detail.substring(0, MAX_DETAIL) : detail);
        alert.setRefDate(refDate);
        alert.setAcknowledged(false);
        alert.setCreatedAt(LocalDateTime.now(clock));
        alertRepo.save(alert);
    }

    // ---- reading and acknowledging (REST) ----

    public List<QeRadarAlert> list(boolean unreadOnly, int limit) {
        PageRequest page = PageRequest.of(0, Math.max(1, Math.min(limit, 200)));
        return unreadOnly
                ? alertRepo.findByAcknowledgedFalseOrderByIdDesc(page)
                : alertRepo.findAllByOrderByIdDesc(page);
    }

    public long unreadCount() {
        return alertRepo.countByAcknowledgedFalse();
    }

    @Transactional
    public void acknowledge(Long id) {
        QeRadarAlert alert =
                alertRepo.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "提醒不存在"));
        alert.setAcknowledged(true);
        alertRepo.save(alert);
    }

    @Transactional
    public int acknowledgeAll() {
        return alertRepo.acknowledgeAll();
    }

    // ---- preferences ----

    public record Prefs(boolean muteLikelihood) {}

    public Prefs prefs() {
        return new Prefs(likelihoodMuted());
    }

    /** Muting also marks the unread likelihood alerts as read, so the home badge clears right away. */
    @Transactional
    public Prefs savePrefs(Prefs prefs) {
        replaceState(MUTE_LIKELIHOOD, String.valueOf(prefs.muteLikelihood()));
        if (prefs.muteLikelihood()) alertRepo.acknowledgeAllOfType(LIKELIHOOD_CHANGE);
        return prefs();
    }

    private boolean likelihoodMuted() {
        return stateRepo
                .findById(MUTE_LIKELIHOOD)
                .map(s -> Boolean.parseBoolean(s.getStateValue()))
                .orElse(false);
    }
}
