const SESSION_DUMP_START = /(?:Closing|Removing)\s+(?:stale\s+open\s+|old\s+closed\s+)?session:\s*SessionEntry\s*\{|SessionEntry\s*\{/i;

function braceDelta(value) {
  let depth = 0;
  for (const character of value) {
    if (character === '{') depth += 1;
    else if (character === '}') depth -= 1;
  }
  return depth;
}

/**
 * Stateful filter for raw libsignal SessionEntry dumps. These logs can bypass
 * the configured Pino logger and include private Signal ratchet key material.
 */
export function createSignalSessionLogFilter() {
  let suppressingDump = false;
  let braceDepth = 0;

  return (chunk) => {
    const value = typeof chunk === 'string'
      ? chunk
      : (Buffer.isBuffer(chunk) || chunk instanceof Uint8Array)
        ? Buffer.from(chunk).toString('utf8')
        : '';

    if (!value) return false;

    if (!suppressingDump) {
      const match = SESSION_DUMP_START.exec(value);
      if (!match) return false;
      suppressingDump = true;
      braceDepth = braceDelta(value.slice(match.index));
    } else {
      braceDepth += braceDelta(value);
    }

    if (braceDepth <= 0) {
      suppressingDump = false;
      braceDepth = 0;
    }
    return true;
  };
}

export function installSignalSessionLogFilter() {
  const streams = [process.stdout, process.stderr];
  const restorers = [];

  for (const stream of streams) {
    const shouldSuppress = createSignalSessionLogFilter();
    const originalWrite = stream.write;
    const wrappedWrite = function (chunk, encoding, callback) {
      if (!shouldSuppress(chunk)) {
        return originalWrite.call(this, chunk, encoding, callback);
      }

      const done = typeof encoding === 'function' ? encoding : callback;
      if (typeof done === 'function') queueMicrotask(done);
      return true;
    };
    stream.write = wrappedWrite;
    restorers.push(() => { stream.write = originalWrite; });
  }

  return () => {
    for (const restore of restorers) restore();
  };
}
