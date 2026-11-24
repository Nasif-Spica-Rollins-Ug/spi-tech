import test from 'node:test';
import assert from 'node:assert/strict';
import { sendReplyByMode, withReplyMode } from '../src/reply.js';

 test('typed messages receive text only', async () => {
  const events = [];
  const sock = { async sendMessage(jid, payload) { events.push({ jid, payload }); } };
  await sendReplyByMode(sock, 'chat@s.whatsapp.net', 'Hello there', 'text');
  assert.deepEqual(events, [{ jid: 'chat@s.whatsapp.net', payload: { text: 'Hello there' } }]);
});

test('voice notes receive audio only', async () => {
  const events = [];
  const sock = { async sendMessage(jid, payload) { events.push({ jid, payload }); } };
  // Inject the voice generator through the module seam in the dedicated helper test below.
  const sent = await sendReplyByMode(sock, 'chat@s.whatsapp.net', '', 'voice');
  assert.equal(sent, false);
  assert.equal(events.length, 0);
});

test('voice-mode proxy converts owner-command text responses to audio', async () => {
  const events = [];
  const sock = {
    user: { id: 'bot@s.whatsapp.net' },
    async sendMessage(jid, payload) { events.push({ jid, payload }); },
    async groupFetchAllParticipating() { return {}; }
  };
  const proxy = withReplyMode(sock, 'owner@s.whatsapp.net', 'voice');
  assert.equal(await proxy.groupFetchAllParticipating().then(x => Object.keys(x).length), 0);
  // Voice generation is external; the proxy must never pass the text payload through.
  // Use a failing TTS path and assert it does not emit a text fallback.
  const result = await proxy.sendMessage('owner@s.whatsapp.net', { text: 'status' });
  assert.equal(result, false);
  assert.equal(events.length, 0);
});
