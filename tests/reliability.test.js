import test from 'node:test';
import assert from 'node:assert/strict';
import { reconnectDelay } from '../src/reliability.js';

test('reconnect delay grows exponentially and is capped', () => {
  assert.equal(reconnectDelay(0, { random: () => 0.5, jitterRatio: 0 }), 5000);
  assert.equal(reconnectDelay(1, { random: () => 0.5, jitterRatio: 0 }), 10000);
  assert.equal(reconnectDelay(2, { random: () => 0.5, jitterRatio: 0 }), 20000);
  assert.equal(reconnectDelay(20, { random: () => 0.5, jitterRatio: 0 }), 300000);
});

test('reconnect jitter stays within configured bounds', () => {
  assert.equal(reconnectDelay(0, { random: () => 1, jitterRatio: 0.2 }), 6000);
  assert.equal(reconnectDelay(0, { random: () => 0, jitterRatio: 0.2 }), 4000);
});
