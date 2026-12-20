// Yük ve eşzamanlılık testi: herkes aynı anda gelir, 2.000 koltuk sold-out olana kadar satın alma akışı.
// Akış (VU başına tek kullanıcı): dev-token -> captcha'lı join -> poll -> hold -> ödeme -> PAID.
// Kuyrukta bekleyenler sold-out sonrası SOLD_OUT görür. Çift satış denetimi k6'da değil, bitişte `make invariants`'tadır.
import http from 'k6/http';
import exec from 'k6/execution';
import { sleep } from 'k6';
import { Counter, Rate, Trend } from 'k6/metrics';

const GATEWAY = __ENV.GATEWAY || 'http://api-gateway:8100';
const QUEUE_INTERNAL = __ENV.QUEUE_INTERNAL || 'http://queue-service:8101';
const INTERNAL_TOKEN = __ENV.INTERNAL_TOKEN || 'dev-internal-token';
const EVENT = __ENV.EVENT_ID;
const SEAT_FIRST = Number(__ENV.SEAT_FIRST);
const SEAT_COUNT = Number(__ENV.SEAT_COUNT || 2000);
const VUS = Number(__ENV.VUS || 1500);
const MAX_WAIT_S = Number(__ENV.MAX_WAIT_S || 480);
const RUN = Date.now().toString(36);

const serverErrors = new Rate('server_errors');
const serverErrorCount = new Counter('server_error_count'); // uç ve koda göre döküm (aşağıdaki bilgi amaçlı eşikler özette gösterir)
const holdDuration = new Trend('hold_duration', true);
const holdsCreated = new Counter('holds_created');
const holdConflicts = new Counter('hold_conflicts');
const seatsPaid = new Counter('seats_paid');
const ordersPaid = new Counter('orders_paid');
const queueSoldOut = new Counter('queue_sold_out_seen');
const noSeatLeft = new Counter('availability_sold_out_seen');
const throttled = new Counter('throttled_429');
const gaveUp = new Counter('gave_up');

export const options = {
  scenarios: {
    stampede: { executor: 'per-vu-iterations', vus: VUS, iterations: 1, maxDuration: '15m' },
  },
  thresholds: {
    server_errors: ['rate<0.01'],           // 5xx oranı %1'in altında
    hold_duration: ['p(95)<300'],           // yerel ölçek, tahmin: bu makinede ölçülür, üretim değeri değildir
    queue_sold_out_seen: ['count>0'],       // sold-out sonrası kuyruktakiler SOLD_OUT görür
    seats_paid: [`count<=${SEAT_COUNT}`],   // satılan koltuk sayısı koltuk sayısını aşamaz
    // yalnızca özette 5xx dökümünü göstermek için (her zaman geçer)
    ...Object.fromEntries(['dev-token', 'join', 'status', 'availability', 'hold', 'pay', 'order']
      .map((n) => [`server_error_count{name:${n}}`, ['count>=0']])),
  },
  summaryTrendStats: ['avg', 'med', 'p(90)', 'p(95)', 'max'],
};

export function setup() {
  if (!EVENT || !SEAT_FIRST) throw new Error('EVENT_ID ve SEAT_FIRST gerekli (make load verir)');
  const at = new Date(Date.now() - 120000).toISOString().replace(/\.\d+Z$/, 'Z');
  const r = http.post(`${QUEUE_INTERNAL}/internal/admin/queue/${EVENT}/sale-start?at=${at}`, null,
    { headers: { 'X-Internal-Token': INTERNAL_TOKEN } });
  if (r.status !== 200) throw new Error(`sale-start ${r.status}: ${r.body}`);
}

function call(method, path, body, headers, tag) {
  const res = http.request(method, `${GATEWAY}${path}`, body, { headers, tags: { name: tag }, responseType: tag === 'availability' ? 'binary' : 'text' });
  serverErrors.add(res.status >= 500);
  if (res.status >= 500) serverErrorCount.add(1, { name: tag, status: String(res.status) });
  if (res.status === 429) throttled.add(1);
  return res;
}

function json(res) {
  try { return res.json(); } catch (e) { return null; }
}

// Aynı çağrıyı 429/5xx'te kısa bekleyerek birkaç kez dener (herkes aynı anda geldiği için ilk dalga sertleşir).
function withRetry(fn, attempts = 6) {
  let res;
  for (let i = 0; i < attempts; i++) {
    res = fn();
    if (res.status !== 429 && res.status < 500) return res;
    sleep(0.5 + Math.random() * 1.5);
  }
  return res;
}

function freeSeats(res) {
  const bytes = new Uint8Array(res.body);
  const free = [];
  let held = 0;
  for (let i = 0; i < SEAT_COUNT; i++) {
    const state = (bytes[i >> 2] >> ((i & 3) * 2)) & 3;
    if (state === 0) free.push(SEAT_FIRST + i); else if (state === 1) held++;
  }
  return { free, held };
}

