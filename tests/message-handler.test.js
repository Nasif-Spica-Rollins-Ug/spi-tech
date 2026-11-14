import test from 'node:test';
import assert from 'node:assert/strict';
import { phoneNumberToJid } from '../src/message-handler.js';

test('phone number normalization accepts international numbers with formatting', () => {
  assert.equal(phoneNumberToJid('+256 703 294 413'), '256703294413@s.whatsapp.net');
  assert.equal(phoneNumberToJid('256-703-294-413'), '256703294413@s.whatsapp.net');
});

test('phone number normalization rejects values that are too short or too long', () => {
  assert.equal(phoneNumberToJid('12345'), null);
  assert.equal(phoneNumberToJid('1234567890123456'), null);
});
