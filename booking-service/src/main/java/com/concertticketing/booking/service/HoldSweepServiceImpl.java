package com.concertticketing.booking.service;

import com.concertticketing.booking.repository.OrderRepository;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/** Bilinçli olarak transaction'sız: her order kendi transaction'ında kapanır, biri hata verirse diğerleri sürer. */
@Slf4j
@Service
@RequiredArgsConstructor
public class HoldSweepServiceImpl implements HoldSweepService {

    private static final int BATCH = 500;

    private final OrderRepository orderRepository;
    private final OrderLifecycleService lifecycle;

    @Override
    public int sweepExpiredHolds() {
        int expired = 0;
        List<Long> ids;
        do {
            ids = orderRepository.findExpiredHeldIds(BATCH);
            int closedInBatch = 0;
            for (Long id : ids) {
                try {
                    if (lifecycle.expireHeldOrder(id)) {
                        closedInBatch++;
                    }
                } catch (RuntimeException e) {
                    log.error("Failed to expire order {}", id, e);
                }
            }
            expired += closedInBatch;
            if (closedInBatch == 0) {
                break; // hatalı satırlarda sonsuz döngüye girme
            }
        } while (ids.size() == BATCH);
        if (expired > 0) {
            log.info("Sweeper expired {} holds", expired);
        }
        return expired;
    }
}
