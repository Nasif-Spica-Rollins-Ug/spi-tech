import test from 'node:test';
import assert from 'node:assert/strict';
import {
  formatConversationMemoryForPrompt,
  getPendingConversationMessageCount,
  getRelevantConversationMemory,
  normalizeConversationMemory,
  parseConversationMemory,
  queueEvictedConversationMessages
} from '../src/conversation-memory.js';

test('conversation memory parser accepts bounded structured summaries', () => {
  const parsed = parseConversationMemory(JSON.stringify({
    summary: 'The group is organising a weekend football match.',
    topics: ['Weekend football match at the school field'],
    decisions: ['The match is planned for Saturday afternoon'],
    openQuestions: ['Who will bring the ball?']
  }));
  assert.equal(parsed.summary, 'The group is organising a weekend football match.');
  assert.equal(parsed.topics.length, 1);
  assert.equal(parsed.decisions.length, 1);
  assert.equal(parsed.openQuestions.length, 1);
});

test('conversation memory parser rejects malformed or empty responses', () => {
  assert.equal(parseConversationMemory('not json'), null);
  assert.equal(parseConversationMemory('{"summary":"","topics":[],"decisions":[]}'), null);
});

test('null and malformed stored memory normalise safely', () => {
  assert.equal(normalizeConversationMemory(null).summary, '');
  assert.deepEqual(normalizeConversationMemory({ topics: [42, 'A meaningful topic that is long enough'] }).topics, ['A meaningful topic that is long enough']);
});

test('conversation memory fields are capped and deduplicated', () => {
  const memory = normalizeConversationMemory({
    summary: 'x'.repeat(7000),
    topics: ['A meaningful group topic that is long enough', 'A meaningful group topic that is long enough', 'short'],
    decisions: Array.from({ length: 30 }, (_, index) => 'Decision number ' + index + ' with enough detail')
  });
  assert.equal(memory.summary.length, 6000);
  assert.equal(memory.topics.length, 1);
  assert.equal(memory.decisions.length, 16);
});

test('memory retrieval returns summary and query-relevant historical items', () => {
  const memory = {
    summary: 'The group discussed several plans this month.',
    topics: ['The group planned a weekend football match at the school field', 'Members discussed movie recommendations'],
    decisions: ['The football match will start Saturday afternoon'],
    openQuestions: ['Who will bring the football?']
  };
  const result = getRelevantConversationMemory(memory, 'who is bringing the football');
  assert.equal(result.summary, memory.summary);
  assert.equal(result.items[0].kind, 'open question');
  assert.match(formatConversationMemoryForPrompt(memory, 'football'), /weekend football match/i);
});

test('evicted messages are queued per group without crossing group boundaries', () => {
  queueEvictedConversationMessages('group-a', [
    { role: 'user', parts: [{ text: 'Member A: We should meet Saturday.' }] },
    { role: 'model', parts: [{ text: 'Sounds good.' }] }
  ]);
  assert.equal(getPendingConversationMessageCount('group-a'), 2);
  assert.equal(getPendingConversationMessageCount('group-b'), 0);
});
