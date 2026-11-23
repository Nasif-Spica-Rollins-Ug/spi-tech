import test from 'node:test';
import assert from 'node:assert/strict';
import { resolveGroqModel } from '../src/ai-models.js';

test('defaults Groq to a supported production model', () => {
  assert.equal(resolveGroqModel(undefined), 'openai/gpt-oss-20b');
  assert.equal(resolveGroqModel(''), 'openai/gpt-oss-20b');
  assert.equal(resolveGroqModel('   '), 'openai/gpt-oss-20b');
});

test('keeps the configured GPT-OSS model unchanged', () => {
  assert.equal(resolveGroqModel('openai/gpt-oss-20b'), 'openai/gpt-oss-20b');
  assert.equal(resolveGroqModel('openai/gpt-oss-120b'), 'openai/gpt-oss-120b');
});

test('maps the retired Llama 3.1 model to its documented replacement', () => {
  assert.equal(resolveGroqModel('llama-3.1-8b-instant'), 'openai/gpt-oss-20b');
});

test('maps the retired Llama 3.3 model to its documented replacement', () => {
  assert.equal(resolveGroqModel('llama-3.3-70b-versatile'), 'openai/gpt-oss-120b');
});

test('preserves other explicitly configured model IDs', () => {
  assert.equal(resolveGroqModel('qwen/qwen3.8-27b'), 'qwen/qwen3.8-27b');
});
