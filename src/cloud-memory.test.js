import test from 'node:test';
import assert from 'node:assert/strict';
import {
  parseCloudMemoryKey, encryptCloudMemoryBytes, decryptCloudMemoryBytes, extractCloudMemoryText,
  createIncomingMessageArchiveRecord, createOutgoingMessageArchiveRecord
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
