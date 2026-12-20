package com.concertticketing.reporting.controller;

import com.concertticketing.common.api.ApiResponse;
import com.concertticketing.reporting.dto.SalesReportDto;
import com.concertticketing.reporting.service.ReportingService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/reports")
@RequiredArgsConstructor
public class ReportController {

    private final ReportingService reportingService;

    @GetMapping("/sales")
    public ResponseEntity<ApiResponse<SalesReportDto>> sales(@RequestParam Long eventId) {
        return ResponseEntity.ok(ApiResponse.ok(reportingService.salesFor(eventId)));
    }
}
