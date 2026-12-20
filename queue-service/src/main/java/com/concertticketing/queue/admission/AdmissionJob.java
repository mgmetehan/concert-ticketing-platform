package com.concertticketing.queue.admission;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Tek admission controller: ShedLock (Redis) ile aynı anda yalnızca bir instance çalışır. */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.jobs.enabled", havingValue = "true", matchIfMissing = true)
public class AdmissionJob {

    private final AdmissionService admissionService;

    @Scheduled(fixedDelayString = "${app.queue.admission-interval-ms:1000}")
    @SchedulerLock(name = "admissionController", lockAtMostFor = "PT10S", lockAtLeastFor = "PT0.8S")
    public void run() {
        try {
            admissionService.advanceAll();
        } catch (RuntimeException e) {
            // redis-queue yok: served ilerlemez (fail-closed), bir sonraki tick yeniden dener
            log.warn("Admission step failed, served not advanced: {}", e.toString());
        }
    }
}
