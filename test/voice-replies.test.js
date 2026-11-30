import test from 'node:test';
import assert from 'node:assert/strict';
import { sendReplyByMode, withReplyMode } from '../src/reply.js';
import { parseVoiceInfoCommand } from '../src/owner-commands.js';

test('typed messages receive text only', async () => {
  const events = [];
  const sock = { async sendMessage(jid, payload) { events.push({ jid, payload }); } };
  await sendReplyByMode(sock, 'chat@s.whatsapp.net', 'Hello there', 'text');
  assert.deepEqual(events, [{ jid: 'chat@s.whatsapp.net', payload: { text: 'Hello there' } }]);
});

test('voice notes receive audio only', async () => {
  const events = [];
  const sock = { async sendMessage(jid, payload) { events.push({ jid, payload }); } };
  const sent = await sendReplyByMode(sock, 'chat@s.whatsapp.net', 'Hello there', 'voice', {
    voiceSender: async (target, jid, text) => target.sendMessage(jid, { audio: Buffer.from(text), mimetype: 'audio/ogg; codecs=opus', ptt: true })
  });
  assert.equal(sent, true);
  assert.equal(events.length, 1);
  assert.equal(events[0].payload.audio.toString(), 'Hello there');
  assert.equal(events[0].payload.text, undefined);
});

test('voice-mode proxy converts owner-command text responses to audio only', async () => {
  const events = [];
  const sock = {
    user: { id: 'bot@s.whatsapp.net' },
    async sendMessage(jid, payload) { events.push({ jid, payload }); },
    async groupFetchAllParticipating() { return {}; }
  };
  const proxy = withReplyMode(sock, 'owner@s.whatsapp.net', 'voice', {
    voiceSender: async (target, jid, text) => target.sendMessage(jid, { audio: Buffer.from(text), mimetype: 'audio/ogg; codecs=opus', ptt: true })
  });
  assert.equal(await proxy.groupFetchAllParticipating().then(x => Object.keys(x).length), 0);
  await proxy.sendMessage('owner@s.whatsapp.net', { text: 'status' });
  assert.equal(events.length, 1);
  assert.equal(events[0].payload.audio.toString(), 'status');
  assert.equal(events[0].payload.text, undefined);
});

test('voice generation failure does not cause a text fallback', async () => {
  const events = [];
  const sock = { async sendMessage(jid, payload) { events.push({ jid, payload }); } };
  const loggedErrors = [];
  const sent = await sendReplyByMode(sock, 'chat@s.whatsapp.net', 'Spoken answer', 'voice', {
    voiceSender: async () => { throw new Error('TTS unavailable'); },
    logger: { error: (...args) => loggedErrors.push(args) }
  });
  assert.equal(sent, false);
  assert.equal(events.length, 0);
  assert.equal(loggedErrors.length, 1);
  assert.equal(loggedErrors[0][1], 'TTS unavailable');
});

test('voice information commands remain recognised', () => {
  assert.equal(parseVoiceInfoCommand('show me the status'), 'status');
  assert.equal(parseVoiceInfoCommand('list groups'), 'groups');
  assert.equal(parseVoiceInfoCommand('what are the rules for DIE HARDS'), 'group DIE HARDS rules');
  assert.equal(parseVoiceInfoCommand('reset group DIE HARDS confirm'), null);
});
