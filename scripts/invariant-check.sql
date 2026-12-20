-- Değişmez kural denetimi (booking_db). Hiç satır dönmemelidir: her satır bir ihlaldir.
-- Çalıştırma: make invariants  (psql -tA ile; çıktı boş olmalı)

-- 1. aynı koltuk iki bilette
select 'DUP_TICKET' as violation, event_id, seat_id, count(*) from tickets group by event_id, seat_id having count(*) > 1;

-- 2. SOLD koltuk biletsiz, ya da bilet var ama koltuk SOLD değil
select 'SOLD_NO_TICKET' as violation, es.event_id, es.seat_id, null::bigint from event_seats es
  left join tickets t on t.event_id = es.event_id and t.seat_id = es.seat_id
  where es.status = 'SOLD' and t.id is null
union all
select 'TICKET_NOT_SOLD', t.event_id, t.seat_id, null from tickets t
  join event_seats es on es.event_id = t.event_id and es.seat_id = t.seat_id
  where es.status <> 'SOLD';

-- 3. koltuk durumu ile order durumu uyumsuz
select 'SEAT_ORDER_MISMATCH' as violation, es.event_id, es.seat_id, es.order_id from event_seats es
  join orders o on o.id = es.order_id
  where (es.status = 'HELD' and o.status not in ('HELD', 'PAYMENT_PENDING'))
     or (es.status = 'SOLD' and o.status <> 'PAID');

-- 4. PAID order'da bilet sayısı koltuk sayısına eşit değil
select 'PAID_TICKET_COUNT' as violation, o.id, o.seat_count, count(t.id) from orders o
  left join tickets t on t.order_id = o.id
  where o.status = 'PAID' group by o.id, o.seat_count having count(t.id) <> o.seat_count;

-- 5. kullanıcı etkinlik başına 4 koltuğu aşmış
select 'USER_SEAT_LIMIT' as violation, user_id, event_id, sum(seat_count) from orders
  where status in ('HELD', 'PAYMENT_PENDING', 'PAID') group by user_id, event_id having sum(seat_count) > 4;
