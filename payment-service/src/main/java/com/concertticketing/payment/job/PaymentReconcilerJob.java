package com.concertticketing.payment.job;

import com.concertticketing.payment.service.PaymentReconciliationService;
import lombok.RequiredArgsConstructor;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Kontrol zamanı gelen PENDING ödemeleri sorgular; ShedLock ile aynı anda tek instance. */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.jobs.enabled", havingValue = "true", matchIfMissing = true)
public class PaymentReconcilerJob {

    private final PaymentReconciliationService reconciliationService;

    @Scheduled(fixedDelayString = "${app.payment.reconcile.tick-ms:5000}")
    @SchedulerLock(name = "paymentReconciler", lockAtMostFor = "PT2M", lockAtLeastFor = "PT1S")
    public void run() {
        reconciliationService.reconcileDue();
    }
}
