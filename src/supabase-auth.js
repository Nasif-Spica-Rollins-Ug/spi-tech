import { readFile, readdir } from 'node:fs/promises';
import path from 'node:path';
import { BufferJSON, initAuthCreds, proto } from '@whiskeysockets/baileys';

let authWriteQueue = Promise.resolve();
function serializeAuthWrite(operation) {
  const result = authWriteQueue.then(operation);
  authWriteQueue = result.catch(() => {});
  return result;
}

/**
 * Supabase-backed Baileys auth storage.
 * Table: public.whatsapp_auth(id TEXT PRIMARY KEY, value JSONB NOT NULL).
 * IDs mirror Baileys multi-file auth filenames for one-time migration.
 */
export async function useSupabaseAuthState(pool, folder = './auth_info') {
  const safeId = (file) => file.replace(/\//g, '__').replace(/:/g, '-');

  const readData = async (file) => {
    // Signal key reads must not overtake writes already queued by Baileys.
    // This gives the custom store read-after-write consistency across concurrent events.
    await authWriteQueue;
    const result = await pool.query('SELECT value FROM public.whatsapp_auth WHERE id = $1', [safeId(file)]);
    if (!result.rows.length) return null;
    return JSON.parse(JSON.stringify(result.rows[0].value), BufferJSON.reviver);
  };

  const writeData = (file, value) => serializeAuthWrite(async () => {
    const id = safeId(file);
    if (value == null) {
      await pool.query('DELETE FROM public.whatsapp_auth WHERE id = $1', [id]);
      return;
    }
    const serialized = JSON.stringify(value, BufferJSON.replacer);
    await pool.query(
      'INSERT INTO public.whatsapp_auth (id, value, updated_at) VALUES ($1, $2::jsonb, NOW()) ON CONFLICT (id) DO UPDATE SET value = EXCLUDED.value, updated_at = NOW()',
      [id, serialized]
    );
  });

  // Fail startup if the expected table or database permissions are unavailable.
  await pool.query('SELECT id FROM public.whatsapp_auth LIMIT 1');
  let creds = await readData('creds.json');

  // On first DB-backed startup, preserve any existing local Render auth files.
  // Never overwrite an already-present Supabase session.
  if (!creds) {
    try {
      const files = await readdir(folder);
      for (const file of files) {
        if (!file.endsWith('.json')) continue;
        const raw = await readFile(path.join(folder, file), 'utf8');
        const value = JSON.parse(raw, BufferJSON.reviver);
        await writeData(file, value);
      }
      creds = await readData('creds.json');
    } catch (error) {
      if (error.code !== 'ENOENT') throw error;
    }
  }

  if (!creds) {
    creds = initAuthCreds();
    await writeData('creds.json', creds);
  }

  const keys = {
    get: async (type, ids) => {
      const data = {};
      await Promise.all(ids.map(async (id) => {
        let value = await readData(type + '-' + id + '.json');
        if (type === 'app-state-sync-key' && value) {
          value = proto.Message.AppStateSyncKeyData.create(value);
        }
        data[id] = value;
      }));
      return data;
    },
    set: async (data) => {
      const tasks = [];
      for (const category in data) {
        for (const id in data[category]) {
          tasks.push(writeData(category + '-' + id + '.json', data[category][id]));
        }
      }
      await Promise.all(tasks);
    }
  };

  return { state: { creds, keys }, saveCreds: () => writeData('creds.json', creds) };
}

/**
 * Remove only the saved Baileys auth records after WhatsApp explicitly
 * reports the session as logged out. The table is dedicated to this bot's
 * WhatsApp auth state; the table itself and its schema remain untouched.
 */
export async function clearSupabaseAuthState(pool) {
  // Serialize the destructive reset behind every pending credential write. This
  // prevents an in-flight creds/key update from racing with a session reset.
  return serializeAuthWrite(async () => {
    const result = await pool.query('DELETE FROM public.whatsapp_auth');
    return result.rowCount ?? 0;
  });
}
