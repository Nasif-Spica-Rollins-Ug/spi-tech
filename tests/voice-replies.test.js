import test from 'node:test';
import assert from 'node:assert/strict';
import {
  isVoiceReplyRequest,
  isGenericVoiceReplyRequest
} from '../src/message-handler.js';

test('detects clear requests for a spoken voice-note reply', () => {
  for (const message of [
    'voice please',
    'send me a voice note',
    'Can you send a voice note',
    'Reply using your voice',
    'Answer by voice',
    'Say that out loud',
    'Say hello in your voice',
    'Read it in your voice',
    'Use your voice',\n    'Tell me your name using your voice please',\n    'Use the your voice'
  ]) {
    assert.equal(isVoiceReplyRequest(message), true, message);
  }
});

test('does not turn ordinary mentions of voice notes into voice requests', () => {
  for (const message of [
    'I sent you a voice note earlier',
    'I like her voice',
    'Voice notes are easier sometimes',
    'That was a nice voice message'
  ]) {
    assert.equal(isVoiceReplyRequest(message), false, message);
  }
});

test('recognizes short voice requests that mean repeat the previous reply', () => {
  for (const message of [
    'voice please',
    'send me a voice note',
    'reply in your voice',
    'Can you send a voice note'
  ]) {
    assert.equal(isGenericVoiceReplyRequest(message), true, message);
  }
});

test('does not treat a specific request as a generic repeat request', () => {
  assert.equal(isGenericVoiceReplyRequest('Say hello in your voice'), false);
});
