import test from 'node:test';
import assert from 'node:assert/strict';
import { processIncomingMedia } from '../src/media.js';

const sock = {};

test('ordinary text messages bypass media processing', async () => {
  const result = await processIncomingMedia(sock, {
    message: { conversation: 'Hello Spi_tech' }
  });
  assert.equal(result, null);
});

test('oversized images are rejected before attempting download', async () => {
  const result = await processIncomingMedia(sock, {
    message: {
      imageMessage: {
        mimetype: 'image/jpeg',
        fileLength: 7 * 1024 * 1024
      }
    }
  });
  assert.equal(result.kind, 'image');
  assert.match(result.error, /too large/i);
});

test('oversized voice notes are rejected before attempting download', async () => {
  const result = await processIncomingMedia(sock, {
    message: {
      audioMessage: {
        mimetype: 'audio/ogg; codecs=opus',
        fileLength: 9 * 1024 * 1024
      }
    }
  });
  assert.equal(result.kind, 'audio');
  assert.match(result.error, /too large/i);
});

test('unsupported image formats fail safely with a user-readable error', async () => {
  const result = await processIncomingMedia(sock, {
    message: {
      imageMessage: {
        mimetype: 'image/gif',
        fileLength: 100
      }
    }
  });
  assert.equal(result.kind, 'image');
  assert.match(result.error, /not supported/i);
});

test('oversized stickers are rejected before attempting download', async () => {
  const result = await processIncomingMedia(sock, {
    message: {
      stickerMessage: {
        mimetype: 'image/webp',
        fileLength: 4 * 1024 * 1024
      }
    }
  });
  assert.equal(result.kind, 'sticker');
  assert.match(result.error, /too large/i);
});

test('unsupported sticker formats fail safely', async () => {
  const result = await processIncomingMedia(sock, {
    message: {
      stickerMessage: {
        mimetype: 'video/webm',
        fileLength: 100
      }
    }
  });
  assert.equal(result.kind, 'sticker');
  assert.match(result.error, /not supported/i);
});


test('sticker wrapped in a document-with-caption envelope is recognized', async () => {
  const result = await processIncomingMedia(sock, {
    message: {
      documentWithCaptionMessage: {
        message: {
          stickerMessage: {
            mimetype: 'image/webp',
            fileLength: 4 * 1024 * 1024
          }
        }
      }
    }
  });
  assert.equal(result.kind, 'sticker');
  assert.match(result.error, /too large/i);
});

test('sticker wrapped in an edited-message envelope is recognized', async () => {
  const result = await processIncomingMedia(sock, {
    message: {
      editedMessage: {
        message: {
          stickerMessage: {
            mimetype: 'image/webp',
            fileLength: 4 * 1024 * 1024
          }
        }
      }
    }
  });
  assert.equal(result.kind, 'sticker');
  assert.match(result.error, /too large/i);
});

test('Baileys optional image and link-preview integrations load with supported exports', async () => {
  const [sharpModule, previewModule] = await Promise.all([
    import('sharp'),
    import('link-preview-js')
  ]);
  assert.equal(typeof sharpModule.default, 'function');
  assert.equal(typeof previewModule.getLinkPreview, 'function');
});