function pick(list, n) {
  const copy = list.slice();
  const out = [];
  while (out.length < n && copy.length) out.push(copy.splice(Math.floor(Math.random() * copy.length), 1)[0]);
  return out;
}

export default function () {
  const vu = exec.vu.idInTest;
  const user = `load-${RUN}-${vu}`;
  // Gateway doğrudan çağrıldığı için XFF'yi biz yazarız: her sanal kullanıcı kendi IP/cihazından gelir.
  const net = { 'X-Forwarded-For': `10.${(vu >> 16) & 255}.${(vu >> 8) & 255}.${vu & 255}`, 'X-Device-Id': `dev-${user}` };

  const tokenRes = withRetry(() => call('POST', `/api/auth/dev-token?userId=${user}&registered=true`, null, net, 'dev-token'));
  const jwt = (json(tokenRes) || {}).data && json(tokenRes).data.token;
  if (!jwt) { gaveUp.add(1); return; }
  const auth = Object.assign({ Authorization: `Bearer ${jwt}` }, net);

  const joinRes = withRetry(() => call('POST', `/api/queue/events/${EVENT}/queue/join`, null,
    Object.assign({ 'X-Captcha-Token': 'dev-pass' }, auth), 'join'));
  let ticket = (json(joinRes) || {}).data;
  if (!ticket) { gaveUp.add(1); return; }

  // poll: sunucunun önerdiği aralıkla (jitter'lı), en fazla MAX_WAIT_S
  const deadline = Date.now() + MAX_WAIT_S * 1000;
  let access = null;
  while (Date.now() < deadline) {
    sleep(Math.min(Math.max(ticket.retryAfterSeconds || 1, 1), 5) * (0.8 + Math.random() * 0.4));
    const res = withRetry(() => call('GET', `/api/queue/events/${EVENT}/queue/status`, null,
      Object.assign({ 'X-Queue-Token': ticket.queueToken }, auth), 'status'));
    const data = (json(res) || {}).data;
    if (!data) continue;
    ticket = data;
    if (data.status === 'SOLD_OUT') { queueSoldOut.add(1); return; }
    if (data.status === 'ADMITTED') { access = data.accessToken; break; }
  }
  if (!access) { gaveUp.add(1); return; }

  const orderId = buy(vu, user, access, auth);
  if (orderId) pay(user, orderId, auth);
}

// Boş koltukları doluluk bitmap'inden okur, rastgele 1-2 tanesini ister; çakışmada yeniden bakar.
function buy(vu, user, access, auth) {
  for (let attempt = 0; attempt < 40; attempt++) {
    const av = call('GET', `/api/catalog/events/${EVENT}/availability`, null, auth, 'availability');
    if (av.status !== 200) { sleep(1); continue; }
    const { free, held } = freeSeats(av);
    if (free.length === 0) {
      if (held === 0) { noSeatLeft.add(1); return null; }
      sleep(2 + Math.random() * 3); // koltuklar tutuluyor: ödenmezse süresi dolabilir
      continue;
    }
    const seats = pick(free, 1 + Math.floor(Math.random() * 2));
    const res = call('POST', `/api/booking/events/${EVENT}/holds`, JSON.stringify({ seatIds: seats, contactEmail: `${user}@example.com` }),
      Object.assign({ 'X-Access-Token': access, 'Idempotency-Key': `${user}-${attempt}`, 'Content-Type': 'application/json' }, auth), 'hold');
    holdDuration.add(res.timings.duration);
    if (res.status === 201 || res.status === 200) {
      holdsCreated.add(1);
      const d = (json(res) || {}).data;
      return d && (d.orderId || (d.order && d.order.orderId));
    }
    if (res.status === 409) { holdConflicts.add(1); continue; }
    if (res.status === 429) { sleep(1); continue; }
    if (res.status >= 500) { sleep(1); continue; }
    return null; // 4xx (ör. 422 limit): tekrar denemenin anlamı yok
  }
  gaveUp.add(1);
  return null;
}

function pay(user, orderId, auth) {
  const res = withRetry(() => call('POST', `/api/payments/orders/${orderId}/payments`, null,
    Object.assign({ 'Idempotency-Key': `pay-${user}` }, auth), 'pay'));
  if (res.status !== 202 && res.status !== 200) return;
  for (let i = 0; i < 60; i++) {
    sleep(1);
    const st = json(call('GET', `/api/booking/orders/${orderId}`, null, auth, 'order'));
    const order = st && st.data;
    if (order && order.status === 'PAID') {
      ordersPaid.add(1);
      seatsPaid.add(order.seatCount || (order.seatIds && order.seatIds.length) || 1);
      return;
    }
    if (order && (order.status === 'EXPIRED' || order.status === 'CANCELLED')) return;
  }
}
