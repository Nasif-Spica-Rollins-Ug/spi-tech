import test from 'node:test';
import assert from 'node:assert/strict';
import { randomBytes } from 'node:crypto';
import { enforceRuleViolation, processDueSuspensions, detectInsult } from './moderation.js';
import { getModerationState, isBanned, resetGroupData } from './store.js';

test('moderation escalates from identification to three warnings, 24-hour removal, return, then permanent ban', async () => {
  const groupId = 'moderation-test-' + randomBytes(5).toString('hex') + '@g.us';
  const userId = '256700000001@s.whatsapp.net';
  const actions = [];
  const sock = {
    async sendMessage(jid, payload) { actions.push({ type: 'message', jid, text: payload.text }); },
    async groupParticipantsUpdate(jid, participants, action) {
      actions.push({ type: action, jid, participants });
      return [{ status: '200' }];
    }
  };
  const violate = (suspensionMs = 0) => enforceRuleViolation(sock, groupId, userId, {
    ruleLabel: 'Respect everyone',
    reason: 'Insults are prohibited',
    suspensionMs
  });

  try {
    assert.equal((await violate()).action, 'notice');
    assert.equal((await violate()).warningCount, 1);
    assert.equal((await violate()).warningCount, 2);
    assert.equal((await violate()).warningCount, 3);
    assert.equal((await violate()).action, 'suspended');
    assert.ok(actions.some((item) => item.type === 'remove'));

    assert.equal((await getModerationState(groupId, userId)).suspensionCount, 1);
    assert.equal(await processDueSuspensions(sock), 1);
    assert.ok(actions.some((item) => item.type === 'add'));
    assert.equal((await getModerationState(groupId, userId)).warningCount, 0);

    assert.equal((await violate()).action, 'notice');
    assert.equal((await violate()).warningCount, 1);
    assert.equal((await violate()).warningCount, 2);
    assert.equal((await violate()).action, 'permanent-ban');
    assert.equal(await isBanned(groupId, userId), true);
  } finally {
    await resetGroupData(groupId);
  }
});

test('insult detector catches directed abuse without flagging ordinary language or frustration', () => {
  assert.equal(detectInsult('Ur a furkin person'), true);
  assert.equal(detectInsult('You are an idiot'), true);
  assert.equal(detectInsult('Fuck you'), true);
  assert.equal(detectInsult('Go to hell'), true);
  assert.equal(detectInsult('That was a stupid mistake'), false);
  assert.equal(detectInsult('This is dumb'), false);
  assert.equal(detectInsult('Fuck this weather'), false);
  assert.equal(detectInsult('I am an idiot'), false);
  assert.equal(detectInsult('Naye'), false);
  assert.equal(detectInsult('Omuto leave alone'), false);
});

test('does not start a 24-hour suspension when WhatsApp rejects removal', async () => {
  const groupId = 'moderation-failure-' + randomBytes(5).toString('hex') + '@g.us';
  const userId = '256700000002@s.whatsapp.net';
  const sock = {
    async sendMessage() {},
    async groupParticipantsUpdate() { return [{ status: '403' }]; }
  };
  const violate = () => enforceRuleViolation(sock, groupId, userId, {
    ruleLabel: 'Respect everyone',
    reason: 'Insults are prohibited'
  });
  try {
    await violate();
    await violate();
    await violate();
    await violate();
    assert.equal((await violate()).action, 'suspension-removal-failed');
    const state = await getModerationState(groupId, userId);
    assert.equal(state.warningCount, 3);
    assert.equal(state.suspensionCount, 0);
    assert.equal(state.suspension, null);
  } finally {
    await resetGroupData(groupId);
  }
});
