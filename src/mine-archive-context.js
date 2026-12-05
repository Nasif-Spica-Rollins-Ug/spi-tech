import { AsyncLocalStorage } from 'node:async_hooks';

const mineArchiveContext = new AsyncLocalStorage();

export function runWithMineArchiveContext(context, operation) {
  if (!context || !['girlfriend', 'test'].includes(context.persona) || !context.conversationId) {
    return operation();
  }
  return mineArchiveContext.run({
    conversationId: String(context.conversationId),
    persona: context.persona
  }, operation);
}

export function getMineArchiveContext() {
  return mineArchiveContext.getStore() || null;
}
