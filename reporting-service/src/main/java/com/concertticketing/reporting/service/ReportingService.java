package com.concertticketing.reporting.service;

import com.concertticketing.common.event.OrderPaidEvent;
import com.concertticketing.reporting.dto.SalesReportDto;

public interface ReportingService {

    /** İdempotent: aynı mesaj ikinci kez toplamlara eklenmez. */
    void record(String messageId, OrderPaidEvent event);

    SalesReportDto salesFor(long eventId);
}
