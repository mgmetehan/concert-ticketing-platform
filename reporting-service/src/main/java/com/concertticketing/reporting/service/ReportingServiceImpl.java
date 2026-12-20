package com.concertticketing.reporting.service;

import com.concertticketing.common.event.OrderPaidEvent;
import com.concertticketing.common.messaging.JdbcProcessedMessages;
import com.concertticketing.reporting.dto.SalesReportDto;
import com.concertticketing.reporting.repository.SalesByMinuteRepository;
import java.time.temporal.ChronoUnit;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ReportingServiceImpl implements ReportingService {

    static final String CONSUMER = "reporting-service";

    private final SalesByMinuteRepository sales;
    private final JdbcProcessedMessages processed;

    @Override
    @Transactional
    public void record(String messageId, OrderPaidEvent event) {
        if (!processed.markIfNew(CONSUMER, messageId)) {
            return;
        }
        sales.addSale(event.getEventId(), event.getPaidAt().truncatedTo(ChronoUnit.MINUTES),
                event.getSeatIds().size(), event.getTotalCents());
    }

    @Override
    @Transactional(readOnly = true)
    public SalesReportDto salesFor(long eventId) {
        return SalesReportDto.of(eventId, sales.findByEventId(eventId));
    }
}
