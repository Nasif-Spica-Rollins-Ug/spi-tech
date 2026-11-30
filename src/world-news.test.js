import test from 'node:test';
import assert from 'node:assert/strict';
import {
  buildNewsSearchQuery,
  shouldSearchLiveNews,
  articleFingerprint,
  isImportantUgandaStory,
  normalizeArticles,
  providerRetryDelay,
  removeNewsLinks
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

test('current news excludes stale and undated articles and sorts newest first', () => {
  const now = Date.parse('2026-11-26T12:00:00.000Z');
  const articles = normalizeArticles([
    { title: 'Old 2024 story', url: 'https://example.com/old', date: 'Fri, 01 Mar 2024 10:00:00 GMT' },
    { title: 'Undated story', url: 'https://example.com/unknown', date: '' },
    { title: 'Yesterday story', url: 'https://example.com/yesterday', date: 'Wed, 25 Nov 2026 11:00:00 GMT' },
    { title: 'Newest story', url: 'https://example.com/newest', date: 'Thu, 26 Nov 2026 10:00:00 GMT' }
  ], 10, now);

  assert.deepEqual(articles.map((item) => item.title), ['Newest story', 'Yesterday story']);
});

test('parses compact GDELT timestamps as real dates', () => {
  const now = Date.parse('2026-11-26T12:00:00.000Z');
  const articles = normalizeArticles([
    { title: 'Current GDELT story', url: 'https://example.com/gdelt', date: '20261126T110000Z' }
  ], 10, now);
  assert.equal(articles.length, 1);
  assert.equal(articles[0].date, '2026-11-26T11:00:00.000Z');
});

test('news provider retry delay backs off exponentially and caps at two hours', () => {
  assert.equal(providerRetryDelay(1), 15 * 60 * 1000);
  assert.equal(providerRetryDelay(2), 30 * 60 * 1000);
  assert.equal(providerRetryDelay(3), 60 * 60 * 1000);
  assert.equal(providerRetryDelay(4), 2 * 60 * 60 * 1000);
  assert.equal(providerRetryDelay(8), 2 * 60 * 60 * 1000);
});

test('news message link removal strips raw URLs and Markdown links but keeps publisher labels', () => {
  const input = 'Read [the full report](https://example.com/story) from Reuters: https://reuters.com/story?id=1';
  const output = removeNewsLinks(input);
  assert.equal(output, 'Read the full report from Reuters:');
  assert.equal(/https?:\\/\\//i.test(output), false);
});

test('news message link removal handles HTML anchors and leaves ordinary text unchanged', () => {
  assert.equal(removeNewsLinks('Source: <a href="https://example.com">BBC News</a>'), 'Source: BBC News');
  assert.equal(removeNewsLinks('Publisher: Daily Monitor'), 'Publisher: Daily Monitor');
});
