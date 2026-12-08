import test from 'node:test';
import assert from 'node:assert/strict';
import { ABBIE_CAPABILITY_REGISTRY, ABBIE_SELF_AWARENESS_INSTRUCTIONS } from './abbie-capabilities.js';

test('Abbie self-knowledge lists implemented capabilities and operational prerequisites', () => {
  assert.ok(ABBIE_CAPABILITY_REGISTRY.ownerControls.length >= 8);
  assert.ok(ABBIE_CAPABILITY_REGISTRY.pairedPhone.length >= 2);
  assert.match(ABBIE_CAPABILITY_REGISTRY.prerequisites.join(' '), /pairing/);
  assert.match(ABBIE_CAPABILITY_REGISTRY.limits.join(' '), /unlimited storage/);
  assert.match(ABBIE_SELF_AWARENESS_INSTRUCTIONS, /verified natural-language control router/);
  assert.match(ABBIE_SELF_AWARENESS_INSTRUCTIONS, /High-impact operations require a fresh explicit\\s+confirmation/);
  assert.match(ABBIE_SELF_AWARENESS_INSTRUCTIONS, /Do not volunteer an AI disclaimer during ordinary conversation/);
});
