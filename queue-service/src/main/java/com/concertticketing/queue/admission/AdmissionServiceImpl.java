package com.concertticketing.queue.admission;

import com.concertticketing.queue.config.QueueMetrics;
import com.concertticketing.queue.config.QueueProperties;
import com.concertticketing.queue.repository.RedisQueueRepository;
import java.time.Clock;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class AdmissionServiceImpl implements AdmissionService {

    private final RedisQueueRepository repository;
    private final QueueProperties properties;
    private final Clock clock;
    private final QueueMetrics metrics;

    @Override
    public void advanceAll() {
        for (Long eventId : repository.eventIds()) {
            long served = repository.admit(eventId, clock.millis(), properties.getActiveCap(),
                    properties.getAdmissionStep());
            if (served >= 0) { // -1: pause, served ilerlemedi
                metrics.update(eventId, served, repository.activeCount(eventId));
            }
        }
    }

    @Override
    public void pause(long eventId) {
        repository.setPaused(eventId, true);
    }

    @Override
    public void resume(long eventId) {
        repository.setPaused(eventId, false);
    }

    @Override
    public void markSoldOut(long eventId) {
        repository.markSoldOut(eventId);
    }

    @Override
    public void release(long eventId, String userId) {
        repository.removeActive(eventId, userId);
    }
}
