-- Yük testi için ayrı bir salon ve :seats (varsayılan 2.000) koltuklu etkinlik (SeedJdbcRepository ile aynı şekil).
-- Çıktı tek satır: eventId|ilkKoltukId|koltukSayısı. Koltuk id'leri ardışıktır (tek INSERT ... generate_series).
with v as (
  insert into venues(name, city) values ('Load Arena', 'Istanbul') returning id
), s as (
  insert into seats(venue_id, section, row_no, seat_no)
  select v.id, 'L' || lpad((g / 1000)::text, 2, '0'), (g % 1000) / 50 + 1, g % 50 + 1
  from v, generate_series(0, :seats - 1) g
  returning id
), e as (
  insert into events(venue_id, name, artist, starts_at, sale_starts_at)
  select id, 'Load Test ' || to_char(now(), 'YYYYMMDD-HH24MISS'), 'k6', now() + interval '30 days',
         now() - interval '2 minutes'
  from v
  returning id
), es as (
  insert into event_seats(event_id, seat_id, price_tier, price_cents, status)
  select e.id, s.id, 1, 5000, 'AVAILABLE' from e, s
  returning 1
)
select e.id || '|' || (select min(id) from s) || '|' || (select count(*) from es) from e;
