import test from 'node:test';
import assert from 'node:assert/strict';
import { classifyHistoricalArchiveRequest, shouldSearchCloudArchive } from './archive-lookup-policy.js';

test('historical references trigger archive lookup', () => {
  for (const text of ['Do you remember what I told you?', 'What did we discuss yesterday?', 'You said something earlier', 'Where did we leave off?']) assert.equal(shouldSearchCloudArchive(text), true, text);
});

test('ordinary conversation does not trigger archive lookup', () => {
  for (const text of ['Hello Abbie', 'How are you?', 'Write a birthday message', 'Explain photosynthesis']) assert.equal(shouldSearchCloudArchive(text), false, text);
});

test('earliest/first-message requests search the complete archive, not only today', () => {
  const first = classifyHistoricalArchiveRequest('What was my very first message to you?', Date.UTC(2026, 11, 12), 'Africa/Kampala');
  assert.equal(first.order, 'oldest');
  assert.equal(first.direction, 'outgoing');
  assert.equal(first.from, null);
  assert.equal(first.to, null);
  const colloquial = classifyHistoricalArchiveRequest('What was my most earlier message?', Date.UTC(2026, 11, 12), 'Africa/Kampala');
  assert.equal(colloquial.order, 'oldest');
  assert.equal(colloquial.direction, 'outgoing');
  assert.equal(colloquial.from, null);
});

test('newest and incoming-message questions are classified correctly', () => {
  const latest = classifyHistoricalArchiveRequest('What was the latest message I sent?', Date.UTC(2026, 11, 12), 'Africa/Kampala');
  assert.equal(latest.order, 'newest');
  assert.equal(latest.direction, 'outgoing');
  const received = classifyHistoricalArchiveRequest('What was the first message you sent me?', Date.UTC(2026, 11, 12), 'Africa/Kampala');
  assert.equal(received.order, 'oldest');
  assert.equal(received.direction, 'incoming');
});

test('explicit yesterday requests retain a Kampala-local date range', () => {
  const request = classifyHistoricalArchiveRequest('What did we discuss yesterday?', Date.UTC(2026, 11, 12, 12), 'Africa/Kampala');
  assert.equal(request.mode, 'relevance');
  assert.equal(request.order, 'relevance');
  assert.equal(request.query, 'What did we discuss yesterday?');
  assert.ok(request.from);
  assert.ok(request.to);
  assert.ok(new Date(request.to) > new Date(request.from));
  const lastWeek = classifyHistoricalArchiveRequest('What did we discuss last week?', Date.UTC(2026, 11, 12, 12), 'Africa/Kampala');
  assert.equal(lastWeek.mode, 'relevance');
  assert.ok(lastWeek.from);
  assert.ok(lastWeek.to);
});
