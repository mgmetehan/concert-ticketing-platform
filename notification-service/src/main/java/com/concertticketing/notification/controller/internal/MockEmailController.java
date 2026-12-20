package com.concertticketing.notification.controller.internal;

import com.concertticketing.common.api.ApiResponse;
import com.concertticketing.notification.dto.MockEmailConfigRequest;
import com.concertticketing.notification.dto.MockEmailDto;
import com.concertticketing.notification.email.mock.MockEmailControl;
import com.concertticketing.notification.email.mock.MockEmailSettings;
import com.concertticketing.notification.service.NotificationService;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Hata enjeksiyonu ve mock posta kutusu uçları; gateway'den geçmez, X-Internal-Token ister. */
@RestController
@RequestMapping("/internal/mock")
@ConditionalOnProperty(name = "app.external.email.mode", havingValue = "mock", matchIfMissing = true)
@RequiredArgsConstructor
public class MockEmailController {

    private final MockEmailControl control;
    private final NotificationService notificationService;

    @GetMapping("/email/config")
    public ResponseEntity<ApiResponse<MockEmailSettings>> config() {
        return ResponseEntity.ok(ApiResponse.ok(control.settings()));
    }

    @PostMapping("/email/config")
    public ResponseEntity<ApiResponse<MockEmailSettings>> update(@RequestBody MockEmailConfigRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(control.update(request)));
    }

    @GetMapping("/emails")
    public ResponseEntity<ApiResponse<List<MockEmailDto>>> emails(@RequestParam Long orderId) {
        return ResponseEntity.ok(ApiResponse.ok(notificationService.sentEmails(orderId)));
    }
}
