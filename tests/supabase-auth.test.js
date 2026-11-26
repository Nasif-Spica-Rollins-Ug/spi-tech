import test from 'node:test';
import assert from 'node:assert/strict';
import { useSupabaseAuthState } from '../src/supabase-auth.js';

function createPool() {
  const rows = new Map();
  const pool = {
    async query(sql, params = []) {
      if (sql.startsWith('SELECT id FROM')) return { rows: [] };
      if (sql.startsWith('SELECT value')) {
        const row = rows.get(params[0]);
        return { rows: row ? [{ value: row }] : [] };
      }
      if (sql.startsWith('INSERT INTO')) {
        rows.set(params[0], JSON.parse(params[1]));
        return { rows: [], rowCount: 1 };
      }
      if (sql.startsWith('DELETE FROM')) {
        const existed = rows.delete(params[0]);
        return { rows: [], rowCount: existed ? 1 : 0 };
      }
      throw new Error('Unexpected SQL in auth-store test');
    }
  };
  return { pool, rows };
}

test('Supabase auth store persists and restores Signal key buffers', async () => {
  const { pool } = createPool();
  const { state } = await useSupabaseAuthState(pool, './missing-auth-test-folder');
  const original = { key: Buffer.from([1, 2, 3, 254]) };

  await state.keys.set({ session: { 'owner-device': original } });
  const restored = await state.keys.get('session', ['owner-device']);

  assert.deepEqual(restored['owner-device'].key, original.key);
  assert.ok(Buffer.isBuffer(restored['owner-device'].key));
});

test('Supabase auth store deletes Signal keys when Baileys writes null', async () => {
  const { pool } = createPool();
  const { state } = await useSupabaseAuthState(pool, './missing-auth-test-folder');

  await state.keys.set({ session: { 'owner-device': { key: Buffer.from([9]) } } });
  await state.keys.set({ session: { 'owner-device': null } });

  const restored = await state.keys.get('session', ['owner-device']);
  assert.equal(restored['owner-device'], null);
});

test('Supabase auth store completes queued writes before a subsequent read', async () => {
  const { pool } = createPool();
  const { state } = await useSupabaseAuthState(pool, './missing-auth-test-folder');
  const value = { key: Buffer.from([7, 8, 9]) };

  const write = state.keys.set({ 'pre-key': { '42': value } });
  const read = state.keys.get('pre-key', ['42']);
  await write;
  const restored = await read;

  assert.deepEqual(restored['42'].key, value.key);
});
