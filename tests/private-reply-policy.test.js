import test from 'node:test';
import assert from 'node:assert/strict';
import { privateInstructions, resolvePrivateReply } from '../src/brain.js';

test('private replies never propagate the group-only silence marker', () => {
  const reply = resolvePrivateReply('[[SILENT]]', 'What do you mean code switching?');
  assert.equal(typeof reply, 'string');
  assert.ok(reply.trim().length > 0);
  assert.notEqual(reply.trim(), '[[SILENT]]');
});

test('private replies fall back when the AI provider returns no answer', () => {
  const reply = resolvePrivateReply(null, 'Can you explain that?');
  assert.equal(typeof reply, 'string');
  assert.ok(reply.trim().length > 0);
});

test('private replies preserve a valid AI answer', () => {
  assert.equal(
    resolvePrivateReply('It means mixing languages.', 'What is code switching?'),
    'It means mixing languages.'
  );
});

test('private prompt explicitly forbids silent replies', () => {
  const prompt = privateInstructions(false);
  assert.match(prompt, /Always provide an appropriate reply to every non-empty private message/i);
  assert.match(prompt, /Silence is reserved for group conversations only/i);
});
