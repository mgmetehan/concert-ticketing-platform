package com.concertticketing.payment.webhook;

import com.concertticketing.common.api.ApiResponse;
import com.concertticketing.common.exception.UnauthorizedException;
import com.concertticketing.payment.service.PaymentResultService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Sağlayıcı callback'i. Gateway'den dışarı açılmaz; yalnızca HMAC imzalı gövde kabul edilir. */
@RestController
@RequestMapping("/webhooks/payments")
public class WebhookController {

    private final PaymentResultService resultService;
    private final String secret;

    public WebhookController(PaymentResultService resultService,
                             @Value("${app.security.webhook-secret}") String secret) {
        this.resultService = resultService;
        this.secret = secret;
    }

    @PostMapping
    public ResponseEntity<ApiResponse<?>> receive(
            @RequestHeader(value = WebhookSignature.HEADER, required = false) String signature,
            @RequestBody String body) {
        if (!WebhookSignature.verify(secret, body, signature)) {
            throw new UnauthorizedException("Invalid webhook signature");
        }
        boolean fresh = resultService.handleWebhook(body);
        return ResponseEntity.ok(ApiResponse.ok(fresh ? "processed" : "duplicate"));
    }
}
