import test from 'node:test';
import assert from 'node:assert/strict';
import {
  rememberBotReply,
  startDirectGroupConversation,
  isInDirectGroupConversation,
  endDirectGroupConversation,
  clearVolatileContext,
  privateInstructions
} from '../src/brain.js';

test('a swipe-reply to the bot starts a direct conversation for that sender', () => {
  const group = 'test-direct-thread@g.us';
  clearVolatileContext(group);
  startDirectGroupConversation(group, 'member-1');
  assert.equal(isInDirectGroupConversation(group, 'member-1'), true);
  clearVolatileContext(group);
});

test('another group member cannot inherit someone else\'s direct conversation', () => {
  const group = 'test-sender-isolation@g.us';
  clearVolatileContext(group);
  startDirectGroupConversation(group, 'member-1');
  assert.equal(isInDirectGroupConversation(group, 'member-2'), false);
  assert.equal(isInDirectGroupConversation(group, 'member-1'), true);
  clearVolatileContext(group);
});

test('a quoted reply to another human ends that sender\'s direct bot conversation', () => {
  const group = 'test-thread-end@g.us';
  clearVolatileContext(group);
  startDirectGroupConversation(group, 'member-1');
  endDirectGroupConversation(group, 'member-1');
  assert.equal(isInDirectGroupConversation(group, 'member-1'), false);
  clearVolatileContext(group);
});

test('the bot reply remains part of the conversation context', () => {
  const group = 'test-bot-context@g.us';
  clearVolatileContext(group);
  rememberBotReply(group, 'Nice one 😂');
  // No direct thread is opened merely because the bot sent a message.
  assert.equal(isInDirectGroupConversation(group, 'member-1'), false);
  clearVolatileContext(group);
});


test('private instructions preserve the Spi_tech spelling and accurately describe voice-note capability', () => {
  const prompt = privateInstructions(false);
  assert.match(prompt, /You are Spi_tech: /);
  assert.match(prompt, /send WhatsApp voice notes/i);
  assert.match(prompt, /Never claim that you are text-only/i);\n  assert.match(prompt, /pronounce the written name Spi_tech as “Spy-tech”/i);
});
