import test from 'node:test';
import assert from 'node:assert/strict';
import { AI_PROMPT_BUDGET_LIMITS, boundAIRequestPayload, estimateAIRequestCharacters } from './ai-prompt-budget.js';

test('bounds provider prompts while preserving system boundaries and newest turns', () => {
  const system = 'IDENTITY-START ' + 'x'.repeat(12000) + ' SAFETY-END';
  const payload = boundAIRequestPayload({
    systemInstruction: { parts: [{ text: system }] },
    contents: Array.from({ length: 20 }, (_, index) => ({ role: 'user', parts: [{ text: 'message-' + index + ' ' + 'y'.repeat(1200) }] }))
  }, 'conversation');
  assert.ok(estimateAIRequestCharacters(payload) <= AI_PROMPT_BUDGET_LIMITS.maxSystemChars + AI_PROMPT_BUDGET_LIMITS.maxContentChars);
  assert.ok(payload.contents.length <= AI_PROMPT_BUDGET_LIMITS.maxContentMessages);
  assert.match(payload.systemInstruction.parts[0].text, /^IDENTITY-START/);
  assert.match(payload.systemInstruction.parts[0].text, /SAFETY-END$/);
  assert.match(payload.contents.at(-1).parts[0].text, /message-19/);
});

test('compacts serialized private-turn JSON without breaking its structure', () => {
  const original = { task: 'private turn', recentTranscript: Array.from({ length: 20 }, (_, i) => ({ role: 'user', text: 'turn-' + i + ' ' + 'x'.repeat(900) })), latestMessage: 'latest message' };
  const payload = boundAIRequestPayload({ systemInstruction: { parts: [{ text: 'identity' }] }, contents: [{ role: 'user', parts: [{ text: JSON.stringify(original) }] }] }, 'conversation');
  const compact = JSON.parse(payload.contents[0].parts[0].text);
  assert.equal(compact.task, 'private turn');
  assert.equal(compact.latestMessage, 'latest message');
  assert.ok(compact.recentTranscript.length <= 10);
  assert.ok(estimateAIRequestCharacters(payload) <= AI_PROMPT_BUDGET_LIMITS.maxSystemChars + AI_PROMPT_BUDGET_LIMITS.maxContentChars);
});


test('conversation prompt budgeting is opt-in for unrelated AI workflows', () => {
  const payload = { systemInstruction: { parts: [{ text: 's'.repeat(12000) }] }, contents: [{ role: 'user', parts: [{ text: 'u'.repeat(12000) }] }] };
  const standard = boundAIRequestPayload(payload);
  const conversation = boundAIRequestPayload(payload, 'conversation');
  assert.equal(estimateAIRequestCharacters(standard), 24000);
  assert.ok(estimateAIRequestCharacters(conversation) < estimateAIRequestCharacters(standard));
});
