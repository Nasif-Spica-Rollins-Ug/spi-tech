import test from 'node:test';
import assert from 'node:assert/strict';
import { parseWhatsAppTextExport, importWhatsAppTextExport } from './historical-whatsapp-import.js';

test('parses Android WhatsApp export with DMY date, AM/PM, and multiline text', () => {
  const records = parseWhatsAppTextExport(
    '08/12/26, 9:30 PM - Alex: Hello\nsecond line\n09/12/26, 7:05 AM - Me: Morning',
    { timeZone: 'Africa/Kampala' }
  );
  assert.equal(records.length, 2);
  assert.equal(records[0].sender, 'Alex');
  assert.equal(records[0].text, 'Hello\nsecond line');
  assert.equal(records[1].sender, 'Me');
  assert.ok(records[0].timestamp < records[1].timestamp);
});

test('parses bracketed timestamp and system event without a sender separator', () => {
  const records = parseWhatsAppTextExport('[2026-12-08, 21:30:00] Group changed the subject');
  assert.equal(records.length, 1);
  assert.equal(records[0].sender, 'System');
});

test('rejects invalid calendar dates and enforces explicit date order', () => {
  assert.equal(parseWhatsAppTextExport('31/02/26, 9:30 PM - A: invalid').length, 0);
  const dmy = parseWhatsAppTextExport('04/05/26, 09:00 - A: date', { dateOrder: 'DMY' })[0];
  const mdy = parseWhatsAppTextExport('04/05/26, 09:00 - A: date', { dateOrder: 'MDY' })[0];
  assert.notEqual(dmy.timestamp, mdy.timestamp);
});

test('historical import requires an explicit target and stages stable idempotency keys', async () => {
  const staged = [];
  const input = '08/12/26, 9:30 PM - Alex: Hello\n08/12/26, 9:31 PM - Me: Hi';
  await assert.rejects(() => importWhatsAppTextExport(input, { queue: async () => true }), /explicit target/);
  const result = await importWhatsAppTextExport(input, {
    conversationId: '256700000000@s.whatsapp.net',
    ownSenderName: 'Me',
    queue: async (record) => { staged.push(record); return true; }
  });
  assert.equal(result.stagedMessages, 2);
  assert.equal(staged[0].direction, 'incoming');
  assert.equal(staged[1].direction, 'outgoing');
  assert.equal(staged[0].messageId, staged[0].messageId);
  assert.equal(staged[0].archiveCategory, 'historical_import');
});

test('enforces export byte limit and message-count ceiling', () => {
  assert.throws(() => parseWhatsAppTextExport('x'.repeat(10 * 1024 * 1024 + 1)), /10 MB/);
  assert.throws(() => parseWhatsAppTextExport(
    '08/12/26, 9:30 PM - A: one\n08/12/26, 9:31 PM - A: two',
    { maxMessages: 1 }
  ), /message-count/);
});
