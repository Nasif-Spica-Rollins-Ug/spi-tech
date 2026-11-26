import test from 'node:test';
import assert from 'node:assert/strict';
import { acquireWhatsAppInstanceLock } from '../src/whatsapp-instance-lock.js';

function createPool(results) {
  const calls = [];
  let releases = 0;
  const client = {
    async query(sql, params) {
      calls.push({ sql, params });
      const next = results.shift();
      if (next instanceof Error) throw next;
      return { rows: [{ locked: next }] };
    },
    release() { releases += 1; }
  };
  return { pool: { async connect() { return client; } }, calls, get releases() { return releases; } };
}

test('holds a dedicated PostgreSQL session lock until explicit release', async () => {
  const mock = createPool([true, true]);
  const release = await acquireWhatsAppInstanceLock(mock.pool);

  assert.equal(typeof release, 'function');
  assert.equal(mock.calls.length, 1);
  assert.match(mock.calls[0].sql, /pg_try_advisory_lock/);

  await release();
  await release();

  assert.equal(mock.calls.length, 2);
  assert.match(mock.calls[1].sql, /pg_advisory_unlock/);
  assert.equal(mock.releases, 1);
});

test('waits for an existing instance to release the lock before acquiring it', async () => {
  const mock = createPool([false, true]);
  let waits = 0;
  const release = await acquireWhatsAppInstanceLock(mock.pool, {
    retryMs: 1,
    wait: async () => { waits += 1; }
  });

  assert.equal(typeof release, 'function');
  assert.equal(waits, 1);
  assert.equal(mock.calls.length, 2);
  await release();
  assert.equal(mock.releases, 1);
});

test('releases its database client when shutdown is requested while waiting', async () => {
  const mock = createPool([false]);
  let shouldStop = false;
  const result = await acquireWhatsAppInstanceLock(mock.pool, {
    retryMs: 1,
    shouldStop: () => shouldStop,
    wait: async () => { shouldStop = true; }
  });

  assert.equal(result, null);
  assert.equal(mock.calls.length, 1);
  assert.equal(mock.releases, 1);
});

test('releases the dedicated client if the lock query fails', async () => {
  const mock = createPool([new Error('database unavailable')]);
  await assert.rejects(acquireWhatsAppInstanceLock(mock.pool), /database unavailable/);
  assert.equal(mock.releases, 1);
});
