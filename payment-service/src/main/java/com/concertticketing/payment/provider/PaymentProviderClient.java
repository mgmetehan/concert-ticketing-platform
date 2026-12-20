package com.concertticketing.payment.provider;

/** Dış ödeme sağlayıcısı. İş mantığı yalnızca bu arayüze bağlıdır (CLAUDE.md §4.12). */
public interface PaymentProviderClient {

    /** Aynı idempotencyKey her zaman aynı providerRef'i döner. @throws PaymentProviderTimeoutException belirsiz sonuç */
    ChargeResult charge(String idempotencyKey, int amountCents);

    ProviderStatus getStatus(String providerRef);

    void refund(String providerRef);
}
