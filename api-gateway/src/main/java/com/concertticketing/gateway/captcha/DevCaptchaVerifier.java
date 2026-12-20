package com.concertticketing.gateway.captcha;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** Dev stub'ı: yalnızca {@code dev-pass} geçer. {@code app.external.captcha.mode=mock} (varsayılan). */
@Component
@ConditionalOnProperty(name = "app.external.captcha.mode", havingValue = "mock", matchIfMissing = true)
public class DevCaptchaVerifier implements CaptchaVerifier {

    static final String PASS = "dev-pass";

    @Override
    public boolean verify(String token) {
        return PASS.equals(token);
    }
}
