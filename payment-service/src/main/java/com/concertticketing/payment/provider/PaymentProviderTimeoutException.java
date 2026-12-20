package com.concertticketing.payment.provider;

/** Sağlayıcı zamanında cevap vermedi. Başarısızlık DEĞİL, "belirsiz": ödeme sağlayıcıda gerçekleşmiş olabilir. */
public class PaymentProviderTimeoutException extends RuntimeException {

    public PaymentProviderTimeoutException(String message) {
        super(message);
    }
}
