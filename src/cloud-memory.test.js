import test from 'node:test';
import assert from 'node:assert/strict';
import {
  parseCloudMemoryKey, encryptCloudMemoryBytes, decryptCloudMemoryBytes, extractCloudMemoryText,
  createIncomingMessageArchiveRecord, createOutgoingMessageArchiveRecord, resolveCloudMemoryStorageConfig, getCloudMemoryConfigurationStatus, isCloudMemoryQueueAvailable
} from './cloud-memory.js';

test('encryption key parser accepts 32-byte hex and base64 keys', () => {
  assert.equal(parseCloudMemoryKey('a'.repeat(64)).length, 32);
  assert.equal(parseCloudMemoryKey(Buffer.alloc(32, 2).toString('base64')).length, 32);
  assert.equal(parseCloudMemoryKey('invalid'), null);
});
test('AES-GCM encryption authenticates and restores archive bytes', () => {
  const key = Buffer.alloc(32, 11);
  const encrypted = encryptCloudMemoryBytes(Buffer.from('complete conversation'), key);
  assert.equal(decryptCloudMemoryBytes(encrypted, key).toString('utf8'), 'complete conversation');
  const corrupted = Buffer.from(encrypted);
  corrupted[corrupted.length - 1] ^= 1;
  assert.throws(() => decryptCloudMemoryBytes(corrupted, key));
});
test('extracts full text and captions from WhatsApp messages', () => {
  assert.equal(extractCloudMemoryText({ conversation: 'Preserve every original word.' }), 'Preserve every original word.');
  assert.equal(extractCloudMemoryText({ imageMessage: { caption: 'A photo caption' } }), 'A photo caption');
});
test('incoming group record preserves identity, message ID and timestamp', () => {
  const record = createIncomingMessageArchiveRecord({
    key: { remoteJid: '120363000000000000@g.us', participant: '256700000001@s.whatsapp.net', id: 'MSG-1' },
    pushName: 'Sarah', messageTimestamp: 1796726142, message: { conversation: 'Meeting tomorrow at 10.' }
  });
  assert.equal(record.scope, 'group');
  assert.equal(record.senderName, 'Sarah');
  assert.equal(record.senderId, '256700000001@s.whatsapp.net');
  assert.equal(record.messageId, 'MSG-1');
  assert.equal(record.timestamp, new Date(1796726142 * 1000).toISOString());
  assert.equal(record.text, 'Meeting tomorrow at 10.');
});
test('private messages are classified separately and broadcasts are excluded', () => {
  assert.equal(createIncomingMessageArchiveRecord({ key: { remoteJid: '256700000001@s.whatsapp.net' }, message: { conversation: 'Hi' } }).scope, 'private');
  assert.equal(createIncomingMessageArchiveRecord({ key: { remoteJid: 'status@broadcast' } }), null);
});
test('outgoing replies are archived and status broadcasts are excluded', () => {
  const record = createOutgoingMessageArchiveRecord({ recipient: '120363000000000000@g.us', ownJid: '256700000099@s.whatsapp.net', sent: { key: { id: 'OUT-1' } }, payload: { text: 'I remember.' } });
  assert.equal(record.direction, 'outgoing');
  assert.equal(record.senderName, 'Spi_tech');
  assert.equal(record.text, 'I remember.');
  assert.equal(createOutgoingMessageArchiveRecord({ recipient: 'status@broadcast', payload: { text: 'status' } }), null);
});


test('R2 config accepts the existing Cloudflare account ID and explicit provider selection', () => {
  const env = {
    CLOUD_MEMORY_PROVIDER: 'r2',
    CLOUD_MEMORY_ENCRYPTION_KEY: Buffer.alloc(32, 7).toString('base64'),
    CLOUDFLARE_ACCOUNT_ID: 'a'.repeat(32),
    CLOUDFLARE_R2_ACCESS_KEY_ID: 'r2-access-key',
    CLOUDFLARE_R2_SECRET_ACCESS_KEY: 'r2-secret-key',
    CLOUDFLARE_R2_BUCKET: 'spi-tech-memory'
  };
  const config = resolveCloudMemoryStorageConfig(env);
  assert.equal(config.provider, 'r2');
  assert.equal(config.endpoint.origin, 'https://' + 'a'.repeat(32) + '.r2.cloudflarestorage.com');
  assert.equal(config.bucket, 'spi-tech-memory');
  assert.equal(config.region, 'auto');
});

test('explicit R2 selection overrides legacy generic S3 provider detection', () => {
  const env = {
    CLOUD_MEMORY_PROVIDER: 'r2',
    CLOUD_MEMORY_ENCRYPTION_KEY: Buffer.alloc(32, 8).toString('hex'),
    CLOUD_MEMORY_S3_ENDPOINT: 'https://legacy-storage.example',
    CLOUD_MEMORY_S3_ACCESS_KEY_ID: 'legacy-access',
    CLOUD_MEMORY_S3_SECRET_ACCESS_KEY: 'legacy-secret',
    CLOUD_MEMORY_S3_BUCKET: 'legacy-bucket',
    CLOUDFLARE_ACCOUNT_ID: 'b'.repeat(32),
    CLOUDFLARE_R2_ACCESS_KEY_ID: 'r2-access',
    CLOUDFLARE_R2_SECRET_ACCESS_KEY: 'r2-secret',
    CLOUDFLARE_R2_BUCKET: 'spi-tech-memory'
  };
  assert.equal(resolveCloudMemoryStorageConfig(env).provider, 'r2');
});


test('Cloud Memory diagnostic reports missing R2 fields without revealing secret values', () => {
  const status = getCloudMemoryConfigurationStatus({
    CLOUD_MEMORY_PROVIDER: 'r2',
    CLOUDFLARE_ACCOUNT_ID: 'c'.repeat(32),
    CLOUD_MEMORY_ENCRYPTION_KEY: Buffer.alloc(32, 3).toString('hex'),
    DATABASE_URL: 'postgres://example.invalid/db'
  });
  assert.equal(status.configured, false);
  assert.equal(status.provider, 'r2');
  assert.deepEqual(status.missing, ['CLOUDFLARE_R2_ACCESS_KEY_ID', 'CLOUDFLARE_R2_SECRET_ACCESS_KEY', 'CLOUDFLARE_R2_BUCKET']);
  assert.equal(JSON.stringify(status).includes('example.invalid'), false);
});


test('encrypted Cloud Memory staging remains available without object-storage credentials', () => {
  const env = {
    DATABASE_URL: 'postgres://example.invalid/db',
    CLOUD_MEMORY_ENCRYPTION_KEY: Buffer.alloc(32, 9).toString('hex')
  };
  assert.equal(isCloudMemoryQueueAvailable(env), true);
  assert.equal(isCloudMemoryQueueAvailable({ ...env, CLOUD_MEMORY_ENCRYPTION_KEY: 'invalid' }), false);
  assert.equal(isCloudMemoryQueueAvailable({ CLOUD_MEMORY_ENCRYPTION_KEY: env.CLOUD_MEMORY_ENCRYPTION_KEY }), false);
});
