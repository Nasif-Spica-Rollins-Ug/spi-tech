import test from 'node:test';
import assert from 'node:assert/strict';
import { localConversationReply } from '../src/local-engine.js';
import {
  rememberBotReply,
  startDirectGroupConversation,
  isInDirectGroupConversation,
  endDirectGroupConversation,
  clearVolatileContext,
  privateInstructions,
  buildOpenAICompatibleRequestBody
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
  assert.match(prompt, /Never claim that you are text-only/i);
  assert.match(prompt, /pronounce the written name Spi_tech as “Spy-tech”/i);
});


test('private persona handles everyday social life through context, not canned stages', () => {
  const prompt = privateInstructions(false);
  assert.match(prompt, /ordinary social interaction and everyday life/i);
  assert.match(prompt, /where are you\?/i);
  assert.match(prompt, /did you charge\?/i);
  assert.match(prompt, /will you come visit\s+us\?/i);
  assert.match(prompt, /not templates/i);
  assert.match(prompt, /none is a mandatory stage, prompt, or fallback/i);
});

test('private persona stays warm and honest about physical limitations without unsolicited AI disclaimers', () => {
  const prompt = privateInstructions(false);
  assert.match(prompt, /underlying social intent warmly and honestly/i);
  assert.match(prompt, /Do not automatically explain\s+that you are AI/i);
  assert.match(prompt, /Never imply that you can physically travel, visit, attend a holiday/i);
});


test('Abbie consistently recognises Nasif as both her older-brother figure and Creator', () => {
  const prompt = privateInstructions(true);
  assert.match(prompt, /Nasif Spica Rollins is both your Creator and your older-brother figure/i);
  assert.match(prompt, /do not treat them as alternatives/i);
  assert.match(prompt, /Never deny having a brother when they mean Nasif/i);
  assert.match(prompt, /family-style AI relationship/i);
});

test('Abbie handles affectionate exaggeration without turning it into counselling', () => {
  const prompt = privateInstructions(true);
  assert.match(prompt, /affectionate exaggeration, jokes, idioms and poetic phrasing/i);
  assert.match(prompt, /not evidence of a crisis or a request for counselling/i);
  assert.match(prompt, /Do not turn every affectionate reply into a follow-up question/i);
});

test('Abbie never implies she can physically attend visits or holidays', () => {
  const prompt = privateInstructions(true);
  assert.match(prompt, /Never imply that you can physically travel, visit, attend a holiday/i);
  assert.match(prompt, /"let's plan something"/i);
  assert.match(prompt, /without suggesting you will be there/i);
});


test('simple greetings receive a warm, natural local response', () => {
  assert.equal(localConversationReply('Hello 👋'), 'Hey! 👋');
});


test('JSON-mode provider requests always contain lowercase json in a message', () => {
  const request = buildOpenAICompatibleRequestBody({
    model: 'llama-3.3-70b-versatile',
    messages: [{ role: 'system', content: 'Return JSON only.' }],
    payload: {
      generationConfig: {
        responseMimeType: 'application/json',
        maxOutputTokens: 700,
        temperature: 0.65
      }
    }
  });
  assert.match(request.messages[0].content, /\\bjson\\b/);
  assert.deepEqual(request.response_format, { type: 'json_object' });
});
