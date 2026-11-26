const LOCK_CLASS_ID = 1397772873;
const LOCK_OBJECT_ID = 1;

const sleep = (milliseconds) => new Promise((resolve) => setTimeout(resolve, milliseconds));

/**
 * Hold a PostgreSQL session-level advisory lock for the lifetime of the
 * WhatsApp socket. Render may briefly overlap old and new processes during a
 * zero-downtime deploy; only the lock holder may create a Baileys socket.
 *
 * The returned function releases the lock and its dedicated client. Returning
 * null means shutdown was requested while waiting.
 */
export async function acquireWhatsAppInstanceLock(pool, {
  retryMs = 3000,
  shouldStop = () => false,
  onWait = () => {},
  wait = sleep
} = {}) {
  if (!pool || typeof pool.connect !== 'function') {
    throw new TypeError('A PostgreSQL pool is required for the WhatsApp instance lock.');
  }

  const client = await pool.connect();
  let acquired = false;

  try {
    while (!shouldStop()) {
      const result = await client.query(
        'SELECT pg_try_advisory_lock($1, $2) AS locked',
        [LOCK_CLASS_ID, LOCK_OBJECT_ID]
      );

      if (result.rows?.[0]?.locked === true) {
        acquired = true;
        let released = false;
        return async () => {
          if (released) return;
          released = true;
          try {
            await client.query(
              'SELECT pg_advisory_unlock($1, $2)',
              [LOCK_CLASS_ID, LOCK_OBJECT_ID]
            );
          } finally {
            client.release();
          }
        };
      }

      onWait();
      await wait(retryMs);
    }

    return null;
  } finally {
    if (!acquired) client.release();
  }
}
