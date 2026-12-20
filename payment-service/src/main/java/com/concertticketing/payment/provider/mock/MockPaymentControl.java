package com.concertticketing.payment.provider.mock;

import com.concertticketing.payment.dto.MockPaymentConfigRequest;
import java.util.Map;

/** Mock sağlayıcının çalışma anı kontrolü (yalnızca mock modunda vardır). */
public interface MockPaymentControl {

    MockPaymentSettings settings();

    MockPaymentSettings update(MockPaymentConfigRequest patch);

    Map<String, Long> stats();

    /** Sağlayıcı belleğini ve sayaçları sıfırlar (ayarlar korunur). */
    void reset();
}
