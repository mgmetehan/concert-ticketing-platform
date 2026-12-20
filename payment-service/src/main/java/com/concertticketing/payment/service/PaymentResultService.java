package com.concertticketing.payment.service;

import com.concertticketing.payment.provider.ProviderStatus;

/** Ödeme sonucunun tek giriş noktası: webhook ve reconciliation aynı yoldan geçer. */
public interface PaymentResultService {

    /** Webhook: provider_event_id ile tekilleştirir, sonucu uygular. @return olay yeni miydi */
    boolean handleWebhook(String rawBody);

    /** Sonucu CAS ile uygular ve outbox'a PaymentSucceeded/PaymentFailed yazar. @return durum bu çağrıyla mı değişti */
    boolean settle(Long paymentId, ProviderStatus outcome);
}
