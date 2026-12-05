import test from 'node:test';
import assert from 'node:assert/strict';
import { isVaultName, isVaultKeyMessage } from '../src/personal-vault.js';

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
