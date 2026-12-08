import test from 'node:test';
import assert from 'node:assert/strict';
import { classifyHistoricalArchiveRequest, shouldSearchCloudArchive } from '../src/archive-lookup-policy.js';
import { sortCloudMemoryRecords } from '../src/cloud-memory.js';

const now = Date.parse('2026-12-08T21:48:00.000Z'); // 00:48 on 9 Dec in Kampala

test('recognizes first-message and follow-up timestamp questions as chronological recall', () => {
  const first = classifyHistoricalArchiveRequest('What was the first thing I sent today?', now);
  assert.equal(first.mode, 'chronological');
  assert.equal(first.order, 'oldest');
  assert.equal(first.from, '2026-12-08T21:00:00.000Z');
  assert.equal(first.to, '2026-12-09T21:00:00.000Z');

  const clarification = classifyHistoricalArchiveRequest('Sorry, I meant the very first one.', now);
  assert.equal(clarification.mode, 'chronological');
  assert.equal(clarification.order, 'oldest');

  const followUp = classifyHistoricalArchiveRequest('At what time did I send it?', now);
  assert.equal(followUp.mode, 'chronological');
  assert.equal(followUp.order, 'oldest');
  assert.equal(followUp.from, first.from);
  assert.equal(followUp.to, first.to);
});

test('recognizes yesterday and newest-message requests using Kampala calendar boundaries', () => {
  const yesterday = classifyHistoricalArchiveRequest('What was my earliest message yesterday?', now);
  assert.equal(yesterday.order, 'oldest');
  assert.equal(yesterday.from, '2026-12-07T21:00:00.000Z');
  assert.equal(yesterday.to, '2026-12-08T21:00:00.000Z');

  const latest = classifyHistoricalArchiveRequest('Show my latest message today', now);
  assert.equal(latest.order, 'newest');
});

test('ordinary non-historical chat does not trigger archive access', () => {
  assert.equal(classifyHistoricalArchiveRequest('Hi, how are you? ', now), null);
  assert.equal(shouldSearchCloudArchive('What did I say last week?'), true);
});

test('chronological ordering returns exact oldest and newest records independent of score', () => {
  const rows = [
    { score: 9, record: { timestamp: '2026-12-09T10:00:00.000Z', text: 'later' } },
    { score: 1, record: { timestamp: '2026-12-09T01:00:00.000Z', text: 'earlier' } },
    { score: 5, record: { timestamp: '2026-12-09T05:00:00.000Z', text: 'middle' } }
  ];
  assert.deepEqual(sortCloudMemoryRecords(rows, 'oldest').map((row) => row.record.text), ['earlier', 'middle', 'later']);
  assert.deepEqual(sortCloudMemoryRecords(rows, 'newest').map((row) => row.record.text), ['later', 'middle', 'earlier']);
  assert.deepEqual(sortCloudMemoryRecords(rows, 'relevance').map((row) => row.record.text), ['later', 'middle', 'earlier']);
});
