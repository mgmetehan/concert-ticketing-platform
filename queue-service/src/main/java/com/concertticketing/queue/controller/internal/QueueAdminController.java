package com.concertticketing.queue.controller.internal;

import com.concertticketing.common.api.ApiResponse;
import com.concertticketing.queue.admission.AdmissionService;
import com.concertticketing.queue.service.QueueService;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** /internal/** gateway ve edge'den geçmez; X-Internal-Token ister. */
@RestController
@RequestMapping("/internal/admin/queue")
@RequiredArgsConstructor
public class QueueAdminController {

    private final QueueService queueService;
    private final AdmissionService admissionService;

    /** Satış açılış zamanını belirler (ISO-8601). Bu zamandan önce join 425 döner. */
    @PostMapping("/{eventId}/sale-start")
    public ResponseEntity<ApiResponse<?>> scheduleSale(@PathVariable Long eventId, @RequestParam Instant at) {
        queueService.scheduleSale(eventId, at);
        return ResponseEntity.ok(ApiResponse.ok(at.toString()));
    }

    /** Kill-switch: served ilerlemesini durdurur (kuyruktakiler beklemeye devam eder). */
    @PostMapping("/{eventId}/pause")
    public ResponseEntity<ApiResponse<?>> pause(@PathVariable Long eventId) {
        admissionService.pause(eventId);
        return ResponseEntity.ok(ApiResponse.ok("paused"));
    }

    @PostMapping("/{eventId}/resume")
    public ResponseEntity<ApiResponse<?>> resume(@PathVariable Long eventId) {
        admissionService.resume(eventId);
        return ResponseEntity.ok(ApiResponse.ok("resumed"));
    }
}
