import test from 'node:test';
import assert from 'node:assert/strict';
import { CORE_LEARNING_CURRICULUM, CURRICULUM_INTERVAL_MS } from './learning-curriculum.js';

test('first-install curriculum covers core task and communication skills', () => {
  const keys = CORE_LEARNING_CURRICULUM.map((topic) => topic.key);
  assert.equal(new Set(keys).size, keys.length);
  assert.ok(keys.includes('social-message-replies'));
  assert.ok(keys.includes('language-and-code-switching'));
  assert.ok(keys.includes('research-and-evidence'));
  assert.ok(keys.includes('digital-safety-and-privacy'));
  assert.ok(CORE_LEARNING_CURRICULUM.every((topic) => topic.query.length >= 20));
});

test('curriculum is deliberately rate-limited to one topic per six-hour window', () => {
  assert.equal(CURRICULUM_INTERVAL_MS, 6 * 60 * 60 * 1000);
});
