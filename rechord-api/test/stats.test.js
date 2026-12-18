import assert from 'node:assert/strict';
import test from 'node:test';
import { createStatsService } from '../lib/stats.js';

const idA = 'a'.repeat(64);
const idB = 'b'.repeat(64);

function fakeKv() {
  const sets = new Map();
  let calls = 0;
  let totalCommands = 0;
  return {
    get calls() { return calls; },
    get totalCommands() { return totalCommands; },
    async pipeline(commands) {
      calls++;
      totalCommands += commands.length;
      return commands.map(([cmd, key, member]) => {
        if (cmd === 'PFADD') {
          if (!sets.has(key)) sets.set(key, new Set());
          const s = sets.get(key);
          const before = s.size;
          s.add(member);
          return s.size > before ? 1 : 0;
        }
        if (cmd === 'PFCOUNT') {
          return sets.get(key)?.size ?? 0;
        }
        throw new Error(`Unsupported command ${cmd}`);
      });
    },
  };
}

test('ping uses exactly 3 commands and deduplicates reinstalls', async () => {
  const kv = fakeKv();
  const svc = createStatsService({ kv, statsToken: 'secret123', now: () => Date.UTC(2026, 11, 8, 12, 0, 0) });

  assert.equal((await svc.ping({ id: idA })).status, 204);
  assert.equal(kv.calls, 1);
  assert.equal(kv.totalCommands, 3);

  // Same hashed ID (e.g. reinstall) does not double-count.
  assert.equal((await svc.ping({ id: idA })).status, 204);
  assert.equal((await svc.ping({ id: idB })).status, 204);

  const sum = await svc.summary({ token: 'secret123' });
  assert.equal(sum.status, 200);
  assert.deepEqual(sum.body, { today: 2, this_month: 2, total: 2 });
});

test('summary rejects unauthorized requests before touching storage', async () => {
  const kv = fakeKv();
  const svc = createStatsService({ kv, statsToken: 'secret123' });

  assert.equal((await svc.summary({ token: 'wrong' })).status, 401);
  assert.equal((await svc.summary({ token: '' })).status, 401);
  assert.equal(kv.calls, 0);
});

test('ping rejects malformed IDs before touching storage', async () => {
  const kv = fakeKv();
  const svc = createStatsService({ kv, statsToken: 'secret123' });
  assert.equal((await svc.ping({ id: 'not-hex' })).status, 400);
  assert.equal(kv.calls, 0);
});

test('badge renders valid SVG using 1 command per read', async () => {
  const kv = fakeKv();
  const svc = createStatsService({ kv, statsToken: 'secret123', now: () => Date.UTC(2026, 11, 8, 12, 0, 0) });
  await svc.ping({ id: idA });
  const beforeCmds = kv.totalCommands;

  const badge = await svc.badge({ metric: 'month' });
  assert.equal(badge.status, 200);
  assert.equal(kv.totalCommands - beforeCmds, 1);
  assert.match(badge.svg, /monthly users/);
  assert.match(badge.svg, />1</);
});
