import test from 'node:test';
import assert from 'node:assert/strict';
import { shouldSearchCloudArchive } from './archive-lookup-policy.js';

test('historical references trigger archive lookup', () => {
  for (const text of ['Do you remember what I told you?', 'What did we discuss yesterday?', 'You said something earlier', 'Where did we leave off?']) assert.equal(shouldSearchCloudArchive(text), true, text);
});

test('ordinary conversation does not trigger archive lookup', () => {
  for (const text of ['Hello Abbie', 'How are you?', 'Write a birthday message', 'Explain photosynthesis']) assert.equal(shouldSearchCloudArchive(text), false, text);
});
