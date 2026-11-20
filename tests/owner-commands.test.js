import test from 'node:test';
import assert from 'node:assert/strict';
import { parsePhoneAndReason } from '../src/owner-commands.js';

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
