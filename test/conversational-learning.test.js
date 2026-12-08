import test from 'node:test';
import assert from 'node:assert/strict';
import {
  parseConversationalLearningRequest,
  describeConversationTime,
  buildConversationalLearningSearchText,
  shouldSelfLearnLateNightGreeting
} from '../src/conversational-learning.js';

test('parses only a standalone generic self-learning marker', () => {
  assert.deepEqual(
    parseConversationalLearningRequest('[[SELF_LEARN: late-night greeting etiquette and appropriate response length]]'),
    { query: 'late-night greeting etiquette and appropriate response length' }
  );
  assert.equal(parseConversationalLearningRequest('Hi there'), null);
  assert.equal(parseConversationalLearningRequest('[[SELF_LEARN: sender phone number 256700000000]]'), null);
  assert.equal(parseConversationalLearningRequest('[[SELF_LEARN: how to reply to John at midnight]]', 'Good evening John'), null);
  assert.equal(parseConversationalLearningRequest('[[SELF_LEARN: how to reply to Sarah at midnight]]', 'hi', 'Sarah messaged me'), null);
  assert.equal(parseConversationalLearningRequest('[[SELF_LEARN: how to respond to 256700123456]]', 'hi'), null);
});

test('uses the inbound message time in the configured Uganda timezone', () => {
  const timestamp = Date.UTC(2026, 11, 9, 21, 0);
  const result = describeConversationTime(timestamp, 'Africa/Kampala');
  assert.equal(result.localTime, '00:00');
  assert.equal(result.period, 'late night around midnight');
});

test('search context recognises a short greeting and its time context', () => {
  const query = buildConversationalLearningSearchText({
    message: 'hi',
    transcript: [{ role: 'user', text: 'hi' }],
    timeContext: { period: 'late night around midnight', searchTerms: 'late night time of day' }
  });
  assert.match(query, /greeting/);
  assert.match(query, /midnight/);
});

test('first late-night short greeting triggers learning only when no greeting lesson exists', () => {
  const timeContext = { period: 'late night around midnight' };
  assert.equal(shouldSelfLearnLateNightGreeting({ message: 'hi', timeContext, lessons: [] }), true);
  assert.equal(shouldSelfLearnLateNightGreeting({
    message: 'hi',
    timeContext,
    lessons: [{ scenario: 'Responding to short greetings late at night', category: 'social communication' }]
  }), false);
  assert.equal(shouldSelfLearnLateNightGreeting({
    message: 'hi',
    timeContext: { period: 'morning' },
    lessons: []
  }), false);
  assert.equal(shouldSelfLearnLateNightGreeting({ message: 'I need help', timeContext, lessons: [] }), false);
});
