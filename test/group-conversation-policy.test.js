import test from 'node:test';
import assert from 'node:assert/strict';
import { classifyGroupConversationControl, selectGroupSleepController, isConfiguredGroupOwner, withGroupConversationSilence } from '../src/group-conversation-policy.js';

test('sleep and wake controls remain explicit', () => {
  assert.equal(classifyGroupConversationControl('!sleep'), 'sleep');
  assert.equal(classifyGroupConversationControl('!wake'), 'wake');
  assert.equal(classifyGroupConversationControl('Spi_tech, are you there?'), null);
});

test('sleep controller is the highest-ranked active non-admin, skipping admins and owner', () => {
  const ranking = [
    { memberId: 'owner', role: 'superadmin', active: true },
    { memberId: 'admin', role: 'admin', active: true },
    { memberId: 'former', role: 'member', active: false },
    { memberId: 'top-member', role: 'member', active: true },
    { memberId: 'next-member', role: 'member', active: true }
  ];
  assert.equal(selectGroupSleepController(ranking, 0).memberId, 'top-member');
});

test('sleep controller rotates at each hourly boundary and keeps the only eligible member', () => {
  const ranking = [
    { memberId: 'first', role: 'member', active: true },
    { memberId: 'second', role: 'member', active: true },
    { memberId: 'admin', role: 'admin', active: true }
  ];
  assert.equal(selectGroupSleepController(ranking, 0).memberId, 'first');
  assert.equal(selectGroupSleepController(ranking, 3599999).memberId, 'first');
  assert.equal(selectGroupSleepController(ranking, 3600000).memberId, 'second');
  assert.equal(selectGroupSleepController(ranking, 7200000).memberId, 'first');
  assert.equal(selectGroupSleepController([ranking[0]], 3600000).memberId, 'first');
});

test('sleep controller selection fails closed when no active non-admin exists', () => {
  assert.equal(selectGroupSleepController([
    { memberId: 'owner', role: 'superadmin', active: true },
    { memberId: 'admin', role: 'admin', active: true },
    { memberId: 'former', role: 'member', active: false }
  ]), null);
  assert.equal(selectGroupSleepController(null), null);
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


test('verified owner identity matches Ugandan local and international phone formats', () => {
  assert.equal(isConfiguredGroupOwner(['256703294413@s.whatsapp.net'], '0703294413'), true);
  assert.equal(isConfiguredGroupOwner(['0703294413'], '+256703294413'), true);
  assert.equal(isConfiguredGroupOwner(['256700000000@s.whatsapp.net'], '0703294413'), false);
  assert.equal(isConfiguredGroupOwner(['256703294413@lid'], ''), false);
});
