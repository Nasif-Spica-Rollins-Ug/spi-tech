import test from 'node:test';
import assert from 'node:assert/strict';
import { getMineArchiveContext, runWithMineArchiveContext } from '../src/mine-archive-context.js';

test('Mine archive async context remains isolated between girlfriend and owner test chats', async () => {
  const girlfriend = runWithMineArchiveContext(
    { conversationId: 'mine:girlfriend', persona: 'girlfriend' },
    async () => {
      await new Promise((resolve) => setImmediate(resolve));
      return getMineArchiveContext();
    }
  );
  const ownerTest = runWithMineArchiveContext(
    { conversationId: 'mine:test:256700000000', persona: 'test' },
    async () => {
      await new Promise((resolve) => setImmediate(resolve));
      return getMineArchiveContext();
    }
  );

  const [girlfriendContext, testContext] = await Promise.all([girlfriend, ownerTest]);
  assert.deepEqual(girlfriendContext, { conversationId: 'mine:girlfriend', persona: 'girlfriend' });
  assert.deepEqual(testContext, { conversationId: 'mine:test:256700000000', persona: 'test' });
  assert.equal(getMineArchiveContext(), null);
});

test('invalid archive context does not leak into the async operation', async () => {
  const result = await runWithMineArchiveContext(
    { conversationId: 'mine:girlfriend', persona: 'owner' },
    async () => getMineArchiveContext()
  );
  assert.equal(result, null);
});
