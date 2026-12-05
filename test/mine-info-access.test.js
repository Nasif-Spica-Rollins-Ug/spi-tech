import test from 'node:test';
import { getMineApprovedSpicaFactsForQuestion } from '../src/mine-identity.js';
import assert from 'node:assert/strict';
import {
  createMineGirlfriendInfoPasswordHash,
  isMineGirlfriendInfoRequest,
  beginMineGirlfriendInfoRequest,
  authorizeMineGirlfriendInfoRequest
} from '../src/mine-info-access.js';

test('detects personal information requests but not ordinary affection chat', () => {
  assert.equal(isMineGirlfriendInfoRequest('Tell me about Spica’s childhood'), true);
  assert.equal(isMineGirlfriendInfoRequest('What did he tell you about his family?'), true);
  assert.equal(isMineGirlfriendInfoRequest('I miss you'), false);
});

test('requires a fresh password for each stored request and never retains a consumed request', async () => {
  const identity = 'test-info-access-' + Date.now();
  const password = 'a-long-test-password-123';
  process.env.MINE_GIRLFRIEND_INFO_PASSWORD_HASH = await createMineGirlfriendInfoPasswordHash(password);
  await beginMineGirlfriendInfoRequest(identity, 'Tell me about his childhood');
  assert.deepEqual(await authorizeMineGirlfriendInfoRequest(identity, 'wrong-password'), { authorized: false, question: null });
  assert.deepEqual(await authorizeMineGirlfriendInfoRequest(identity, password), {
    authorized: true,
    question: 'Tell me about his childhood'
  });
  assert.deepEqual(await authorizeMineGirlfriendInfoRequest(identity, password), { authorized: false, question: null });
  await beginMineGirlfriendInfoRequest(identity, 'What about his family?');
  assert.deepEqual(await authorizeMineGirlfriendInfoRequest(identity, password), {
    authorized: true,
    question: 'What about his family?'
  });
});

test('rejects weak passwords when generating a hash', async () => {
  await assert.rejects(() => createMineGirlfriendInfoPasswordHash('short'), /16 and 256/);
});

test('only selects approved facts relevant to the exact question', () => {
  const loveFacts = getMineApprovedSpicaFactsForQuestion('Does Spica love me?');
  assert.equal(loveFacts.length, 4);
  assert.ok(loveFacts.every((fact) => /Spica|Spica says/.test(fact)));
  assert.deepEqual(getMineApprovedSpicaFactsForQuestion('Tell me about his childhood and family'), []);
  const moneyFacts = getMineApprovedSpicaFactsForQuestion('Why does he go quiet when he cannot afford gifts?');
  assert.ok(moneyFacts.some((fact) => fact.toLowerCase().includes('financial insecurity')));
  assert.ok(moneyFacts.every((fact) => typeof fact === 'string'));
});
