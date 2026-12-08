import test from 'node:test';
import assert from 'node:assert/strict';
import { parseGenerateCommand, isImageEditPrompt, requestCloudflareImage } from '../src/image-generation.js';

test('generate command is recognised without an exclamation mark', () => {
  assert.deepEqual(parseGenerateCommand('generate a futuristic city'), {
    matched: true,
    prompt: 'a futuristic city'
  });
  assert.deepEqual(parseGenerateCommand('GENERATE a red bicycle'), {
    matched: true,
    prompt: 'a red bicycle'
  });
});

test('generate command distinguishes a missing prompt from ordinary text', () => {
  assert.deepEqual(parseGenerateCommand('generate'), { matched: true, prompt: '' });
  assert.deepEqual(parseGenerateCommand('please generate a city'), {
    matched: true,
    prompt: 'a city'
  });
  assert.equal(parseGenerateCommand('!generate a city').matched, false);
});

test('image editing requires a clear edit instruction', () => {
  assert.equal(isImageEditPrompt('Change the background to a beach'), true);
  assert.equal(isImageEditPrompt('Please make this look like a cartoon'), true);
  assert.equal(isImageEditPrompt('Remove the person in the background'), true);
  assert.equal(isImageEditPrompt('My new profile photo'), false);
  assert.equal(isImageEditPrompt('What is in this picture?'), false);
});

test('Cloudflare image request refuses to run without configured credentials', async () => {
  await assert.rejects(
    requestCloudflareImage({
      prompt: 'a mountain at sunrise',
      credentials: { accountId: '', apiToken: '' },
      fetchImpl: async () => { throw new Error('must not call fetch'); }
    }),
    /not configured/
  );
});

test('Cloudflare image request sends a prompt and reads base64 image output', async () => {
  let captured;
  const bytes = Buffer.from('generated-image');
  const result = await requestCloudflareImage({
    prompt: 'a mountain at sunrise',
    credentials: { accountId: 'account-test', apiToken: 'token-test' },
    fetchImpl: async (url, options) => {
      captured = { url, options };
      return new Response(JSON.stringify({
        success: true,
        result: { image: bytes.toString('base64') }
      }), { status: 200, headers: { 'content-type': 'application/json' } });
    }
  });
  assert.equal(captured.url, 'https://api.cloudflare.com/client/v4/accounts/account-test/ai/run/@cf/black-forest-labs/flux-2-klein-4b');
  assert.equal(captured.options.method, 'POST');
  assert.equal(captured.options.headers.authorization, 'Bearer token-test');
  assert.equal(captured.options.body.get('prompt'), 'a mountain at sunrise');
  assert.deepEqual(result, bytes);
});
