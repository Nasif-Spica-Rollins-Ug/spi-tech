import test from 'node:test';
import assert from 'node:assert/strict';
import { createAzureSpeechSsml } from './voice.js';

test('Azure Abbie SSML uses the East African female voice and escapes user text', () => {
  const ssml = createAzureSpeechSsml('Hello & <welcome> "Abbie"', 98, 118);
  assert.match(ssml, /xml:lang="en-KE"/);
  assert.match(ssml, /name="en-KE-AsiliaNeural"/);
  assert.match(ssml, /Hello &amp; &lt;welcome&gt; &quot;Abbie&quot;/);
  assert.match(ssml, /rate="-2%"/);
  assert.match(ssml, /pitch="\+18%"/);
});

test('Azure Abbie SSML clamps speech controls to safe limits', () => {
  const ssml = createAzureSpeechSsml('Test', 999, -20);
  assert.match(ssml, /rate="\+50%"/);
  assert.match(ssml, /pitch="-50%"/);
});

test('Azure Abbie SSML rejects empty speech', () => {
  assert.throws(() => createAzureSpeechSsml('   '), /no text to synthesize/i);
});
