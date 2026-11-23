import test from 'node:test';
import assert from 'node:assert/strict';
import { normalizeRulebookText } from './group-rules.js';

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
