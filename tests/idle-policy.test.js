import test from 'node:test';
import assert from 'node:assert/strict';
import { classifyGroupConversationControl } from '../src/group-conversation-policy.js';

test('sleep requests are recognised from any group member', () => {
  for (const message of [
    'go to sleep',
    'Spi_tech, go to sleep',
    'please sleep now',
    'sleep',
    'goodnight',
    'be quiet',
    'stop talking',
    '!sleep'
  ]) {
    assert.equal(classifyGroupConversationControl(message), 'sleep', message);
  }
});

test('wake requests are explicit and natural', () => {
  for (const message of [
    'wake up',
    'wake',
    'come back',
    'start talking',
    'talk to us',
    'join the conversation',
    'we need you to talk',
    'you can speak now',
    '!wake'
  ]) {
    assert.equal(classifyGroupConversationControl(message), 'wake', message);
  }
});

test('ordinary questions and group chat do not wake a sleeping bot', () => {
  for (const message of [
    'What time is it?',
    'Anyone know what happened?',
    'Can someone explain this?',
    'I think we should go now',
    'Hello everyone'
  ]) {
    assert.equal(classifyGroupConversationControl(message), null, message);
  }
});

test('sleep takes precedence over wake wording in the same message', () => {
  assert.equal(classifyGroupConversationControl('wake up later, go to sleep now'), 'sleep');
});

test('empty and unrelated messages do not change group conversation state', () => {
  assert.equal(classifyGroupConversationControl(''), null);
  assert.equal(classifyGroupConversationControl('thanks'), null);
});
