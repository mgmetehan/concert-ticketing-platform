package com.concertticketing.payment.provider;

import com.concertticketing.common.util.Require;
import lombok.Getter;

@Getter
public class ChargeResult {

    private final String providerRef;
    private final ProviderStatus status;

    public ChargeResult(String providerRef, ProviderStatus status) {
        this.providerRef = Require.notBlank(providerRef, "providerRef");
        this.status = Require.notNull(status, "status");
    }
}
