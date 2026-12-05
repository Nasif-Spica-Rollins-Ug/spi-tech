import test from 'node:test';
import assert from 'node:assert/strict';
import { isVaultName, isVaultKeyMessage, isOwnerPersonalQuestion } from '../src/personal-vault.js';

test('vault names are three independent supported compartments', () => {
  assert.equal(isVaultName('nursery'), true);
  assert.equal(isVaultName('secondary'), true);
  assert.equal(isVaultName('primary'), true);
  assert.equal(isVaultName('master'), false);
  assert.equal(isVaultName('all'), false);
});

test('vault access keys must use the generated fixed-length format', () => {
  assert.equal(isVaultKeyMessage('sv_ABCDEFGHIJKLMNOPQRSTUVWXYZabcdef'), true);
  assert.equal(isVaultKeyMessage('sv_short'), false);
  assert.equal(isVaultKeyMessage('sv_ABCDEFGHIJKLMNOPQRSTUVWXYZabcdef extra'), false);
  assert.equal(isVaultKeyMessage(''), false);
});

test('recognizes personal questions that must not fall through to general AI', () => {
  assert.equal(isOwnerPersonalQuestion('What is his favourite song?'), true);
  assert.equal(isOwnerPersonalQuestion('What is his email address?'), true);
  assert.equal(isOwnerPersonalQuestion('What does he do for work?'), true);
  assert.equal(isOwnerPersonalQuestion('Who is Spica?'), true);
  assert.equal(isOwnerPersonalQuestion('Tell me about Spica.'), true);
  assert.equal(isOwnerPersonalQuestion('Can I talk to Spica?'), false);
  assert.equal(isOwnerPersonalQuestion('How is the weather today?'), false);
});
