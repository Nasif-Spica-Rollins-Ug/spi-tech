import test from 'node:test';
import assert from 'node:assert/strict';
import { formatGroupWelcome, queueGroupWelcome } from '../src/group-welcome.js';

test('formats a welcome with mentions and avoids duplicate members', () => {
  const payload = formatGroupWelcome([
    { jid: '256700000001@s.whatsapp.net', name: 'Amina' },
    { jid: '256700000001@s.whatsapp.net', name: 'Amina' },
    { jid: '256700000002@s.whatsapp.net', name: 'Sam' }
  ]);
  assert.equal(payload.mentions.length, 2);
  assert.match(payload.text, /Welcome to the group/);
  assert.match(payload.text, /Amina/);
  assert.match(payload.text, /Sam/);
});

test('returns no welcome for an empty member list', () => {
  assert.equal(formatGroupWelcome([]), null);
});

test('batches simultaneous join events into one group message', async () => {
  const sent = [];
  const sock = { sendMessage: async (jid, payload) => sent.push({ jid, payload }) };
  queueGroupWelcome(sock, 'group@g.us', [{ jid: '256700000001@s.whatsapp.net', name: 'Amina' }], 5);
  queueGroupWelcome(sock, 'group@g.us', [{ jid: '256700000002@s.whatsapp.net', name: 'Sam' }], 5);
  await new Promise((resolve) => setTimeout(resolve, 25));
  assert.equal(sent.length, 1);
  assert.equal(sent[0].payload.mentions.length, 2);
});
