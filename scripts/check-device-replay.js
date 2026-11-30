import assert from 'node:assert/strict';
import { createHash, generateKeyPairSync, randomBytes, sign } from 'node:crypto';
import express from 'express';
import { Pool } from 'pg';

if (!process.env.DATABASE_URL) {
  throw new Error('DATABASE_URL is required for the device replay integration check.');
}

const digest = (value) => createHash('sha256').update(String(value)).digest('hex');
const { privateKey, publicKey } = generateKeyPairSync('ec', { namedCurve: 'prime256v1' });
const publicKeyEncoded = publicKey.export({ type: 'spki', format: 'der' }).toString('base64');
const moduleA = await import('../src/device-gateway.js?instance=device-a');
let serverA;
let serverB;
let moduleB;
let deviceId;
let requestId;
let baseUrlA;
let baseUrlB;

async function listen(moduleRef) {
  const app = express();
  app.use(express.json());
  moduleRef.registerDeviceGateway(app);
  const server = app.listen(0, '127.0.0.1');
  await new Promise((resolve) => server.once('listening', resolve));
  return { server, baseUrl: `http://127.0.0.1:${server.address().port}` };
}

async function closeServer(server) {
  if (!server) return;
  await new Promise((resolve, reject) => server.close((error) => error ? reject(error) : resolve()));
}

function signedHeaders(method, path, body, nonce) {
  const timestamp = String(Date.now());
  const canonical = [deviceId, timestamp, nonce, method, path, digest(body)].join('\n');
  const signature = sign('sha256', Buffer.from(canonical), privateKey).toString('base64');
  return {
    'x-device-id': deviceId,
    'x-device-timestamp': timestamp,
    'x-device-nonce': nonce,
    'x-device-signature': signature
  };
}

async function poll(baseUrl, headers) {
  return fetch(`${baseUrl}/api/device/commands/next`, { headers });
}

try {
  ({ server: serverA, baseUrl: baseUrlA } = await listen(moduleA));
  const pairingResponse = await fetch(`${baseUrlA}/api/device/pair/start`, {
    method: 'POST',
    headers: { 'content-type': 'application/json' },
    body: JSON.stringify({ publicKey: publicKeyEncoded, deviceName: 'CI replay test device' })
  });
  assert.equal(pairingResponse.status, 201);
  const pairing = await pairingResponse.json();
  requestId = pairing.requestId;
  const paired = await moduleA.confirmDevicePairing(pairing.code);
  assert.equal(paired.ok, true);
  deviceId = paired.deviceId;

  const path = '/api/device/commands/next';
  const nonce = randomBytes(16).toString('hex');
  const replayHeaders = signedHeaders('GET', path, '', nonce);
  const first = await poll(varBaseA, replayHeaders);
  assert.equal(first.status, 200, 'a valid signed request must be accepted');
  const duplicate = await poll(varBaseA, replayHeaders);
  assert.equal(duplicate.status, 409, 'a duplicate nonce must be rejected');

  await closeServer(serverA);
  serverA = null;
  await moduleA.closeDeviceGateway();

  moduleB = await import('../src/device-gateway.js?instance=device-b');
  ({ server: serverB, baseUrl: baseUrlB } = await listen(moduleB));
  const afterRestart = await poll(baseUrlB, replayHeaders);
  assert.equal(afterRestart.status, 409, 'the replay record must survive a process restart');

  const freshNonce = randomBytes(16).toString('hex');
  const freshRequest = await poll(varBaseB, signedHeaders('GET', path, '', freshNonce));
  assert.equal(freshRequest.status, 200, 'a fresh signed request must still work after restart');

  console.log('PostgreSQL device replay check passed: duplicates were rejected before and after restart.');
} finally {
  await closeServer(serverA);
  await closeServer(serverB);
  await moduleA.closeDeviceGateway();
  if (moduleB) await moduleB.closeDeviceGateway();
  if (deviceId || requestId) {
    const cleanup = new Pool({
      connectionString: process.env.DATABASE_URL,
      ssl: process.env.DATABASE_SSL === 'false' ? false : { rejectUnauthorized: false }
    });
    try {
      if (deviceId) await cleanup.query('DELETE FROM public.spi_tech_android_devices WHERE id = $1', [deviceId]);
      if (requestId) await cleanup.query('DELETE FROM public.spi_tech_device_pairing_requests WHERE request_hash = $1', [digest(requestId)]);
    } finally {
      await cleanup.end();
    }
  }
}
