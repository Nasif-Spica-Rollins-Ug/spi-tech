import test from 'node:test';
import assert from 'node:assert/strict';
import { phoneNumberToJid, getPrivateReplyJid } from '../src/message-handler.js';

test('private replies preserve the incoming LID instead of switching to its phone alias', () => {
  const message = {
    key: {
      remoteJid: '123456789012345@lid',
      remoteJidAlt: '256700000000@s.whatsapp.net',
      senderPn: '256700000000@s.whatsapp.net'
    }
  };
  assert.equal(getPrivateReplyJid(message), '123456789012345@lid');
});

test('private replies preserve phone-addressed chats unchanged', () => {
  const message = { key: { remoteJid: '256700000000@s.whatsapp.net' } };
  assert.equal(getPrivateReplyJid(message), '256700000000@s.whatsapp.net');
});

test('private reply target is null when no incoming chat JID exists', () => {
  assert.equal(getPrivateReplyJid({ key: {} }), null);
});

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


import { isQuestionLike } from '../src/message-handler.js';

test('detects natural questions without question marks', () => {
  for (const message of [
    'What do you mean code switching',
    'You mean code switching',
    'So what does that mean',
    'How come it works like that',
    'Any idea what happened',
    'Can you explain this',
    'Tell me how it works',
    'What did I miss'
  ]) {
    assert.equal(isQuestionLike(message), true, message);
  }
});

test('does not treat ordinary statements as questions', () => {
  for (const message of [
    'I understand now',
    'That is what I meant',
    'I am going home',
    'This is interesting'
  ]) {
    assert.equal(isQuestionLike(message), false, message);
  }
});
