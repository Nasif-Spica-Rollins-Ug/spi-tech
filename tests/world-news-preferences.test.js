import test from 'node:test';
import assert from 'node:assert/strict';
import { isFootballTrend } from '../src/world-news.js';

test('filters football competitions and football club fixtures from personal trends', () => {
  assert.equal(isFootballTrend('dinamo zagreb vs leverkusen'), true);
  assert.equal(isFootballTrend('ajax vs thun'), true);
  assert.equal(isFootballTrend('UEFA Champions League'), true);
  assert.equal(isFootballTrend('Premier League table'), true);
});

test('keeps boxing, wrestling, and non-football trends eligible', () => {
  assert.equal(isFootballTrend('boxing championship highlights'), false);
  assert.equal(isFootballTrend('WWE wrestling results'), false);
  assert.equal(isFootballTrend('Uganda technology news'), false);
  assert.equal(isFootballTrend('Juice WRLD songs'), false);
});

test('filters football headlines from personal news alerts', () => {
  assert.equal(isFootballTrend('Arsenal appoints a new head coach'), true);
  assert.equal(isFootballTrend('Uganda football federation announces new coach'), true);
  assert.equal(isFootballTrend('Local striker completes transfer deal'), true);
});

test('keeps boxing, wrestling, and general Uganda headlines eligible', () => {
  assert.equal(isFootballTrend('Ugandan boxer wins regional title'), false);
  assert.equal(isFootballTrend('WWE announces wrestling event'), false);
  assert.equal(isFootballTrend('Parliament passes new tax bill'), false);
});
