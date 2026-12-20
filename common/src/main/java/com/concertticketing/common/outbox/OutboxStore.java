package com.concertticketing.common.outbox;

import java.util.Collection;
import java.util.List;

/**
 * Her servis kendi outbox tablosu için uygular (T19'da {@code OutboxPoller} kullanır).
 * {@code lockUnpublished} çağıranın transaction'ı içinde {@code FOR UPDATE SKIP LOCKED} ile okur.
 */
public interface OutboxStore {

    List<OutboxMessage> lockUnpublished(int limit);

    void markPublished(Collection<Long> ids);

    long countUnpublished();
}
