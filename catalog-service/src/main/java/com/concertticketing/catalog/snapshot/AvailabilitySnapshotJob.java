package com.concertticketing.catalog.snapshot;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class AvailabilitySnapshotJob {

    private final AvailabilitySnapshotService service;

    @Scheduled(fixedDelayString = "${app.snapshot.interval-ms:1000}")
    public void refresh() {
        try {
            service.refreshAll();
        } catch (RuntimeException e) {
            // Redis geçici hata: eski snapshot yayında kalır (bayatlık X-Generated-At'te görünür)
            log.warn("Availability snapshot refresh failed: {}", e.toString());
        }
    }
}
