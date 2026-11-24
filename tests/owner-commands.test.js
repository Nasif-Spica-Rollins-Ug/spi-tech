import test from 'node:test';
import assert from 'node:assert/strict';
import { parsePhoneAndReason, parseGroupResetCommand } from '../src/owner-commands.js';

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
