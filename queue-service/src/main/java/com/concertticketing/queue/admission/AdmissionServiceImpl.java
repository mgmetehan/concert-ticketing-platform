package com.concertticketing.queue.admission;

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

    @Override
    public void advanceAll() {
        for (Long eventId : repository.eventIds()) {
            repository.admit(eventId, clock.millis(), properties.getActiveCap(), properties.getAdmissionStep());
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
    public void release(long eventId, String userId) {
        repository.removeActive(eventId, userId);
    }
}
