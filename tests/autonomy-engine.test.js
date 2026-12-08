import test from 'node:test';
import assert from 'node:assert/strict';
import {
  DEFAULT_AUTONOMY_SETTINGS,
  normalizeAutonomySettings,
  parseAutonomyDecision,
  collectStatusRecipients
} from '../src/autonomy-engine.js';

test('autonomy defaults to the explicitly selected high-autonomy configuration', () => {
  const settings = normalizeAutonomySettings();
  assert.equal(settings.enabled, true);
  assert.equal(settings.scope, 'all_authorized');
  assert.equal(settings.statusAutoPublish, true);
  assert.deepEqual(settings.lastGroupActions, {});
  assert.deepEqual(settings.audit, []);
  assert.equal(DEFAULT_AUTONOMY_SETTINGS.enabled, true);
});

test('autonomy settings fail closed for malformed collections and preserve emergency stop', () => {
  const settings = normalizeAutonomySettings({
    enabled: false,
    statusAutoPublish: false,
    scope: 'unrestricted',
    lastGroupActions: [],
    audit: 'not-an-array'
  });
  assert.equal(settings.enabled, false);
  assert.equal(settings.statusAutoPublish, false);
  assert.equal(settings.scope, 'all_authorized');
  assert.deepEqual(settings.lastGroupActions, {});
  assert.deepEqual(settings.audit, []);
});

test('planner accepts only known action types and bounded content', () => {
  assert.deepEqual(
    parseAutonomyDecision(JSON.stringify({ action: 'group_text', text: 'A friendly question for the group today?' })),
    { action: 'group_text', text: 'A friendly question for the group today?', prompt: '' }
  );
  assert.equal(parseAutonomyDecision('{"action":"delete_messages","text":"delete"}'), null);
  assert.equal(parseAutonomyDecision('not json'), null);
  assert.equal(parseAutonomyDecision(JSON.stringify({ action: 'status_text', text: 'short' })), null);
  assert.equal(parseAutonomyDecision(JSON.stringify({ action: 'status_image', prompt: 'short' })), null);
});

test('planner accepts fenced JSON and rejects arrays or unsupported actions', () => {
  const result = parseAutonomyDecision('```json\n{"action":"none"}\n```');
  assert.deepEqual(result, { action: 'none', text: '', prompt: '' });
  assert.equal(parseAutonomyDecision('[]'), null);
  assert.equal(parseAutonomyDecision('{"action":"private_broadcast","text":"hello there"}'), null);
});

test('planner never accepts unbounded generated strings', () => {
  assert.equal(parseAutonomyDecision(JSON.stringify({
    action: 'group_audio',
    text: 'a'.repeat(901)
  })), null);
});

test('status recipient collection includes only verified WhatsApp user JIDs', () => {
  const recipients = collectStatusRecipients([
    { participants: [
      { id: '256700000001@s.whatsapp.net' },
      { id: 'member-one@lid' },
      { phoneNumber: '+256 700 000 002' },
      { id: '120363000000000000@g.us' }
    ] }
  ], '256700000099:4@s.whatsapp.net');
  assert.deepEqual(recipients.sort(), [
    '256700000001@s.whatsapp.net',
    '256700000002@s.whatsapp.net',
    '256700000099:4@s.whatsapp.net',
    'member-one@lid'
  ].sort());
});
