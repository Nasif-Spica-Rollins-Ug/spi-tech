import test from 'node:test';
import assert from 'node:assert/strict';
import { parsePhoneAndReason, parseGroupResetCommand, parseRulebookImportCommand } from '../src/owner-commands.js';

test('parses an unformatted international phone number', () => {
  assert.deepEqual(parsePhoneAndReason(['256749341328']), {
    number: '256749341328',
    reason: ''
  });
});

test('joins a plus-prefixed phone number split across spaces', () => {
  assert.deepEqual(parsePhoneAndReason(['+256', '749', '341328']), {
    number: '+256749341328',
    reason: ''
  });
});

test('keeps a warning reason after a spaced phone number', () => {
  assert.deepEqual(parsePhoneAndReason(['+256', '749', '341328', 'for', 'being', 'offline']), {
    number: '+256749341328',
    reason: 'for being offline'
  });
});

test('supports punctuation and spaces in phone formatting', () => {
  assert.deepEqual(parsePhoneAndReason(['+256', '(749)', '341-328', 'missed', 'meetings']), {
    number: '+256(749)341-328',
    reason: 'missed meetings'
  });
});

test('rejects incomplete phone numbers', () => {
  assert.deepEqual(parsePhoneAndReason(['+256']), {
    number: null,
    reason: ''
  });
});

import { findGroup } from '../src/owner-commands.js';

test('resolves group names case-insensitively and with flexible spacing', () => {
  const groups = {
    'a@g.us': { subject: 'VAC   HUSTLERS' },
    'b@g.us': { subject: 'Tech Talk' }
  };
  assert.equal(findGroup(groups, 'vac hustlers')?.[0], 'a@g.us');
});

test('resolves a unique partial group name but refuses ambiguous matches', () => {
  const groups = {
    'a@g.us': { subject: 'VAC HUSTLERS MAIN' },
    'b@g.us': { subject: 'VAC HUSTLERS OLD' }
  };
  assert.equal(findGroup(groups, 'VAC HUSTLERS'), null);
  assert.equal(findGroup({ 'a@g.us': groups['a@g.us'] }, 'hustlers')?.[0], 'a@g.us');
});

test('parses full reset for a multi-word group name', () => {
  assert.deepEqual(parseGroupResetCommand('group DIE HARDS reset confirm'), {
    groupName: 'DIE HARDS',
    confirmed: true
  });
});

test('parses reset confirmation prompt without executing it', () => {
  assert.deepEqual(parseGroupResetCommand('group DIE HARDS reset'), {
    groupName: 'DIE HARDS',
    confirmed: false
  });
});

test('does not treat unrelated group actions as reset commands', () => {
  assert.equal(parseGroupResetCommand('group DIE HARDS status'), null);
});


test('parses a rulebook import command for a multi-word group when content follows on the next message', () => {
  assert.deepEqual(parseRulebookImportCommand('group DIE HARDS import-rules'), { groupName: 'DIE HARDS', rulebook: null });
});

test('parses a rulebook included after the import command on a new line', () => {
  assert.deepEqual(parseRulebookImportCommand('group DIE HARDS import-rules\nRule one\nRule two'), { groupName: 'DIE HARDS', rulebook: 'Rule one\nRule two' });
});


import { normalizeOwnerCommandText, parseOwnerCommand } from '../src/owner-commands.js';

test('routes the exact AI Core clear confirmation command', () => {
  assert.deepEqual(parseOwnerCommand('core clear confirm'), {
    action: 'core',
    args: ['clear', 'confirm']
  });
});

test('routes AI Core clear when WhatsApp inserts non-breaking spaces', () => {
  assert.deepEqual(parseOwnerCommand('core\u00a0clear\u00a0confirm'), {
    action: 'core',
    args: ['clear', 'confirm']
  });
});

test('removes invisible formatting characters from copied WhatsApp commands', () => {
  assert.deepEqual(parseOwnerCommand('core\u200b clear\u2060 confirm'), {
    action: 'core',
    args: ['clear', 'confirm']
  });
});

test('normalizes full-width command characters', () => {
  assert.equal(normalizeOwnerCommandText('ｃｏｒｅ　ｃｌｅａｒ　ｃｏｎｆｉｒｍ'), 'core clear confirm');
});

test('accepts clean as an AI Core clear mode alias', () => {
  const parsed = parseOwnerCommand('core clean confirm');
  assert.equal(parsed.action, 'core');
  assert.deepEqual(parsed.args, ['clean', 'confirm']);
});
