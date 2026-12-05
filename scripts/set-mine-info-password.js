import { createMineGirlfriendInfoPasswordHash } from '../src/mine-info-access.js';

if (!process.stdin.isTTY || typeof process.stdin.setRawMode !== 'function') {
  process.stderr.write('Run this command in an interactive terminal so the password can be entered without echo.\\n');
  process.exit(1);
}

function readHidden(prompt) {
  return new Promise((resolve, reject) => {
    process.stdout.write(prompt);
    process.stdin.setRawMode(true);
    process.stdin.resume();
    let value = '';
    const onData = (chunk) => {
      for (const byte of chunk) {
        if (byte === 3) {
          cleanup();
          reject(new Error('Cancelled.'));
          return;
        }
        if (byte === 13 || byte === 10) {
          cleanup();
          process.stdout.write('\\n');
          resolve(value);
          return;
        }
        if (byte === 8 || byte === 127) {
          value = value.slice(0, -1);
          continue;
        }
        if (byte >= 32 && byte <= 126 && value.length < 256) value += String.fromCharCode(byte);
      }
    };
    const cleanup = () => {
      process.stdin.off('data', onData);
      process.stdin.setRawMode(false);
      process.stdin.pause();
    };
    process.stdin.on('data', onData);
  });
}

try {
  const first = await readHidden('New Mine information password (16+ characters): ');
  const second = await readHidden('Confirm password: ');
  if (first !== second) throw new Error('Passwords do not match.');
  const hash = await createMineGirlfriendInfoPasswordHash(first);
  process.stdout.write('\\nSet this value as MINE_GIRLFRIEND_INFO_PASSWORD_HASH in Render Environment: \\n');
  process.stdout.write(hash + '\\n');
} catch (error) {
  process.stderr.write(error.message + '\\n');
  process.exitCode = 1;
}
