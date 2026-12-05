import test from 'node:test';
import assert from 'node:assert/strict';
import { isOwnerContactRequest } from '../src/owner-inbox.js';

test('detects explicit requests to reach the owner', () => {
  assert.equal(isOwnerContactRequest('Can I talk to Spica?'), true);
  assert.equal(isOwnerContactRequest('Please tell the owner to call me.'), true);
  assert.equal(isOwnerContactRequest('Is Spica available?'), true);
});

test('does not relay ordinary conversation', () => {
  assert.equal(isOwnerContactRequest('How are you doing today?'), false);
  assert.equal(isOwnerContactRequest('I like talking to you.'), false);
});
