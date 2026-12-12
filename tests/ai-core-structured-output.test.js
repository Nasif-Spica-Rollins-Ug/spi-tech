import test from 'node:test';
import assert from 'node:assert/strict';
import { buildOpenAICompatibleRequestBody } from '../src/brain.js';
import { createManualAICoreWorkItem, diagnoseCoreCodePatch, findAICoreProposalForWorkItem } from '../src/ai-core.js';

const validDiff = [
  'diff --git a/src/example.js b/src/example.js',
  'index 1111111..2222222 100644',
  '--- a/src/example.js',
  '+++ b/src/example.js',
  '@@ -1 +1 @@',
  '-export const value = 1;',
  '+export const value = 2;'
].join('\n');

test('OpenAI-compatible requests enable JSON mode only when requested', () => {
  const payload = { generationConfig: { maxOutputTokens: 900, temperature: 0 } };
  const plain = buildOpenAICompatibleRequestBody({ model: 'llama-3.3-70b-versatile', messages: [], payload });
  assert.equal(plain.response_format, undefined);

  const structured = buildOpenAICompatibleRequestBody({
    model: 'llama-3.3-70b-versatile',
    messages: [],
    payload: { generationConfig: { ...payload.generationConfig, responseMimeType: 'application/json' } }
  });
  assert.deepEqual(structured.response_format, { type: 'json_object' });
  assert.equal(structured.max_tokens, 900);
});

test('GPT-OSS structured requests retain its token and reasoning settings', () => {
  const body = buildOpenAICompatibleRequestBody({
    model: 'openai/gpt-oss-20b',
    messages: [],
    payload: { generationConfig: { maxOutputTokens: 1400, responseMimeType: 'application/json' } }
  });
  assert.equal(body.max_completion_tokens, 1400);
  assert.equal(body.reasoning_effort, 'low');
  assert.deepEqual(body.response_format, { type: 'json_object' });
});

test('AI Core accepts a valid unified diff in the patch field', () => {
  const result = diagnoseCoreCodePatch(JSON.stringify({
    patch: validDiff,
    summary: 'Update a value.',
    risk: 'Low risk.'
  }), ['src/example.js']);
  assert.equal(result.ok, true);
  assert.deepEqual(result.changedFiles, ['src/example.js']);
});

test('AI Core accepts common unified-diff field aliases from JSON models', () => {
  const result = diagnoseCoreCodePatch(JSON.stringify({
    diff: validDiff,
    summary: 'Update a value.',
    risk_assessment: 'Low risk.'
  }), ['src/example.js']);
  assert.equal(result.ok, true);
  assert.equal(result.patch, validDiff);
  assert.equal(result.risk, 'Low risk.');
});

test('AI Core rejects empty patches and paths outside the selected source context', () => {
  const empty = diagnoseCoreCodePatch(JSON.stringify({
    patch: '',
    summary: 'No change.',
    risk: 'No patch available.'
  }), ['src/example.js']);
  assert.equal(empty.ok, false);
  assert.equal(empty.reason, 'missing_patch');

  const unsafeDiff = validDiff.replaceAll('src/example.js', 'src/../secrets.js');
  const unsafe = diagnoseCoreCodePatch(JSON.stringify({
    patch: unsafeDiff,
    summary: 'Unsafe.',
    risk: 'Unsafe.'
  }), ['src/example.js']);
  assert.equal(unsafe.ok, false);
});


test('AI Core finds the existing proposal for a retried work item', () => {
  const proposals = [
    { id: '9', workItemId: 'work-b', status: 'ready_for_review' },
    { id: '8', workItemId: 'work-a', status: 'proposed' }
  ];
  assert.equal(findAICoreProposalForWorkItem(proposals, 'work-a'), proposals[1]);
  assert.equal(findAICoreProposalForWorkItem(proposals, 'missing'), null);
  assert.equal(findAICoreProposalForWorkItem(proposals, ''), null);
});

test('AI Core does not match proposals without a durable work-item identifier', () => {
  assert.equal(findAICoreProposalForWorkItem([{ id: '1' }], 'work-a'), null);
});


test('legacy owner-requested planning creates a valid manual work item', () => {
  const item = createManualAICoreWorkItem('unit-test', '2026-12-12T00:00:00.000Z');
  assert.equal(item.id, 'manual-unit-test');
  assert.equal(item.type, 'manual_owner_request');
  assert.equal(item.payload.requestType, 'owner_requested_planning');
  assert.equal(item.payload.component, 'owner_control');
  assert.equal(item.payload.firstSeenAt, '2026-12-12T00:00:00.000Z');
});
