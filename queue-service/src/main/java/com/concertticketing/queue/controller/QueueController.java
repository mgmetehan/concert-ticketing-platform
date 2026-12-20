package com.concertticketing.queue.controller;

import com.concertticketing.common.api.ApiHeaders;
import com.concertticketing.common.api.ApiResponse;
import com.concertticketing.common.exception.UnauthorizedException;
import com.concertticketing.queue.service.QueueService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/events/{eventId}/queue")
@RequiredArgsConstructor
public class QueueController {

    public static final String QUEUE_TOKEN_HEADER = "X-Queue-Token";

    private final QueueService queueService;

    @PostMapping("/join")
    public ResponseEntity<ApiResponse<?>> join(@PathVariable Long eventId,
                                               @RequestHeader(value = ApiHeaders.USER_ID, required = false) String userId) {
        return ResponseEntity.ok(ApiResponse.ok(queueService.join(eventId, requireUser(userId))));
    }

    @GetMapping("/status")
    public ResponseEntity<ApiResponse<?>> status(
            @PathVariable Long eventId,
            @RequestHeader(value = ApiHeaders.USER_ID, required = false) String userId,
            @RequestHeader(value = QUEUE_TOKEN_HEADER, required = false) String queueToken) {
        return ResponseEntity.ok(ApiResponse.ok(queueService.status(eventId, requireUser(userId), queueToken)));
    }

    private static String requireUser(String userId) {
        if (userId == null || userId.isBlank()) {
            throw new UnauthorizedException("Missing user");
        }
        return userId;
    }
}
