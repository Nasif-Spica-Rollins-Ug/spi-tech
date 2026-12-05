import { randomBytes, scrypt as scryptCallback, timingSafeEqual } from 'node:crypto';
import { promisify } from 'node:util';

const scrypt = promisify(scryptCallback);
const pendingRequests = new Map();
const failures = new Map();
const REQUEST_TTL_MS = 5 * 60 * 1000;
const LOCKOUT_MS = 15 * 60 * 1000;
const MAX_ATTEMPTS = 5;

function normalizeIdentity(value) {
  return String(value || '').trim().toLowerCase();
}

function getConfiguredHash() {
  const encoded = String(process.env.MINE_GIRLFRIEND_INFO_PASSWORD_HASH || '');
  const match = encoded.match(/^scrypt\$([a-f0-9]{32,})\$([a-f0-9]{64})$/i);
  if (!match) return null;
  return { salt: Buffer.from(match[1], 'hex'), hash: Buffer.from(match[2], 'hex') };
}

export function isMineGirlfriendInfoRequest(text) {
  const value = String(text || '').trim();
  if (!value || value.startsWith('!')) return false;
  const personalTopic = /\b(spica|nasif|golooba|your creator|my boyfriend|my man|his childhood|his family|his mother|his mum|his mom|his grandfather|his siblings|his personality|his feelings|our relationship|how he feels|what he thinks|what he told you|what did he say|what has he shared)\b/i;
  const requestIntent = /\b(who|what|when|where|why|how|which|is|are|was|were|does|did|can|could|has|have|will|would|should|tell me|explain|describe|share|know|about|remember|grew up|growing up|childhood|family|siblings|mother|mum|mom|grandfather|personality|feelings|relationship)\b/i;
  return personalTopic.test(value) || (requestIntent.test(value) && /\b(he|him|his|spica|nasif|boyfriend|creator|relationship|family|childhood)\b/i.test(value));
}

export async function beginMineGirlfriendInfoRequest(identity, question) {
  const key = normalizeIdentity(identity);
  const failure = failures.get(key);
  if (failure?.lockedUntil > Date.now()) return { locked: true };
  if (!key || !String(question || '').trim()) return { locked: false };
  pendingRequests.set(key, {
    question: String(question).trim().slice(0, 2000),
    expiresAt: Date.now() + REQUEST_TTL_MS
  });
  return { locked: false };
}

export async function verifyMineGirlfriendInfoPassword(identity, candidate) {
  const key = normalizeIdentity(identity);
  const now = Date.now();
  const current = failures.get(key);
  if (current?.lockedUntil > now) return false;

  const configured = getConfiguredHash();
  if (!configured || typeof candidate !== 'string' || !candidate.length || candidate.length > 256) return false;

  const derived = await scrypt(candidate, configured.salt, configured.hash.length);
  const matches = timingSafeEqual(Buffer.from(derived), configured.hash);
  if (matches) {
    failures.delete(key);
    return true;
  }

  const attempts = (current?.attempts || 0) + 1;
  failures.set(key, attempts >= MAX_ATTEMPTS
    ? { attempts: 0, lockedUntil: now + LOCKOUT_MS }
    : { attempts, lockedUntil: 0 });
  return false;
}

export async function authorizeMineGirlfriendInfoRequest(identity, candidate) {
  const verified = await verifyMineGirlfriendInfoPassword(identity, candidate);
  if (!verified) return { authorized: false, question: null };
  const question = takeMineGirlfriendInfoRequest(identity);
  return { authorized: Boolean(question), question };
}

export function takeMineGirlfriendInfoRequest(identity) {
  const key = normalizeIdentity(identity);
  const pending = pendingRequests.get(key);
  pendingRequests.delete(key);
  if (!pending || pending.expiresAt < Date.now()) return null;
  return pending.question;
}

// Hash a password offline and set the resulting value as
// MINE_GIRLFRIEND_INFO_PASSWORD_HASH in the hosting environment.
// The raw password is never written to source code or persistent storage.
export async function createMineGirlfriendInfoPasswordHash(password) {
  if (typeof password !== 'string' || password.length < 16 || password.length > 256) {
    throw new Error('Use a password between 16 and 256 characters.');
  }
  const salt = randomBytes(16);
  const derived = await scrypt(password, salt, 32);
  return `scrypt$${salt.toString('hex')}$${Buffer.from(derived).toString('hex')}`;
}
