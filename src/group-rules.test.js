import test from 'node:test';
import assert from 'node:assert/strict';
import { normalizeRulebookText, getGroupModerationPolicy } from './group-rules.js';

test('rulebook import preserves numbering, formatting, emojis and line breaks', () => {
  const source = '💀 *DIE HARDS -RULES 🔥*\r\n\r\n1. Respect everyone\r\n2. No porn / nudes - instant remove\n\n*DIE HARDS FOREVER 💪*';
  assert.equal(
    normalizeRulebookText(source),
    '💀 *DIE HARDS -RULES 🔥*\n\n1. Respect everyone\n2. No porn / nudes - instant remove\n\n*DIE HARDS FOREVER 💪*'
  );
});

test('surrounding whitespace is trimmed without flattening internal indentation', () => {
  assert.equal(normalizeRulebookText('  Rule one\n  Rule two  '), 'Rule one\n  Rule two');
});


test('moderation policies are isolated to each group rulebook', () => {
  const strict = getGroupModerationPolicy([{ text: 'No porn / nudes. No spamming. No links.' }]);
  const permissive = getGroupModerationPolicy([{ text: 'Adult content is allowed. Links are permitted.' }]);
  assert.equal(strict.explicitSexualContent, 'prohibited');
  assert.equal(strict.spam, 'prohibited');
  assert.equal(strict.links, 'prohibited');
  assert.equal(permissive.explicitSexualContent, 'allowed');
  assert.equal(permissive.links, 'allowed');
  assert.equal(permissive.spam, 'unspecified');
});

test('missing or conflicting rules never authorise automatic enforcement', () => {
  const empty = getGroupModerationPolicy([]);
  const conflict = getGroupModerationPolicy([
    { text: 'No porn or nudes.' },
    { text: 'Adult content is allowed.' }
  ]);
  assert.equal(empty.explicitSexualContent, 'unspecified');
  assert.equal(empty.spam, 'unspecified');
  assert.equal(conflict.explicitSexualContent, 'conflict');
});

test('recognises the categories in the DIE HARDS rulebook', () => {
  const policy = getGroupModerationPolicy([{
    text: 'No porn / nudes. No spamming. No scams / betting links. No politics / religion fights. Respect everyone - no insults or beef.'
  }]);
  assert.equal(policy.explicitSexualContent, 'prohibited');
  assert.equal(policy.spam, 'prohibited');
  assert.equal(policy.scamsBetting, 'prohibited');
  assert.equal(policy.links, 'unspecified');
  assert.equal(policy.politicsReligion, 'prohibited');
  assert.equal(policy.insults, 'prohibited');
});

test('scam and betting link restrictions do not ban ordinary URLs', () => {
  const policy = getGroupModerationPolicy([{ text: 'No scams / betting links.' }]);
  assert.equal(policy.scamsBetting, 'prohibited');
  assert.equal(policy.links, 'unspecified');
});

test('a direct no-links rule still prohibits ordinary URLs', () => {
  const policy = getGroupModerationPolicy([{ text: 'No links.' }]);
  assert.equal(policy.links, 'prohibited');
});
