import { timingSafeEqual } from 'node:crypto';

const HASH_HEX_LENGTH = 64;
const MAX_BODY_BYTES = 8 * 1024;
const PING_RATE_PER_MIN = 10;
const PING_RATE_MAX_IPS = 2_000;

function isValidFingerprint(fp) {
  return typeof fp === 'string' && fp.length === HASH_HEX_LENGTH && /^[0-9a-f]{64}$/.test(fp);
}

function clientIp(req) {
  const fwd = req.headers?.['x-forwarded-for'];
  if (typeof fwd === 'string' && fwd.trim()) {
    return fwd.split(',')[0].trim();
  }
  const real = req.headers?.['x-real-ip'];
  if (typeof real === 'string' && real.trim()) return real.trim();
  return req.socket?.remoteAddress || '';
}

async function readJsonBody(req) {
  let body;
  try {
    body = req.body;
  } catch {
    return { ok: false, status: 422, error: 'invalid_json' };
  }
  if (body && typeof body === 'object' && !Buffer.isBuffer(body)) {
    return { ok: true, value: body };
  }
  if (typeof body === 'string') {
    if (Buffer.byteLength(body, 'utf8') > MAX_BODY_BYTES) {
      return { ok: false, status: 413, error: 'request_too_large' };
    }
    try {
      return { ok: true, value: JSON.parse(body) };
    } catch {
      return { ok: false, status: 422, error: 'invalid_json' };
    }
  }
  const chunks = [];
  let total = 0;
  for await (const chunk of req) {
    const buf = Buffer.isBuffer(chunk) ? chunk : Buffer.from(chunk);
    total += buf.length;
    if (total > MAX_BODY_BYTES) {
      return { ok: false, status: 413, error: 'request_too_large' };
    }
    chunks.push(buf);
  }
  try {
    return { ok: true, value: JSON.parse(Buffer.concat(chunks).toString('utf8')) };
  } catch {
    return { ok: false, status: 422, error: 'invalid_json' };
  }
}

function sendJson(res, status, body) {
  res.setHeader('Content-Type', 'application/json; charset=utf-8');
  res.setHeader('Cache-Control', 'no-store');
  res.status(status).send(JSON.stringify(body));
}

export function utcDayKey(nowMs = Date.now()) {
  const d = new Date(nowMs);
  const y = d.getUTCFullYear();
  const m = String(d.getUTCMonth() + 1).padStart(2, '0');
  const day = String(d.getUTCDate()).padStart(2, '0');
  return `${y}-${m}-${day}`;
}

export function utcMonthKey(nowMs = Date.now()) {
  const d = new Date(nowMs);
  const y = d.getUTCFullYear();
  const m = String(d.getUTCMonth() + 1).padStart(2, '0');
  return `${y}-${m}`;
}

/**
 * Minimal REST KV pipeline client (zero npm dependencies).
 */
export function createStatsKvClient(env = process.env, fetchImpl = fetch) {
  const baseUrl = (env.UPSTASH_REDIS_REST_URL || env.KV_REST_API_URL || '').trim().replace(/\/+$/, '');
  const token = (env.UPSTASH_REDIS_REST_TOKEN || env.KV_REST_API_TOKEN || '').trim();
  if (!baseUrl || !token) return null;

  async function pipeline(commands) {
    const res = await fetchImpl(`${baseUrl}/pipeline`, {
      method: 'POST',
      headers: {
        Authorization: `Bearer ${token}`,
        'Content-Type': 'application/json',
      },
      body: JSON.stringify(commands),
      signal: AbortSignal.timeout(8_000),
    });
    if (!res.ok) throw new Error(`KV HTTP ${res.status}`);
    const data = await res.json();
    if (!Array.isArray(data)) throw new Error('KV pipeline malformed response');
    return data.map((item) => {
      if (item && typeof item === 'object' && item.error) {
        throw new Error(`KV error: ${item.error}`);
      }
      return item?.result ?? null;
    });
  }

  return { pipeline };
}

function constantTimeEquals(a, b) {
  if (typeof a !== 'string' || typeof b !== 'string' || a.length === 0 || b.length === 0) return false;
  const bufA = Buffer.from(a, 'utf8');
  const bufB = Buffer.from(b, 'utf8');
  if (bufA.length !== bufB.length) return false;
  return timingSafeEqual(bufA, bufB);
}

