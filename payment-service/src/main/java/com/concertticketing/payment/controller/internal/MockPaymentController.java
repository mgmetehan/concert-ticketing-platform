package com.concertticketing.payment.controller.internal;

import com.concertticketing.common.api.ApiResponse;
import com.concertticketing.payment.dto.MockPaymentConfigRequest;
import com.concertticketing.payment.provider.mock.MockPaymentControl;
import com.concertticketing.payment.provider.mock.MockPaymentSettings;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Hata enjeksiyonu kontrol uçları; gateway'den geçmez, X-Internal-Token ister. */
@RestController
@RequestMapping("/internal/mock/payment")
@ConditionalOnProperty(name = "app.external.payment.mode", havingValue = "mock", matchIfMissing = true)
@RequiredArgsConstructor
public class MockPaymentController {

    private final MockPaymentControl control;

    @GetMapping("/config")
    public ResponseEntity<ApiResponse<MockPaymentSettings>> config() {
        return ResponseEntity.ok(ApiResponse.ok(control.settings()));
    }

    @PostMapping("/config")
    public ResponseEntity<ApiResponse<MockPaymentSettings>> update(@RequestBody MockPaymentConfigRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(control.update(request)));
    }

    @GetMapping("/stats")
    public ResponseEntity<ApiResponse<Map<String, Long>>> stats() {
        return ResponseEntity.ok(ApiResponse.ok(control.stats()));
    }

    @PostMapping("/reset")
    public ResponseEntity<ApiResponse<Void>> reset() {
        control.reset();
        return ResponseEntity.ok(ApiResponse.ok(null));
    }
}
