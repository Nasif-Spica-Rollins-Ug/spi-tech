import { createHash, randomBytes, randomInt, createPublicKey } from 'node:crypto';
import { Pool } from 'pg';

let pool = null;
let tablesReady = null;
const startAttempts = new Map();

function database() {
  if (!process.env.DATABASE_URL) throw new Error('Device pairing requires the existing DATABASE_URL database.');
  if (!pool) {
    pool = new Pool({
      connectionString: process.env.DATABASE_URL,
      max: 2,
      idleTimeoutMillis: 30000,
      connectionTimeoutMillis: 10000,
      ssl: process.env.DATABASE_SSL === 'false' ? false : { rejectUnauthorized: false }
    });
  }
  return pool;
}

function digest(value) {
  return createHash('sha256').update(String(value)).digest('hex');
}

export function validateDevicePublicKey(encoded) {
  if (typeof encoded !== 'string' || encoded.length < 80 || encoded.length > 2048) return null;
  let bytes;
  try {
    bytes = Buffer.from(encoded, 'base64');
    if (bytes.toString('base64').replace(/=+$/, '') !== encoded.replace(/=+$/, '')) return null;
    const key = createPublicKey({ key: bytes, format: 'der', type: 'spki' });
    if (key.asymmetricKeyType !== 'ec' || key.asymmetricKeyDetails?.namedCurve !== 'prime256v1') return null;
    return key.export({ type: 'spki', format: 'pem' });
  } catch {
    return null;
  }
}

async function ensureTables(db) {
  if (!tablesReady) {
    tablesReady = (async () => {
      await db.query(`
        CREATE TABLE IF NOT EXISTS public.spi_tech_device_pairing_requests (
          request_hash text PRIMARY KEY,
          code_hash text NOT NULL UNIQUE,
          public_key_pem text NOT NULL,
          device_name text NOT NULL,
          created_at timestamptz NOT NULL DEFAULT now(),
          expires_at timestamptz NOT NULL,
          paired_device_id text
        )
      `);
      await db.query(`
        CREATE TABLE IF NOT EXISTS public.spi_tech_android_devices (
          id text PRIMARY KEY,
          public_key_pem text NOT NULL,
          device_name text NOT NULL,
          created_at timestamptz NOT NULL DEFAULT now(),
          last_seen_at timestamptz,
          revoked_at timestamptz
        )
      `);
    })().catch((error) => {
      tablesReady = null;
      throw error;
    });
  }
  return tablesReady;
}

function allowStart(ip) {
  const now = Date.now();
  const key = String(ip || 'unknown');
  const recent = (startAttempts.get(key) || []).filter((time) => now - time < 10 * 60 * 1000);
  if (recent.length >= 5) return false;
  recent.push(now);
  startAttempts.set(key, recent);
  if (startAttempts.size > 1000) {
    for (const [candidate, times] of startAttempts) {
      if (!times.some((time) => now - time < 10 * 60 * 1000)) startAttempts.delete(candidate);
    }
  }
  return true;
}

export function registerDeviceGateway(app) {
  app.post('/api/device/pair/start', async (req, res) => {
    try {
      if (!allowStart(req.ip)) return res.status(429).json({ error: 'Too many pairing attempts. Try again later.' });
      const publicKeyPem = validateDevicePublicKey(req.body?.publicKey);
      if (!publicKeyPem) return res.status(400).json({ error: 'A valid Android Keystore P-256 public key is required.' });
      const deviceName = String(req.body?.deviceName || 'Android phone').replace(/[\r\n\0]/g, '').trim().slice(0, 80) || 'Android phone';
      const requestId = randomBytes(32).toString('hex');
      const code = String(randomInt(10000000, 100000000));
      const db = database();
      await ensureTables(db);
      await db.query('DELETE FROM public.spi_tech_device_pairing_requests WHERE expires_at < now() - interval \'1 day\'');
      await db.query(
        'INSERT INTO public.spi_tech_device_pairing_requests (request_hash, code_hash, public_key_pem, device_name, expires_at) VALUES ($1, $2, $3, $4, now() + interval \'5 minutes\')',
        [digest(requestId), digest(code), publicKeyPem, deviceName]
      );
      return res.status(201).json({ requestId, code, expiresInSeconds: 300 });
    } catch (error) {
      console.error('Device pairing start failed:', error.message);
      return res.status(503).json({ error: 'Secure pairing is temporarily unavailable.' });
    }
  });

  app.get('/api/device/pair/status', async (req, res) => {
    try {
      const requestId = String(req.query.requestId || '');
      if (!/^[a-f0-9]{64}$/.test(requestId)) return res.status(400).json({ error: 'Invalid pairing request.' });
      const db = database();
      await ensureTables(db);
      const result = await db.query(
        'SELECT paired_device_id, expires_at FROM public.spi_tech_device_pairing_requests WHERE request_hash = $1',
        [digest(requestId)]
      );
      const request = result.rows[0];
      if (!request) return res.status(404).json({ error: 'Pairing request not found.' });
      if (request.paired_device_id) return res.json({ status: 'paired', deviceId: request.paired_device_id });
      if (new Date(request.expires_at).getTime() <= Date.now()) return res.json({ status: 'expired' });
      return res.json({ status: 'pending' });
    } catch (error) {
      console.error('Device pairing status failed:', error.message);
      return res.status(503).json({ error: 'Pairing status is temporarily unavailable.' });
    }
  });
}

export async function confirmDevicePairing(code) {
  const normalized = String(code || '').trim();
  if (!/^\d{8}$/.test(normalized)) return { ok: false, reason: 'invalid' };
  const db = database();
  await ensureTables(db);
  const client = await db.connect();
  try {
    await client.query('BEGIN');
    const found = await client.query(
      'SELECT request_hash, public_key_pem, device_name FROM public.spi_tech_device_pairing_requests WHERE code_hash = $1 AND expires_at > now() AND paired_device_id IS NULL FOR UPDATE',
      [digest(normalized)]
    );
    const pending = found.rows[0];
    if (!pending) {
      await client.query('ROLLBACK');
      return { ok: false, reason: 'expired_or_invalid' };
    }
    const deviceId = 'abbie_' + randomBytes(12).toString('hex');
    await client.query(
      'INSERT INTO public.spi_tech_android_devices (id, public_key_pem, device_name) VALUES ($1, $2, $3)',
      [deviceId, pending.public_key_pem, pending.device_name]
    );
    await client.query(
      'UPDATE public.spi_tech_device_pairing_requests SET paired_device_id = $2 WHERE request_hash = $1',
      [pending.request_hash, deviceId]
    );
    await client.query('COMMIT');
    return { ok: true, deviceId, deviceName: pending.device_name };
  } catch (error) {
    await client.query('ROLLBACK').catch(() => {});
    throw error;
  } finally {
    client.release();
  }
}

export async function closeDeviceGateway() {
  if (!pool) return;
  const active = pool;
  pool = null;
  tablesReady = null;
  await active.end();
}
