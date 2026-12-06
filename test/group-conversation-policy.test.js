import test from 'node:test';
import assert from 'node:assert/strict';
import { classifyGroupConversationControl, withGroupConversationSilence } from '../src/group-conversation-policy.js';

test('sleep and wake controls remain explicit', () => {
  assert.equal(classifyGroupConversationControl('!sleep'), 'sleep');
  assert.equal(classifyGroupConversationControl('!wake'), 'wake');
  assert.equal(classifyGroupConversationControl('Spi_tech, are you there?'), null);
});

test('sleeping proxy suppresses group output but permits private owner notifications', async () => {
  const sent = [];
  const original = { sendMessage: async (jid, payload) => { sent.push({ jid, payload }); return { key: { remoteJid: jid } }; } };
  const proxy = withGroupConversationSilence(original, 'group@g.us', true);
  const suppressed = await proxy.sendMessage('group@g.us', { text: 'Do not interrupt' });
  await proxy.sendMessage('256700000001@s.whatsapp.net', { text: 'Private owner alert' });
  assert.equal(suppressed.key.id, 'sleep-suppressed');
  assert.equal(sent.length, 1);
  assert.equal(sent[0].jid, '256700000001@s.whatsapp.net');
});

test('awake socket sends group messages normally', async () => {
  const sent = [];
  const original = { sendMessage: async (jid, payload) => sent.push({ jid, payload }) };
  const proxy = withGroupConversationSilence(original, 'group@g.us', false);
  await proxy.sendMessage('group@g.us', { text: 'Allowed while awake' });
  assert.equal(sent.length, 1);
});


test('silence follows the latest persisted sleep state at send time', async () => {
  const sent = [];
  let sleeping = true;
  const original = { sendMessage: async (jid, payload) => sent.push({ jid, payload }) };
  const proxy = withGroupConversationSilence(original, 'group@g.us', async () => sleeping);
  await proxy.sendMessage('group@g.us', { text: 'Suppressed' });
  sleeping = false;
  await proxy.sendMessage('group@g.us', { text: 'Allowed after wake' });
  assert.equal(sent.length, 1);
  assert.equal(sent[0].payload.text, 'Allowed after wake');
});
