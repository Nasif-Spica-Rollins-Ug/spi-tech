import test from 'node:test';
import assert from 'node:assert/strict';
import {
  buildNewsSearchQuery,
  shouldSearchLiveNews,
  articleFingerprint,
  isImportantUgandaStory
} from './world-news.js';

test('detects Uganda current-news and trend questions', () => {
  assert.equal(shouldSearchLiveNews('What is happening in Uganda?'), true);
  assert.equal(shouldSearchLiveNews('Give me the latest news about Uganda'), true);
  assert.equal(shouldSearchLiveNews('What is trending in Uganda today?'), true);
  assert.equal(shouldSearchLiveNews('Tell me a joke'), false);
});

test('builds a compact Uganda news query from a natural question', () => {
  assert.equal(buildNewsSearchQuery('What is the latest news about Uganda election?'), 'election');
  assert.equal(buildNewsSearchQuery('What is happening in Uganda?'), 'Uganda');
});

test('fingerprints repeated stories and flags high-impact headline topics', () => {
  assert.equal(articleFingerprint({ title: 'Parliament approves new bill!' }), 'parliament approves new bill');
  assert.equal(isImportantUgandaStory({ title: 'Police issue public safety warning' }), true);
  assert.equal(isImportantUgandaStory({ title: 'Local artist releases new song' }), false);
});
