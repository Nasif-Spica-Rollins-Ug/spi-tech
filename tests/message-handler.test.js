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

import { isIgnoredAutomationSender } from '../src/message-handler.js';

test('ignores a configured competitor bot phone alias', () => {
  const previous = process.env.IGNORED_BOT_NUMBERS;
  process.env.IGNORED_BOT_NUMBERS = '256792852385';
  try {
    assert.equal(isIgnoredAutomationSender('256792852385@s.whatsapp.net'), true);
    assert.equal(isIgnoredAutomationSender('792852385@lid'), true);
    assert.equal(isIgnoredAutomationSender('256700000000@s.whatsapp.net'), false);
  } finally {
    if (previous === undefined) delete process.env.IGNORED_BOT_NUMBERS;
    else process.env.IGNORED_BOT_NUMBERS = previous;
  }
});

test('ignores explicitly configured LID aliases', () => {
  const previous = process.env.IGNORED_BOT_NUMBERS;
  process.env.IGNORED_BOT_NUMBERS = '123456789@lid';
  try {
    assert.equal(isIgnoredAutomationSender('123456789@lid'), true);
  } finally {
    if (previous === undefined) delete process.env.IGNORED_BOT_NUMBERS;
    else process.env.IGNORED_BOT_NUMBERS = previous;
  }
});
