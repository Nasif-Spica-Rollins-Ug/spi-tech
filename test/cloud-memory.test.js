import test from 'node:test';
import assert from 'node:assert/strict';
import { resolveCloudMemoryStorageConfig } from '../src/cloud-memory.js';

const encryptionKey = 'a'.repeat(64);

test('Tigris config uses the supplied S3 endpoint and auto region by default', () => {
  const config = resolveCloudMemoryStorageConfig({
    CLOUD_MEMORY_ENCRYPTION_KEY: encryptionKey,
    CLOUD_MEMORY_S3_ACCESS_KEY_ID: 'access-id',
    CLOUD_MEMORY_S3_SECRET_ACCESS_KEY: 'secret-value',
    CLOUD_MEMORY_S3_BUCKET: 'spi-tech-cloud-memory'
  });
  assert.equal(config.provider, 'tigris');
  assert.equal(config.endpoint.href, 'https://t3.storage.dev/');
  assert.equal(config.region, 'auto');
  assert.equal(config.bucket, 'spi-tech-cloud-memory');
  assert.equal(config.prefix, 'spi-tech-memory-tigris');
  assert.equal(config.key.length, 32);
});

test('Tigris config accepts a custom HTTPS endpoint and signing region', () => {
  const config = resolveCloudMemoryStorageConfig({
    CLOUD_MEMORY_ENCRYPTION_KEY: encryptionKey,
    CLOUD_MEMORY_S3_ACCESS_KEY_ID: 'access-id',
    CLOUD_MEMORY_S3_SECRET_ACCESS_KEY: 'secret-value',
    CLOUD_MEMORY_S3_BUCKET: 'spi-tech-cloud-memory',
    CLOUD_MEMORY_S3_ENDPOINT: 'https://objects.example.test/s3/',
    CLOUD_MEMORY_S3_REGION: 'us-east-1'
  });
  assert.equal(config.endpoint.href, 'https://objects.example.test/s3');
  assert.equal(config.region, 'us-east-1');
});

test('Tigris rejects insecure or malformed endpoint configuration', () => {
  const base = {
    CLOUD_MEMORY_ENCRYPTION_KEY: encryptionKey,
    CLOUD_MEMORY_S3_ACCESS_KEY_ID: 'access-id',
    CLOUD_MEMORY_S3_SECRET_ACCESS_KEY: 'secret-value',
    CLOUD_MEMORY_S3_BUCKET: 'spi-tech-cloud-memory'
  };
  assert.equal(resolveCloudMemoryStorageConfig({ ...base, CLOUD_MEMORY_S3_ENDPOINT: 'http://t3.storage.dev' }), null);
  assert.equal(resolveCloudMemoryStorageConfig({ ...base, CLOUD_MEMORY_S3_ENDPOINT: 'https://user:pass@t3.storage.dev' }), null);
  assert.equal(resolveCloudMemoryStorageConfig({ ...base, CLOUD_MEMORY_S3_BUCKET: 'invalid bucket' }), null);
});

test('legacy R2 configuration remains readable when explicitly requested', () => {
  const config = resolveCloudMemoryStorageConfig({
    CLOUD_MEMORY_ENCRYPTION_KEY: encryptionKey,
    CLOUDFLARE_R2_ACCOUNT_ID: '0123456789abcdef0123456789abcdef',
    CLOUDFLARE_R2_ACCESS_KEY_ID: 'r2-access',
    CLOUDFLARE_R2_SECRET_ACCESS_KEY: 'r2-secret',
    CLOUDFLARE_R2_BUCKET: 'old-memory'
  }, 'r2');
  assert.equal(config.provider, 'r2');
  assert.equal(config.endpoint.hostname, '0123456789abcdef0123456789abcdef.r2.cloudflarestorage.com');
  assert.equal(config.region, 'auto');
});

test('incomplete Tigris credentials do not silently fall back to R2', () => {
  const config = resolveCloudMemoryStorageConfig({
    CLOUD_MEMORY_ENCRYPTION_KEY: encryptionKey,
    CLOUD_MEMORY_S3_ACCESS_KEY_ID: 'access-id',
    CLOUDFLARE_R2_ACCOUNT_ID: '0123456789abcdef0123456789abcdef',
    CLOUDFLARE_R2_ACCESS_KEY_ID: 'r2-access',
    CLOUDFLARE_R2_SECRET_ACCESS_KEY: 'r2-secret',
    CLOUDFLARE_R2_BUCKET: 'old-memory'
  });
  assert.equal(config, null);
});
