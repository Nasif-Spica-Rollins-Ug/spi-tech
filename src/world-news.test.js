import test from 'node:test';
import assert from 'node:assert/strict';
import { buildNewsSearchQuery, formatWorldNewsBriefing, shouldSearchLiveNews } from './world-news.js';

test('detects requests for fresh news and current events', () => {
  assert.equal(shouldSearchLiveNews('What is happening in the world?'), true);
  assert.equal(shouldSearchLiveNews('Give me the latest news about Uganda'), true);
  assert.equal(shouldSearchLiveNews('Who won the election today?'), true);
  assert.equal(shouldSearchLiveNews('Tell me a joke'), false);
});

test('builds a compact search query from a natural question', () => {
  assert.equal(buildNewsSearchQuery('What is the latest news about Uganda election?'), 'Uganda election');
  assert.equal(buildNewsSearchQuery('What is happening in the world?'), 'world');
});

test('formats source-linked headlines and handles empty results', () => {
  const formatted = formatWorldNewsBriefing([{
    title: 'Example headline',
    source: 'example.com',
    date: '2026-11-26 08:00 UTC',
    url: 'https://example.com/story'
  }]);
  assert.match(formatted, /Example headline/);
  assert.match(formatted, /https:\\/\\/example.com\\/story/);
  assert.match(formatWorldNewsBriefing([]), /couldn't retrieve fresh headlines/);
});
