import test from 'node:test';
import assert from 'node:assert/strict';
import { escapeSsmlText, prepareSpeechText, synthesizeWithFallback } from '../src/voice.js';

test('uses Gemini first and does not call Azure when Gemini succeeds', async () => {
  const calls = [];
  const result = await synthesizeWithFallback({
    gemini: async () => { calls.push('gemini'); return 'gemini-audio'; },
    azure: async () => { calls.push('azure'); return 'azure-audio'; }
  });

  assert.equal(result, 'gemini-audio');
  assert.deepEqual(calls, ['gemini']);
});

test('uses Azure when Gemini fails', async () => {
  const calls = [];
  const fallbackLogs = [];
  const result = await synthesizeWithFallback({
    gemini: async () => { calls.push('gemini'); throw new Error('quota exhausted'); },
    azure: async () => { calls.push('azure'); return 'azure-audio'; },
    logger: { info: (...args) => fallbackLogs.push(args) }
  });

  assert.equal(result, 'azure-audio');
  assert.deepEqual(calls, ['gemini', 'azure']);
  assert.equal(fallbackLogs.length, 1);
  assert.match(fallbackLogs[0][0], /using the Azure Speech backup/);
});

test('uses Azure when Gemini is not configured', async () => {
  const result = await synthesizeWithFallback({
    gemini: null,
    azure: async () => 'azure-audio'
  });

  assert.equal(result, 'azure-audio');
});

test('reports a safe error when all configured providers fail', async () => {
  await assert.rejects(
    synthesizeWithFallback({
      gemini: async () => { throw new Error('secret provider detail'); },
      azure: async () => { throw new Error('another secret detail'); }
    }),
    (error) => {
      assert.equal(error.message, 'Gemini and Azure Speech voice generation failed.');
      assert.equal(error.message.includes('secret'), false);
      return true;
    }
  );
});

test('reports when no provider is configured', async () => {
  await assert.rejects(
    synthesizeWithFallback({ gemini: null, azure: null }),
    { message: 'No voice provider is configured.' }
  );
});

test('escapes text before inserting it into Azure SSML', () => {
  assert.equal(
    escapeSsmlText(`Tom & <Ada> said "hello" and it's fine`),
    'Tom &amp; &lt;Ada&gt; said &quot;hello&quot; and it&apos;s fine'
  );
});


test('uses Spy-tech pronunciation for TTS while keeping the written bot name unchanged', () => {
  assert.equal(prepareSpeechText('I am Spi_tech.'), 'I am Spy-tech.');
  assert.equal(prepareSpeechText('Spi_tech is here'), 'Spy-tech is here');
});
