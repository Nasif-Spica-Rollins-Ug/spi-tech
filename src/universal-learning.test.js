import test from 'node:test';
import assert from 'node:assert/strict';
import {
  UNIVERSAL_LEARNING_INSTRUCTIONS,
  formatUniversalLearningContext,
  buildUniversalLessonPrompt,
  parseUniversalLesson,
  shouldCacheResearchAnswer
} from './universal-learning.js';

test('research is limited to the current request and never runs autonomously', () => {
  assert.match(UNIVERSAL_LEARNING_INSTRUCTIONS, /REQUEST-DRIVEN RESEARCH/i);
  assert.match(UNIVERSAL_LEARNING_INSTRUCTIONS, /Do not launch background research/i);
  assert.match(UNIVERSAL_LEARNING_INSTRUCTIONS, /Do not research merely because a message is meaningful/i);
  assert.match(UNIVERSAL_LEARNING_INSTRUCTIONS, /Never send names, phone numbers, private\s+wording/i);
  assert.match(UNIVERSAL_LEARNING_INSTRUCTIONS, /Greetings,\\s+ordinary chat/i);
});

test('learning context is bounded and includes provenance', () => {
  const value = formatUniversalLearningContext([{
    domain: 'communication',
    lesson: 'Match the reply to the tone and context.',
    confidence: 'medium',
    sources: [{ url: 'https://example.org/guide' }]
  }]);
  assert.match(value, /communication/);
  assert.match(value, /https:\/\/example.org\/guide/);
  assert.match(formatUniversalLearningContext([]), /No relevant durable/);
});

test('lesson extraction prompt contains only generic topic and bounded evidence', () => {
  const value = JSON.parse(buildUniversalLessonPrompt({
    query: 'how to respond to a playful message',
    sources: [{ title: 'Guide', source: 'Example', url: 'https://example.org', snippet: 'A short excerpt' }]
  }));
  assert.equal(value.generalResearchTopic, 'how to respond to a playful message');
  assert.equal(value.evidence.length, 1);
  assert.match(value.privacy, /Do not include names/);
});

test('lesson parser accepts durable lessons and rejects empty or malformed output', () => {
  const lesson = parseUniversalLesson(JSON.stringify({
    domain: 'communication',
    lesson: 'Consider the relationship, tone and prior context before choosing a reply.',
    principles: ['Match tone'],
    conditions: ['Casual exchange'],
    exceptions: ['Sensitive disclosure'],
    confidence: 'high',
    sources: ['https://example.org']
  }));
  assert.equal(lesson.domain, 'communication');
  assert.equal(lesson.confidence, 'high');
  assert.equal(lesson.sources[0], 'https://example.org');
  assert.equal(parseUniversalLesson('not json'), null);
  assert.equal(parseUniversalLesson('{"lesson":"too short"}'), null);
});

test('personal communication and writing outputs are not stored as factual answer cache entries', () => {
  assert.equal(shouldCacheResearchAnswer('how to reply naturally to a playful message'), false);
  assert.equal(shouldCacheResearchAnswer('how to write a personal apology'), false);
  assert.equal(shouldCacheResearchAnswer('current population of Uganda'), true);
});
