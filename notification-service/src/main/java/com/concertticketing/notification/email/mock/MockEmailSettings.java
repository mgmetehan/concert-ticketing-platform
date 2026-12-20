package com.concertticketing.notification.email.mock;

import lombok.Getter;

/** Değişmez mock ayarları; güncelleme yeni örnek üretir. */
@Getter
public class MockEmailSettings {

    private final double failRate;
    private final long latencyMs;

    public MockEmailSettings(double failRate, long latencyMs) {
        this.failRate = failRate;
        this.latencyMs = latencyMs;
    }
}
