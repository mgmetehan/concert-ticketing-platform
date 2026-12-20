package com.concertticketing.booking.controller.internal;

import com.concertticketing.booking.service.InventoryReconciler;
import com.concertticketing.common.api.ApiResponse;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** /internal/** gateway ve edge'den geçmez; X-Internal-Token common'daki interceptor ile doğrulanır. */
@RestController
@RequestMapping("/internal/admin")
@RequiredArgsConstructor
public class AdminController {

    private final InventoryReconciler reconciler;

    @PostMapping("/rebuild-inventory")
    public ResponseEntity<ApiResponse<?>> rebuildInventory() {
        return ResponseEntity.ok(ApiResponse.ok(Map.of("keysWritten", reconciler.rebuild())));
    }
}
