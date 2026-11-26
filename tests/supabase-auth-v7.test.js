import test from 'node:test';
import assert from 'node:assert/strict';
import { useSupabaseAuthState } from '../src/supabase-auth.js';

function createFakePool() {
  const rows = new Map();
  return {
    rows,
    async query(sql, params = []) {
      if (sql.startsWith('SELECT id FROM')) return { rows: [] };
      if (sql.startsWith('SELECT value FROM')) {
        const value = rows.get(params[0]);
        return { rows: value === undefined ? [] : [{ value }] };
      }
      if (sql.startsWith('INSERT INTO')) {
        rows.set(params[0], JSON.parse(params[1]));
        return { rows: [], rowCount: 1 };
      }
      if (sql.startsWith('DELETE FROM')) {
        const deleted = rows.delete(params[0]);
        return { rows: [], rowCount: deleted ? 1 : 0 };
      }
      throw new Error('Unexpected SQL in auth-store test: ' + sql);
    }
  };
}

test('PostgreSQL auth store persists Baileys v7 LID and device key categories generically', async () => {
  const pool = createFakePool();
  const { state } = await useSupabaseAuthState(pool, '/missing-test-auth-folder');

  await state.keys.set({
    'lid-mapping': {
      'lid-user': { lid: 'lid-user@lid', pn: 'pn-user@s.whatsapp.net' }
    },
    'device-list': {
      'pn-user': ['0', '1']
    },
    tctoken: {
      'token-user': Buffer.from([1, 2, 3])
    }
  });

  const lidMappings = await state.keys.get('lid-mapping', ['lid-user']);
  const deviceLists = await state.keys.get('device-list', ['pn-user']);
  const tokens = await state.keys.get('tctoken', ['token-user']);

  assert.deepEqual(lidMappings['lid-user'], {
    lid: 'lid-user@lid',
    pn: 'pn-user@s.whatsapp.net'
  });
  assert.deepEqual(deviceLists['pn-user'], ['0', '1']);
  assert.deepEqual(tokens['token-user'], Buffer.from([1, 2, 3]));
});
