package com.stockcard.service.marketvaluation;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** The market valuation sync's timers (split out of the sync service, V-B1); what each run covers is decided by the service. */
@Component
public class MvSyncScheduler {

    private final MvSyncService sync;

    public MvSyncScheduler(MvSyncService sync) {
        this.sync = sync;
    }

    @Scheduled(cron = "${app.market-valuation.cron:0 30 6 * * *}", zone = "Asia/Shanghai")
    public void scheduledSync() {
        sync.scheduledSync();
    }

    @Scheduled(
            initialDelayString = "${app.market-valuation.catch-up-initial-delay-ms:120000}",
            fixedDelayString = "${app.market-valuation.catch-up-interval-ms:3600000}")
    public void catchUp() {
        sync.catchUpIfDue();
    }
}
