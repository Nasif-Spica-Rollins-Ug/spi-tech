import test from 'node:test';
import assert from 'node:assert/strict';
import { createGroupMembershipCache } from '../src/group-membership-cache.js';

test('caches successful group membership lookups within the TTL', async () => {
  let calls = 0;
  const cache = createGroupMembershipCache({ ttlMs: 60000, warn: () => {} });
  const sock = { async groupFetchAllParticipating() { calls += 1; return { groupA: {}, groupB: {} }; } };
  const first = await cache.get(sock, 1000);
  const second = await cache.get(sock, 2000);
  assert.deepEqual([...first].sort(), ['groupA', 'groupB']);
  assert.deepEqual([...second].sort(), ['groupA', 'groupB']);
  assert.equal(calls, 1);
});

test('uses bounded cached membership during rate-limit backoff', async () => {
  let calls = 0;
  const cache = createGroupMembershipCache({ ttlMs: 1000, staleMs: 120000, baseBackoffMs: 5000, warn: () => {} });
  const sock = { async groupFetchAllParticipating() { calls += 1; if (calls > 1) throw new Error('rate-overlimit'); return { groupA: {} }; } };
  await cache.get(sock, 1000);
  const stale = await cache.get(sock, 3000);
  const duringBackoff = await cache.get(sock, 4000);
  assert.deepEqual([...stale], ['groupA']);
  assert.deepEqual([...duringBackoff], ['groupA']);
  assert.equal(calls, 2);
});

test('does not invent membership when no successful lookup exists', async () => {
  let calls = 0;
  const cache = createGroupMembershipCache({ baseBackoffMs: 5000, warn: () => {} });
  const sock = { async groupFetchAllParticipating() { calls += 1; throw new Error('rate-overlimit'); } };
  assert.equal(await cache.get(sock, 1000), null);
  assert.equal(await cache.get(sock, 2000), null);
  assert.equal(calls, 1);
});
