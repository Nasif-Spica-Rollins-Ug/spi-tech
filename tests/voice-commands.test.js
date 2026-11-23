import test from 'node:test';
import assert from 'node:assert/strict';
import { parseVoiceModerationCommand } from '../src/voice-commands.js';

test('parses a group-first voice warning with an international number and reason', () => {
  assert.deepEqual(
    parseVoiceModerationCommand('Group Campus Updates warn plus 256 703 294 413 for misconduct in voice'),
    { matched: true, groupName: 'Campus Updates', action: 'warn', number: '256703294413', reason: 'misconduct' }
  );
});

test('accepts a leading plus attached to the international phone number', () => {
    assert.equal(parseVoiceModerationCommand('Group Campus Updates ' + action + ' 256703294413 in voice').action, action);
});

test('converts individually spoken phone digits without guessing', () => {
  const parsed = parseVoiceModerationCommand('Group Campus Updates warn plus two five six seven zero three two nine four four one three in voice');
  assert.equal(parsed.number, '256703294413');
});

test('supports action-first wording with the group name', () => {
  assert.deepEqual(
    parseVoiceModerationCommand('warn 256703294413 in group Campus Updates for misconduct in voice'),
    { matched: true, groupName: 'Campus Updates', action: 'warn', number: '256703294413', reason: 'misconduct' }
  );
});

test('requires the explicit in voice marker', () => {
  assert.equal(parseVoiceModerationCommand('Group Campus Updates warn 256703294413 for misconduct'), null);
});

test('rejects unclear or incomplete phone numbers', () => {
  const parsed = parseVoiceModerationCommand('Group Campus Updates warn plus two five six maybe nine in voice');
  assert.equal(parsed.matched, true);
  assert.match(parsed.error, /phone number/i);
  const partial = parseVoiceModerationCommand('Group Campus Updates warn 256703294 [unclear] for misconduct in voice');
  assert.equal(partial.matched, true);
  assert.match(partial.error, /phone number/i);
});

test('recognizes supported moderation actions', () => {
  for (const action of ['warn', 'warnings', 'kick', 'ban', 'unban']) {
    assert.equal(parseVoiceModerationCommand(\`Group Campus Updates \${action} 256703294413 in voice\`).action, action);
  }
});
