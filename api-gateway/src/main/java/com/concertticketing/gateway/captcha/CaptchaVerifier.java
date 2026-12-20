package com.concertticketing.gateway.captcha;

/** Bot koruması sağlayıcısı arayüzü. Gerçek sağlayıcı (reCAPTCHA vb.) bu arayüzü uygular. */
public interface CaptchaVerifier {

    /** @return token geçerliyse true. Sağlayıcı erişilemezse RuntimeException fırlatabilir (çağıran fail-soft davranır). */
    boolean verify(String token);
}
