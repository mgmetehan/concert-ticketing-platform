package com.concertticketing.booking.job;

import com.concertticketing.booking.service.HoldSweepService;
import lombok.RequiredArgsConstructor;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Üçüncü katman: Redis TTL ve lazy kontrolün yanında 30 sn'de bir süpürür (ShedLock: tek instance çalışır). */
@Component
@RequiredArgsConstructor
public class HoldExpirySweeper {

    private final HoldSweepService sweepService;

    @Scheduled(fixedDelayString = "${app.sweeper.interval-ms:30000}")
    @SchedulerLock(name = "holdExpirySweeper", lockAtMostFor = "PT2M", lockAtLeastFor = "PT5S")
    public void sweep() {
        sweepService.sweepExpiredHolds();
    }
}
