package com.concertticketing.queue.admission;

public interface AdmissionService {

    /** Tüm etkinlikler için süresi dolan aktifleri siler ve served'ı ilerletir. */
    void advanceAll();

    /** Kill-switch: pause iken served ilerlemez. */
    void pause(long eventId);

    void resume(long eventId);

    /** Ödeme/iptal/süre dolumunda kullanıcının aktif oturumunu serbest bırakır. */
    void release(long eventId, String userId);

    /** Etkinlik tükendi: bekleyenler SOLD_OUT görür. İdempotent. */
    void markSoldOut(long eventId);
}
