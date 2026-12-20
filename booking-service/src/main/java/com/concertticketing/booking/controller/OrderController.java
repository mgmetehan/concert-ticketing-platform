package com.concertticketing.booking.controller;

import com.concertticketing.booking.service.OrderLifecycleService;
import com.concertticketing.common.api.ApiHeaders;
import com.concertticketing.common.api.ApiResponse;
import com.concertticketing.common.exception.UnauthorizedException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/orders")
@RequiredArgsConstructor
public class OrderController {

    private final OrderLifecycleService orderService;

    @GetMapping("/{orderId}")
    public ResponseEntity<ApiResponse<?>> getOrder(
            @PathVariable Long orderId,
            @RequestHeader(value = ApiHeaders.USER_ID, required = false) String userId) {
        return ResponseEntity.ok(ApiResponse.ok(orderService.getOrder(orderId, requireUser(userId))));
    }

    @DeleteMapping("/{orderId}/holds")
    public ResponseEntity<ApiResponse<?>> releaseHold(
            @PathVariable Long orderId,
            @RequestHeader(value = ApiHeaders.USER_ID, required = false) String userId) {
        return ResponseEntity.ok(ApiResponse.ok(orderService.cancelHold(orderId, requireUser(userId))));
    }

    private static String requireUser(String userId) {
        if (userId == null || userId.isBlank()) {
            throw new UnauthorizedException("Missing user identity");
        }
        return userId;
    }
}