function escapeXml(value) {
  return String(value)
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;');
}

export function renderBadgeSvg(label, value, color) {
  const safeLabel = escapeXml(label);
  const safeValue = escapeXml(value);
  const labelWidth = Math.max(44, Math.round(safeLabel.length * 6.5) + 14);
  const valueWidth = Math.max(30, Math.round(safeValue.length * 6.8) + 14);
  const totalWidth = labelWidth + valueWidth;
  const labelX = Math.round(labelWidth / 2);
  const valueX = Math.round(labelWidth + valueWidth / 2);
  return [
    `<svg xmlns="http://www.w3.org/2000/svg" width="${totalWidth}" height="20" role="img" aria-label="${safeLabel}: ${safeValue}">`,
    `<linearGradient id="s" x2="0" y2="100%"><stop offset="0" stop-color="#bbb" stop-opacity=".1"/><stop offset="1" stop-opacity=".1"/></linearGradient>`,
    `<clipPath id="r"><rect width="${totalWidth}" height="20" rx="3" fill="#fff"/></clipPath>`,
    `<g clip-path="url(#r)"><rect width="${labelWidth}" height="20" fill="#555"/><rect x="${labelWidth}" width="${valueWidth}" height="20" fill="${color}"/><rect width="${totalWidth}" height="20" fill="url(#s)"/></g>`,
    `<g fill="#fff" text-anchor="middle" font-family="Verdana,Geneva,DejaVu Sans,sans-serif" font-size="11">`,
    `<text x="${labelX}" y="15" fill="#010101" fill-opacity=".3">${safeLabel}</text>`,
    `<text x="${labelX}" y="14">${safeLabel}</text>`,
    `<text x="${valueX}" y="15" fill="#010101" fill-opacity=".3">${safeValue}</text>`,
    `<text x="${valueX}" y="14">${safeValue}</text>`,
    `</g></svg>`,
  ].join('');
}

const BADGE_METRICS = {
  today: { label: 'daily users', color: '#007ec6' },
  month: { label: 'monthly users', color: '#007ec6' },
  total: { label: 'total devices', color: '#7c3aed' },
};

export function createStatsService({ kv, statsToken = '', now = () => Date.now(), pingRatePerMinute = PING_RATE_PER_MIN }) {
  const ipHits = new Map();

  function allowPingIp(ip) {
    if (!ip || pingRatePerMinute <= 0) return true;
    const bucket = Math.floor(now() / 60_000);
    const entry = ipHits.get(ip);
    if (!entry || entry.bucket !== bucket) {
      if (ipHits.size >= PING_RATE_MAX_IPS) ipHits.clear();
      ipHits.set(ip, { bucket, count: 1 });
      return true;
    }
    entry.count += 1;
    return entry.count <= pingRatePerMinute;
  }

  async function ping({ id, ip = '' }) {
    const clean = typeof id === 'string' ? id.trim().toLowerCase() : '';
    if (!isValidFingerprint(clean)) {
      return { status: 400, body: { error: 'invalid_request', message: 'Invalid device ID.' } };
    }
    if (!allowPingIp(ip)) {
      return { status: 429, body: { error: 'rate_limited', message: 'Too many requests.' } };
    }
    if (!kv) {
      return { status: 503, body: { error: 'storage_unavailable', message: 'Stats storage is not configured.' } };
    }
    const ts = now();
    const dauKey = `stats:dau:${utcDayKey(ts)}`;
    const mauKey = `stats:mau:${utcMonthKey(ts)}`;
    try {
      await kv.pipeline([
        ['PFADD', dauKey, clean],
        ['PFADD', mauKey, clean],
        ['PFADD', 'stats:total', clean],
      ]);
      return { status: 204, body: null };
    } catch {
      return { status: 503, body: { error: 'storage_unavailable', message: 'Stats storage is temporarily unavailable.' } };
    }
  }

  async function summary({ token }) {
    const expected = (statsToken || '').trim();
    if (!expected) {
      return { status: 501, body: { error: 'stats_not_configured', message: 'STATS_TOKEN is not configured.' } };
    }
    if (!constantTimeEquals(token || '', expected)) {
      return { status: 401, body: { error: 'unauthorized', message: 'Unauthorized.' } };
    }
    if (!kv) {
      return { status: 503, body: { error: 'storage_unavailable', message: 'Stats storage is not configured.' } };
    }
    const ts = now();
    try {
      const [today, month, total] = await kv.pipeline([
        ['PFCOUNT', `stats:dau:${utcDayKey(ts)}`],
        ['PFCOUNT', `stats:mau:${utcMonthKey(ts)}`],
        ['PFCOUNT', 'stats:total'],
      ]);
      return {
        status: 200,
        body: {
          today: Number(today) || 0,
          this_month: Number(month) || 0,
          total: Number(total) || 0,
        },
      };
    } catch {
      return { status: 503, body: { error: 'storage_unavailable', message: 'Stats storage is temporarily unavailable.' } };
    }
  }

  async function badge({ metric }) {
    const key = metric === 'today' || metric === 'total' ? metric : 'month';
    const meta = BADGE_METRICS[key];
    if (!kv) {
      return { status: 200, cacheable: false, svg: renderBadgeSvg(meta.label, 'n/a', '#9f9f9f') };
    }
    const ts = now();
    const redisKey = key === 'today'
      ? `stats:dau:${utcDayKey(ts)}`
      : key === 'total'
        ? 'stats:total'
        : `stats:mau:${utcMonthKey(ts)}`;
    try {
      const [count] = await kv.pipeline([['PFCOUNT', redisKey]]);
      return { status: 200, cacheable: true, svg: renderBadgeSvg(meta.label, String(Number(count) || 0), meta.color) };
    } catch {
      return { status: 200, cacheable: false, svg: renderBadgeSvg(meta.label, 'n/a', '#9f9f9f') };
    }
  }

  return { ping, summary, badge };
}

