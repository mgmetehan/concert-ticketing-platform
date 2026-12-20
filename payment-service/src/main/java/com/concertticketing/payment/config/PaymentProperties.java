package com.concertticketing.payment.config;

import java.util.List;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Getter
@Setter
@ConfigurationProperties("app.payment")
public class PaymentProperties {

    /** PENDING bu süreyi aşıp sağlayıcıdan da kesin sonuç gelmediyse ödeme UNKNOWN olur. */
    private int unknownAfterMinutes = 30;
    private Reconcile reconcile = new Reconcile();

    @Getter
    @Setter
    public static class Reconcile {
        /** Ardışık kontrol aralıkları (sn): ilk, ikinci, sonrakiler. */
        private List<Integer> intervalsSeconds = List.of(60, 120, 300);
        private long tickMs = 5000;
        private int batchSize = 100;
    }
}