let defaultStatsService = null;
function getDefaultStatsService() {
  if (!defaultStatsService) {
    defaultStatsService = createStatsService({
      kv: createStatsKvClient(process.env),
      statsToken: process.env.STATS_TOKEN || '',
    });
  }
  return defaultStatsService;
}

function extractToken(req) {
  const auth = req.headers?.authorization;
  if (typeof auth === 'string' && auth.toLowerCase().startsWith('bearer ')) {
    return auth.slice(7).trim();
  }
  if (req.query && typeof req.query.token === 'string') {
    return req.query.token.trim();
  }
  try {
    const parsed = new URL(req.url || '/', 'http://localhost');
    return (parsed.searchParams.get('token') || '').trim();
  } catch {
    return '';
  }
}

function extractMetric(req) {
  if (req.query && typeof req.query.metric === 'string') {
    return req.query.metric.trim().toLowerCase();
  }
  try {
    const parsed = new URL(req.url || '/', 'http://localhost');
    return (parsed.searchParams.get('metric') || 'month').trim().toLowerCase();
  } catch {
    return 'month';
  }
}

export async function handleStatsPing(req, res) {
  if (req.method !== 'POST') {
    res.setHeader('Allow', 'POST');
    sendJson(res, 405, { error: 'method_not_allowed', message: 'Use POST.' });
    return;
  }
  const parsed = await readJsonBody(req);
  if (!parsed.ok) {
    sendJson(res, parsed.status, { error: parsed.error, message: 'Invalid JSON request body.' });
    return;
  }
  const result = await getDefaultStatsService().ping({ id: parsed.value?.id, ip: clientIp(req) });
  if (result.status === 204) {
    res.setHeader('Cache-Control', 'no-store');
    res.status(204).end();
    return;
  }
  sendJson(res, result.status, result.body);
}

export async function handleStatsSummary(req, res) {
  if (req.method !== 'GET') {
    res.setHeader('Allow', 'GET');
    sendJson(res, 405, { error: 'method_not_allowed', message: 'Use GET.' });
    return;
  }
  const result = await getDefaultStatsService().summary({ token: extractToken(req) });
  sendJson(res, result.status, result.body);
}

export async function handleStatsBadge(req, res) {
  if (req.method !== 'GET') {
    res.setHeader('Allow', 'GET');
    sendJson(res, 405, { error: 'method_not_allowed', message: 'Use GET.' });
    return;
  }
  const result = await getDefaultStatsService().badge({ metric: extractMetric(req) });
  res.setHeader('Content-Type', 'image/svg+xml; charset=utf-8');
  res.setHeader(
    'Cache-Control',
    result.cacheable ? 'public, max-age=300, s-maxage=900, stale-while-revalidate=900' : 'no-store',
  );
  res.status(result.status).send(result.svg);
}
