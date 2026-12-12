import './suppress-signal-session-logs.js';
import 'dotenv/config';
import express from 'express';
import pino from 'pino';
import os from 'node:os';
import * as baileys from '@whiskeysockets/baileys';
import { Pool } from 'pg';
import { registerDashboardRoutes } from './dashboard.js';
import { reconnectDelay } from './reliability.js';
import { resolveWhatsAppWebVersion, resetWhatsAppWebVersionCache } from './whatsapp-version.js';
import { closeStore, getBotSettings, updateBotSettings, recordMineMonitoringEvent, archiveMineMessage } from './store.js';
import { useSupabaseAuthState, clearSupabaseAuthState } from './supabase-auth.js';
import { acquireWhatsAppInstanceLock } from './whatsapp-instance-lock.js';
import { createOutgoingMessageCache } from './outgoing-message-cache.js';
import { getMineArchiveContext } from './mine-archive-context.js';
import { registerDeviceGateway, closeDeviceGateway, recordSpiTechEvent } from './device-gateway.js';
import { closePersonalVaultPool } from './personal-vault.js';
import { processAutonomyCycle } from './autonomy-engine.js';
import { createIncomingMessageArchiveRecord, createOutgoingMessageArchiveRecord, queueCloudMemoryMessage, queueAutonomousCoreJournalEntry, flushCloudMemoryArchive, closeCloudMemoryPool } from './cloud-memory.js';
import { closeResearchKnowledgePool, researchQuestion, formatResearchEvidence } from './research.js';

import {
  handleMessage,
  handleParticipantUpdate,
  clearIdleTimers
} from './message-handler.js';
import { processProactiveCheckins } from './checkins.js';
import { isMineCheckinDue } from './mine-experience.js';
import { MINE_CHECKIN_MESSAGE } from './mine-identity.js';
import { findOwnerPrivateChatJid, processOwnerGreeting, recordOwnerActivity } from './owner-greetings.js';
import { processDueSuspensions } from './moderation.js';
import { processGroupIntelligenceSchedules } from './group-intelligence.js';
import { createAICoreProposal, findAICoreProposalForWorkItem, formatAICoreProposalNotification, getAICoreState, getPendingAICoreNotifications, isAICoreCodePreparationConfigured, markAICoreProposalNotified, prepareAICoreProposal } from './ai-core.js';
import { observeAutonomousWorkSignals, processNextAutonomousWorkItem, updateAutonomousWorkPayload, closeAutonomousWorkPool } from './autonomous-work-engine.js';

const makeWASocket =
  typeof baileys.default === 'function'
    ? baileys.default
    : typeof baileys.default?.default === 'function'
      ? baileys.default.default
      : baileys.makeWASocket;

const {
  DisconnectReason,
  useMultiFileAuthState,
  fetchLatestWaWebVersion,
  makeCacheableSignalKeyStore
} = baileys;

if (typeof makeWASocket !== 'function') {
  throw new Error('Baileys makeWASocket function was not found.');
}

if (!useMultiFileAuthState || !fetchLatestWaWebVersion) {
  throw new Error('Required Baileys functions are missing.');
}

const app = express();
const PORT = process.env.PORT || 3000;
const APP_VERSION = '0.1.28';
const RELEASE_REVISION = 'REV-013-AUTONOMOUS-CLOUD-MEMORY-JOURNAL';

const phoneNumber = (process.env.WHATSAPP_PHONE_NUMBER || '').replace(/\D/g, '');
const isValidPairingPhoneNumber = /^[0-9]{7,15}$/.test(phoneNumber);

// Baileys info/debug logs can dump Signal session internals. Keep protocol logs at warn.
// Never enable verbose protocol logging: Signal session objects can contain cryptographic state.
const logger = pino({ level: 'warn' });
const outgoingMessageCache = createOutgoingMessageCache({ ttlMs: 24 * 60 * 60 * 1000, maxEntries: 1000 });

// Prefer the exact private-chat JID observed from the verified owner. This
// keeps scheduled owner notifications on the same LID/PN addressing mode.
function getOwnerChatJid(socket, ownerNumber) {
  const remembered = socket?.spiTechOwnerChatJid;
  if (typeof remembered === 'string' &&
      (remembered.endsWith('@lid') || remembered.endsWith('@s.whatsapp.net'))) {
    return remembered;
  }
  return `${ownerNumber}@s.whatsapp.net`;
}
app.use(express.json({ limit: '16kb' }));
app.use((req, res, next) => {
  res.set('X-Content-Type-Options', 'nosniff');
  res.set('X-Frame-Options', 'DENY');
  res.set('Referrer-Policy', 'no-referrer');
  next();
});

let sock = null;
let releaseWhatsAppInstanceLock = null;
let isConnected = false;
let isStarting = false;
let reconnectTimer = null;
let reconnectAttempts = 0;
let shuttingDown = false;
let proactiveCheckinRunning = false;
let pairingCodeRequested = false;
let lastConnectionUpdate = null;
let whatsAppVersionSource = null;
let lastIncomingMessageAt = null;
let runtimeErrorCount = 0;
let lastRuntimeError = null;

function recordRuntimeError(area, error) {
  runtimeErrorCount += 1;
  lastRuntimeError = { area, at: new Date().toISOString() };
  console.error(area + ':', error?.message || error);
  void recordSpiTechEvent({ eventType: 'runtime_error', scope: 'system', outcome: 'failed', component: area });
}

app.get('/', (req, res) => {
  res.send('Spi_tech server is running.');
});

app.get('/health', (req, res) => {
  res.json({
    service: 'Spi_tech',
    appVersion: APP_VERSION,
    revision: RELEASE_REVISION,
    baileysVersion: '7.1.1',
    releaseTrack: 'experimental',
    gitSha: process.env.RENDER_GIT_COMMIT || process.env.GIT_COMMIT_SHA || null,
    deployId: process.env.RENDER_DEPLOY_ID || null,
    server: 'running',
    whatsapp: isConnected ? 'connected' : 'not connected',
    connectionState: isConnected ? 'open' : (isStarting ? 'connecting' : 'close'),
    whatsAppVersionSource,
    starting: isStarting,
    uptimeSeconds: Math.floor(process.uptime()),
    runtimeErrorCount,
    lastConnectionUpdate,
    lastIncomingMessageAt
  });
});

app.get('/ready', (req, res) => {
  const ready = isConnected && Boolean(sock) && !shuttingDown;
  res.status(ready ? 200 : 503).json({ service: 'Spi_tech', ready, whatsapp: isConnected ? 'connected' : 'disconnected' });
});

registerDeviceGateway(app, () => {
  const memory = process.memoryUsage();
  return {
    isConnected,
    isStarting,
    uptimeSeconds: process.uptime(),
    rssBytes: memory.rss,
    heapUsedBytes: memory.heapUsed,
    heapTotalBytes: memory.heapTotal,
    externalBytes: memory.external,
    cpuCores: os.availableParallelism?.() || os.cpus().length,
    loadAverage: os.loadavg()
  };
});

registerDashboardRoutes(
  app,
  () => ({ isConnected, isStarting, lastConnectionUpdate, lastIncomingMessageAt, runtimeErrorCount, lastRuntimeError, memoryMb: Math.round(process.memoryUsage().rss / 1024 / 1024) }),
  async () => (sock && isConnected ? sock.groupFetchAllParticipating() : null)
);

const server = app.listen(PORT, () => {
  console.log(`Spi_tech server listening on port ${PORT}`);
  void recordSpiTechEvent({ eventType: 'bot_started', scope: 'system', outcome: 'started', component: 'runtime' });
});

// Resume 24-hour suspensions from persistent storage after deploys/restarts.
let suspensionSchedulerRunning = false;
const suspensionTimer = setInterval(async () => {
  if (!sock || !isConnected || suspensionSchedulerRunning || shuttingDown) return;
  suspensionSchedulerRunning = true;
  try {
    await processDueSuspensions(sock);
  } catch (error) {
    recordRuntimeError('Suspension scheduler', error);
  } finally {
    suspensionSchedulerRunning = false;
  }
}, 60 * 1000);
suspensionTimer.unref?.();

// Persistent group-intelligence scheduler: monthly report preparation and
// event reminders. Reminders are sent only while the relevant group is awake.
let groupIntelligenceRunning = false;
const groupIntelligenceTimer = setInterval(async () => {
  if (!sock || !isConnected || groupIntelligenceRunning || shuttingDown) return;
  groupIntelligenceRunning = true;
  try {
    const result = await processGroupIntelligenceSchedules(sock);
    if (result.reports || result.weeklyReports || result.reminders) {
      console.info('Spi_tech group intelligence: prepared ' + result.reports + ' monthly report(s), sent ' + result.weeklyReports + ' weekly report(s) and ' + result.reminders + ' event reminder(s).');
    }
  } catch (error) {
    recordRuntimeError('Group intelligence scheduler', error);
  } finally {
    groupIntelligenceRunning = false;
  }
}, 60 * 1000);
groupIntelligenceTimer.unref?.();

// Autonomous intelligence runs on the existing connected socket. Its own
// persisted cadence limits actions; it never creates a second WhatsApp session.
let autonomyRunning = false;
const autonomyTimer = setInterval(async () => {
  if (!sock || !isConnected || autonomyRunning || shuttingDown) return;
  autonomyRunning = true;
  try {
    const result = await processAutonomyCycle(sock);
    if (result.groupActions || result.statusPublished) {
      console.info('Spi_tech autonomy: completed ' + result.groupActions + ' group action(s); status published=' + result.statusPublished + '.');
    }
  } catch (error) {
    recordRuntimeError('Autonomous intelligence scheduler', error);
  } finally {
    autonomyRunning = false;
  }
}, 5 * 60 * 1000);
autonomyTimer.unref?.();

// Research is request-driven only. No background curriculum or topic discovery runs here.

let cloudMemoryFlushRunning = false;
const cloudMemoryTimer = setInterval(async () => {
  if (cloudMemoryFlushRunning || shuttingDown) return;
  cloudMemoryFlushRunning = true;
  try { await flushCloudMemoryArchive({ limit: 200 }); }
  catch (error) { console.warn('Cloud memory flush failed:', error.message); }
  finally { cloudMemoryFlushRunning = false; }
}, 30 * 1000);
cloudMemoryTimer.unref?.();

// Proactive check-ins are isolated from normal message handling and run only
// while WhatsApp is connected. A missed run is harmless; due recipients are
// re-evaluated on the next interval.
const proactiveCheckinTimer = setInterval(async () => {
  if (!sock || !isConnected || proactiveCheckinRunning || shuttingDown) return;
  proactiveCheckinRunning = true;
  try {
    const sent = await processProactiveCheckins(sock);
    if (sent) console.log(`Spi_tech sent ${sent} private inactivity check-in(s).`);
  } catch (error) {
    recordRuntimeError('Proactive check-in scheduler', error);
  } finally {
    proactiveCheckinRunning = false;
  }
}, 30 * 60 * 1000);
proactiveCheckinTimer.unref?.();

// Mine has its own contact-specific inactivity timer and opt-out state.
// It never shares Abbie's check-in recipients or global private-chat setting.
let mineCheckinRunning = false;
const mineCheckinTimer = setInterval(async () => {
  if (!sock || !isConnected || mineCheckinRunning || shuttingDown) return;
  if (String(process.env.MINE_ENABLED || '').toLowerCase() !== 'true') return;
  mineCheckinRunning = true;
  try {
    const settings = await getBotSettings();
    const mine = settings.mineExperience || {};
    if (!mine.enabled || mine.optedOut || !mine.jid) return;
    if (!isMineCheckinDue({ lastActivityAt: mine.lastActivityAt, lastCheckinAt: mine.lastCheckinAt })) return;

    // Re-read immediately before sending so a new inbound message or opt-out wins.
    const latest = await getBotSettings();
    const current = latest.mineExperience || {};
    if (!current.enabled || current.optedOut || !current.jid) return;
    if (!isMineCheckinDue({ lastActivityAt: current.lastActivityAt, lastCheckinAt: current.lastCheckinAt })) return;

    await sock.sendMessage(current.jid, { text: MINE_CHECKIN_MESSAGE });
    const sentAt = new Date().toISOString();
    await updateBotSettings((value) => ({
      ...value,
      mineExperience: { ...(value.mineExperience || {}), lastCheckinAt: sentAt }
    }));
    await recordMineMonitoringEvent('checkin_sent').catch((error) => {
      console.warn('Mine check-in monitoring event could not be saved:', error.message);
    });
    console.info('Mine sent a private inactivity check-in.');
  } catch (error) {
    recordRuntimeError('Mine check-in scheduler', error);
  } finally {
    mineCheckinRunning = false;
  }
}, 30 * 60 * 1000);
mineCheckinTimer.unref?.();

// Owner-only personal check-ins use a persisted randomized 36-hour-to-5-day
// interval, and only send after at least 24 hours without an owner message.
let ownerGreetingRunning = false;
const ownerGreetingTimer = setInterval(async () => {
  if (!sock || !isConnected || ownerGreetingRunning || shuttingDown) return;
  ownerGreetingRunning = true;
  try {
    const ownerNumber = String(process.env.OWNER_PHONE_NUMBER || '').replace(/\D/g, '');
    if (ownerNumber.length < 7 || ownerNumber.length > 15) return;
    const sent = await processOwnerGreeting(sock, getOwnerChatJid(sock, ownerNumber));
    if (sent) console.info('Spi_tech sent a personal owner greeting.');
  } catch (error) {
    recordRuntimeError('Owner greeting scheduler', error);
  } finally {
    ownerGreetingRunning = false;
  }
}, 15 * 60 * 1000);
ownerGreetingTimer.unref?.();
 
// No scheduled news polling: external research happens only in response to an incoming request.

// AI Core runs inside the existing single WhatsApp service. It never opens a
// second Baileys socket. Completed proposals are persisted before notification;
// unsent notifications remain queued and are retried after reconnection.
let aiCoreRunning = false;
const aiCoreTimer = setInterval(async () => {
  if (aiCoreRunning || shuttingDown || !process.env.DATABASE_URL) return;
  aiCoreRunning = true;
  try {
    const observed = await observeAutonomousWorkSignals();
    if (observed.queued) console.info('Spi_tech Autonomous Core queued ' + observed.queued + ' recurring operational issue(s).');

    // The engineering worker is backend-only; WhatsApp is needed only to
    // deliver a completed proposal notification.
    if (isAICoreCodePreparationConfigured()) {
      const completed = await processNextAutonomousWorkItem(async (workItem) => {
        let proposalId = String(workItem.payload?.proposalId || '');
        let proposal;
        if (!proposalId && (!workItem.payload?.researchEvidence || (!workItem.payload?.researchSources?.length && workItem.attempts > 1))) {
          const component = String(workItem.payload?.component || 'unknown');
          const eventType = String(workItem.payload?.eventType || 'operational_failure');
          const question = 'What are documented causes and robust fixes for recurring ' + eventType +
            ' failures in the ' + component + ' component of a Node.js WhatsApp backend using Baileys?';
          const query = eventType + ' ' + component + ' Node.js Baileys error troubleshooting';
          let research = { sources: [] };
          try {
            research = await researchQuestion({ question, query, forceFresh: true });
          } catch (researchError) {
            console.warn('Autonomous Core relevant technical research was unavailable:', researchError.message);
          }
          const researchEvidence = formatResearchEvidence(research);
          await queueAutonomousCoreJournalEntry({ event: 'technical_research_completed', workItemId: workItem.id,
            details: { eventType, component, sources: (research.sources || []).slice(0, 6).map((source) => ({
              title: String(source.title || '').slice(0, 240), url: String(source.url || '').slice(0, 1000),
              publisher: String(source.source || '').slice(0, 160), snippet: String(source.snippet || '').slice(0, 1000)
            })), evidence: researchEvidence.slice(0, 12000) }
          }).catch((journalError) => console.warn('Autonomous Core research journal could not be queued:', journalError.message));
          workItem = {
            ...workItem,
            payload: {
              ...workItem.payload,
              researchEvidence,
              researchSources: (research.sources || []).slice(0, 6).map((source) => ({
                title: String(source.title || '').slice(0, 240),
                url: String(source.url || '').slice(0, 1000),
                publisher: String(source.source || '').slice(0, 160),
                snippet: String(source.snippet || '').slice(0, 1000)
              }))
            }
          };
          await updateAutonomousWorkPayload(workItem.id, workItem.payload);
        }
        if (!proposalId) {
          const saved = await getAICoreState();
          const existing = findAICoreProposalForWorkItem(saved.proposals, workItem.id);
          if (existing) {
            proposalId = existing.id;
            proposal = existing;
            await updateAutonomousWorkPayload(workItem.id, { ...workItem.payload, proposalId });
          }
        }
        if (proposalId && proposal?.status !== 'ready_for_review') {
          proposal = await prepareAICoreProposal(proposalId);
        } else if (!proposalId) {
          proposal = await createAICoreProposal({ workItem });
          if (!proposal?.id) throw new Error('AI Core could not create an evidence-based engineering proposal.');
          proposalId = proposal.id;
          await updateAutonomousWorkPayload(workItem.id, { ...workItem.payload, proposalId });
          proposal = await prepareAICoreProposal(proposalId);
        }
        if (proposal?.status !== 'ready_for_review') {
          throw new Error('Engineering proposal did not pass isolated verification; safe retry scheduled.');
        }
        const code = proposal.codePreparation || {};
        await queueAutonomousCoreJournalEntry({ event: 'isolated_patch_verified', workItemId: workItem.id, proposalId: proposal.id,
          details: { title: String(proposal.title || '').slice(0, 300), rationale: String(proposal.rationale || '').slice(0, 1200),
            summary: String(code.summary || '').slice(0, 1000), risk: String(code.risk || '').slice(0, 1000),
            changedFiles: (code.changedFiles || []).slice(0, 10), testExitCode: code.testExitCode ?? null,
            testOutput: String(code.testOutput || '').slice(-5000), testErrors: String(code.testErrors || '').slice(-2500),
            researchSources: (workItem.payload?.researchSources || []).slice(0, 6) }
        }).catch((journalError) => console.warn('Autonomous Core verification journal could not be queued:', journalError.message));
        if (sock && isConnected) {
          const ownerNumber = String(process.env.OWNER_PHONE_NUMBER || '').replace(/\D/g, '');
          if (ownerNumber.length >= 7 && ownerNumber.length <= 15) {
            await sock.sendMessage(getOwnerChatJid(sock, ownerNumber), { text: formatAICoreProposalNotification(proposal) });
            await markAICoreProposalNotified(proposal.id);
          }
        }
        return { proposalId, verification: 'passed' };
      });
      if (completed) {
        console.info('Spi_tech Autonomous Core work item ' + completed.id + ': ' + completed.status + '.');
        await queueAutonomousCoreJournalEntry({ event: 'work_item_' + completed.status, workItemId: completed.id,
          proposalId: completed.result?.proposalId || null, details: { status: completed.status, verification: completed.result?.verification || null,
            error: completed.error ? String(completed.error).slice(0, 800) : null }
        }).catch((journalError) => console.warn('Autonomous Core completion journal could not be queued:', journalError.message));
      }
    }

    if (sock && isConnected) {
      const pending = await getPendingAICoreNotifications();
      if (pending.length) {
        const ownerNumber = String(process.env.OWNER_PHONE_NUMBER || '').replace(/\D/g, '');
        if (ownerNumber.length >= 7 && ownerNumber.length <= 15) {
          const proposal = pending[0];
          await sock.sendMessage(getOwnerChatJid(sock, ownerNumber), { text: formatAICoreProposalNotification(proposal) });
          await markAICoreProposalNotified(proposal.id);
        }
      }
    }
  } catch (error) {
    recordRuntimeError('Autonomous Core worker', error);
  } finally {
    aiCoreRunning = false;
  }
}, 60 * 1000);


function scheduleReconnect(delay = null) {
  if (reconnectTimer || shuttingDown) return;
  const waitMs = Number.isFinite(delay) ? Math.max(1000, delay) : reconnectDelay(reconnectAttempts++);
  console.log(`Spi_tech reconnect scheduled in ${Math.round(waitMs / 1000)}s.`);
  reconnectTimer = setTimeout(() => {
    reconnectTimer = null;
    pairingCodeRequested = false;
    startWhatsApp();
  }, waitMs);
  reconnectTimer.unref?.();
}

async function startWhatsApp() {
  if (shuttingDown) return;
  if (isStarting) {
    console.log('WhatsApp startup already in progress.');
    return;
  }

  isStarting = true;

  try {
    console.log('Starting Spi_tech WhatsApp connection...');

    let state;
    let saveCreds;

    if (process.env.DATABASE_URL) {
      if (!globalThis.spiTechSupabasePool) {
        globalThis.spiTechSupabasePool = new Pool({
          connectionString: process.env.DATABASE_URL,
          max: 5,
          idleTimeoutMillis: 30000,
          connectionTimeoutMillis: 10000
        });
      }

      // Render may briefly run old and new processes together during a
      // zero-downtime deploy. Serialize access to the WhatsApp identity so
      // only one Baileys socket can own this account at a time.
      if (!releaseWhatsAppInstanceLock) {
        let waitNoticeLogged = false;
        releaseWhatsAppInstanceLock = await acquireWhatsAppInstanceLock(
          globalThis.spiTechSupabasePool,
          {
            shouldStop: () => shuttingDown,
            onWait: () => {
              if (waitNoticeLogged) return;
              waitNoticeLogged = true;
              console.info('Waiting for the previous Spi_tech process to release the WhatsApp session lock.');
            }
          }
        );
        if (!releaseWhatsAppInstanceLock) return;
        console.info('Spi_tech acquired the exclusive WhatsApp session lock.');
      }

      const authState = await useSupabaseAuthState(globalThis.spiTechSupabasePool, './auth_info');
      state = authState.state;
      saveCreds = authState.saveCreds;
      console.log('WhatsApp auth storage: Supabase PostgreSQL.');
    } else {
      const authState = await useMultiFileAuthState('./auth_info');
      state = authState.state;
      saveCreds = authState.saveCreds;
      console.log('WhatsApp auth storage: local auth_info folder (DATABASE_URL not set).');
    }

    // Do not let a startup that was interrupted by Render's SIGTERM open a
    // socket after its instance lock has already been released.
    if (shuttingDown) return;

    // Negotiate the WhatsApp Web version supported by the installed Baileys
    // release before creating each socket; this avoids an outdated default
    // protocol version causing immediate 405 connection closures.
    const negotiated = await resolveWhatsAppWebVersion(fetchLatestWaWebVersion);
    const { version, source } = negotiated;
    whatsAppVersionSource = source;
    console.info(version
      ? `Selected WhatsApp Web protocol version: ${version.join('.')} (source: ${source})`
      : `Selected installed Baileys bundled WhatsApp Web version (source: ${source}).`);
    if (shuttingDown) return;
    const currentSock = makeWASocket({
      ...(version ? { version } : {}),
      logger,
      auth: {
        creds: state.creds,
        // Cache Signal keys in-process to avoid a PostgreSQL round-trip for every
        // encrypt/decrypt operation; writes still persist through the DB-backed store.
        keys: makeCacheableSignalKeyStore(state.keys, logger)
      },
      browser: ['Ubuntu', 'Chrome', '20.0.04'],
      printQRInTerminal: false,
      markOnlineOnConnect: false,
      syncFullHistory: false,
      // Keep recent outgoing messages available for Baileys retry requests.
      // The cache is in-memory only, bounded to 1,000 messages and 24 hours.
      getMessage: async (key) => outgoingMessageCache.get(key)
    });

    // Cache the original message proto after each successful send. Baileys
    // can then resend it if the recipient reports a decryption/delivery issue.
    const originalSendMessage = currentSock.sendMessage.bind(currentSock);
    currentSock.sendMessage = async (...args) => {
      try {
        const sent = await originalSendMessage(...args);
        outgoingMessageCache.remember(sent);
        const recipient = args[0];
        const scope = typeof recipient === 'string'
          ? (recipient.endsWith('@g.us') ? 'group' : 'private')
          : 'system';
        void recordSpiTechEvent({ eventType: 'message_sent', scope, outcome: 'sent', component: 'whatsapp' });
        void queueCloudMemoryMessage(createOutgoingMessageArchiveRecord({ recipient, payload: args[1] || {}, sent, ownJid: currentSock.user?.id || '' }))
          .catch((archiveError) => console.warn('Outgoing cloud archive queue failed:', archiveError.message));

        // Archive only messages addressed to Mine's configured contact or
        // emitted inside the isolated owner test-mode async context.
        try {
          const context = getMineArchiveContext();
          const mineDigits = String(process.env.MINE_WHATSAPP_NUMBER || '').replace(/\D/g, '');
          const recipientDigits = typeof recipient === 'string' ? recipient.replace(/\D/g, '') : '';
          const isGirlfriendChat = Boolean(mineDigits && recipientDigits === mineDigits);
          const archiveContext = isGirlfriendChat
            ? { conversationId: 'mine:girlfriend', persona: 'girlfriend' }
            : context;
          if (archiveContext) {
            const payload = args[1] || {};
            const mediaKey = ['image', 'video', 'audio', 'document', 'sticker'].find((key) => payload[key] !== undefined);
            const mediaValue = mediaKey ? payload[mediaKey] : null;
            const mediaBytes = Buffer.isBuffer(mediaValue) || mediaValue instanceof Uint8Array
              ? Buffer.from(mediaValue)
              : null;
            const contentText = typeof payload.text === 'string' ? payload.text
              : typeof payload.caption === 'string' ? payload.caption
                : mediaKey ? '' : JSON.stringify(payload).slice(0, 12000);
            const configuredMediaLimit = Number(process.env.MINE_ARCHIVE_MAX_MEDIA_BYTES || 64 * 1024 * 1024);
            const mediaLimit = Number.isFinite(configuredMediaLimit)
              ? Math.max(1024 * 1024, Math.min(128 * 1024 * 1024, configuredMediaLimit))
              : 64 * 1024 * 1024;
            const archiveWarning = mediaKey && !mediaBytes
              ? 'Outgoing media payload did not expose raw bytes to the archive.'
              : mediaBytes && mediaBytes.length > mediaLimit
                ? 'Outgoing media exceeds the configured per-file archive limit.'
                : null;
            const saved = await archiveMineMessage({
              conversationId: archiveContext.conversationId,
              persona: archiveContext.persona,
              direction: 'outgoing',
              messageId: sent?.key?.id,
              timestamp: new Date(),
              content: contentText,
              rawMessage: payload,
              messageType: mediaKey || (payload.audio ? 'audio' : 'text'),
              archiveWarning,
              media: mediaBytes && !archiveWarning ? {
                kind: mediaKey,
                mimeType: String(payload.mimetype || (mediaKey === 'audio' ? 'audio/ogg' : 'application/octet-stream')),
                fileName: String(payload.fileName || ''),
                bytes: mediaBytes
              } : null
            });
            if (saved.saved) void recordMineMonitoringEvent(mediaBytes && !archiveWarning ? 'archive_media_saved' : 'archive_message_saved');
            if (archiveWarning) void recordMineMonitoringEvent('archive_failed');
          }
        } catch (archiveError) {
          console.error('Mine outgoing chat archive failed:', archiveError.message);
          void recordMineMonitoringEvent('archive_failed');
        }
        return sent;
      } catch (error) {
        const recipient = args[0];
        const scope = typeof recipient === 'string' && recipient.endsWith('@g.us') ? 'group' : 'private';
        void recordSpiTechEvent({ eventType: 'message_send_failed', scope, outcome: 'failed', component: 'whatsapp' });
        throw error;
      }
    };

    sock = currentSock;

    currentSock.ev.on('creds.update', saveCreds);

    currentSock.ev.on('connection.update', async (update) => {
      if (sock !== currentSock) return;

      const { connection, lastDisconnect, qr } = update;

      if (qr && !state.creds.registered && !pairingCodeRequested) {
        if (!phoneNumber) {
          console.error('Pairing required, but WHATSAPP_PHONE_NUMBER is missing.');
        } else if (!isValidPairingPhoneNumber) {
          console.error('Pairing required, but WHATSAPP_PHONE_NUMBER must contain 7–15 digits including the country code.');
        } else {
          pairingCodeRequested = true;

          try {
            console.log('Requesting WhatsApp pairing code...');

            const code =
              await currentSock.requestPairingCode(phoneNumber);

            if (process.env.WHATSAPP_PAIRING_CODE_LOGGING === 'true') {
              console.warn('TEMPORARY SECURITY OVERRIDE: WhatsApp pairing-code logging is enabled.');
              console.log('WhatsApp pairing code:', code);
              console.log('Enter it in WhatsApp > Linked Devices > Link with phone number instead.');
              process.env.WHATSAPP_PAIRING_CODE_LOGGING = 'false';
            } else {
              console.info('WhatsApp pairing code generated; plaintext logging is disabled. If a fresh pairing is required, enable WHATSAPP_PAIRING_CODE_LOGGING temporarily and disable it immediately after pairing.');
            }
          } catch (error) {
            pairingCodeRequested = false;
            console.error('Pairing code request failed:', error.message);
          }
        }
      }

      if (connection) {
        lastConnectionUpdate = new Date().toISOString();
      }

      if (connection === 'open') {
        reconnectAttempts = 0;
        isConnected = true;
        console.log('Spi_tech WhatsApp connection: OPEN');
        void recordSpiTechEvent({ eventType: 'connection_changed', scope: 'system', outcome: 'connected', component: 'whatsapp' });
      }

      if (connection === 'close') {
        isConnected = false;
        sock = null;
        clearIdleTimers();

        const statusCode =
          lastDisconnect?.error?.output?.statusCode;

        void recordSpiTechEvent({ eventType: 'connection_changed', scope: 'system', outcome: 'disconnected', component: 'whatsapp', detail: `status=${Number.isInteger(statusCode) ? statusCode : 'unknown'};reason=${statusCode === DisconnectReason.loggedOut ? 'logged_out' : 'transient_or_unknown'}` });
        console.error(
          'WhatsApp connection closed. Status:',
          statusCode || 'unknown'
        );
        if (statusCode === DisconnectReason.restartRequired) {
          console.info('WhatsApp requested a normal restart after pairing (515). Saved credentials are preserved; reconnecting once.');
          scheduleReconnect(1500);
          return;
        }

        if (statusCode === 405) {
          resetWhatsAppWebVersionCache();
          console.error('WhatsApp rejected the WebSocket handshake (405). Cleared the cached protocol revision; the next attempt will fetch a fresh version from WhatsApp or the maintained registry. Saved authentication will be preserved.');
          void recordSpiTechEvent({ eventType: 'connection_changed', scope: 'system', outcome: 'version_rejected', component: 'whatsapp', detail: 'http_405_live_version_refresh' });
        }

        if (statusCode === DisconnectReason.loggedOut) {
          console.error('WhatsApp reported loggedOut (401). Saved authentication is being preserved for diagnosis.');

          // A 401 is a definitive logged-out signal from Baileys, but automatic
          // deletion can destroy useful session evidence and create endless
          // pair/clear loops. Require an explicit, temporary owner opt-in.
          if (process.env.WHATSAPP_CLEAR_AUTH_ON_LOGGED_OUT === 'true' &&
              process.env.DATABASE_URL && globalThis.spiTechSupabasePool) {
            try {
              const deleted = await clearSupabaseAuthState(globalThis.spiTechSupabasePool);
              process.env.WHATSAPP_CLEAR_AUTH_ON_LOGGED_OUT = 'false';
              console.warn(`Owner-enabled auth reset cleared ${deleted} WhatsApp auth record(s). A fresh pairing will be requested.`);
              pairingCodeRequested = false;
              void recordSpiTechEvent({ eventType: 'connection_changed', scope: 'system', outcome: 'auth_reset', component: 'whatsapp', detail: 'owner_opt_in=true' });
              scheduleReconnect(1500);
            } catch (error) {
              console.error('Could not clear logged-out WhatsApp auth records:', error.message);
              console.error('Automatic re-pairing stopped; saved authentication was not intentionally reset.');
            }
          } else {
            console.error('Automatic auth deletion is disabled. Preserve the current database records; inspect the disconnect and enable WHATSAPP_CLEAR_AUTH_ON_LOGGED_OUT=true only for an intentional re-pair.');
            void recordSpiTechEvent({ eventType: 'connection_changed', scope: 'system', outcome: 'auth_preserved', component: 'whatsapp', detail: 'manual_repair_required' });
          }
          return;
        }

        console.log('Scheduling WhatsApp reconnection...');
        scheduleReconnect();
      }
    });

    currentSock.ev.on('messages.update', (updates) => {
      for (const update of updates || []) {
        const status = update.update?.status;
        if (status !== undefined) {
          const eventType = status >= 4 ? 'message_read' : status >= 3 ? 'message_delivery' : null;
          if (eventType) void recordSpiTechEvent({
            eventType,
            scope: 'system',
            outcome: status >= 4 ? 'read' : 'delivered',
            component: 'whatsapp_receipt'
          });
          console.log('Spi_tech outgoing message status:', {
            id: update.key?.id,
            status
          });
        }
      }
    });

    currentSock.ev.on('messages.upsert', async ({ messages, type }) => {
      if (sock !== currentSock || type !== 'notify') return;

      const incoming = messages.filter(
        (message) => !message.key?.fromMe
      );

      if (incoming.length === 0) return;

      lastIncomingMessageAt = new Date().toISOString();

      console.log(
        `WhatsApp delivered ${incoming.length} incoming message(s).`
      );

      for (const message of incoming) {
        void queueCloudMemoryMessage(createIncomingMessageArchiveRecord(message))
          .catch((archiveError) => console.warn('Incoming cloud archive queue failed:', archiveError.message));
        try {
          const ownerNumber = String(process.env.OWNER_PHONE_NUMBER || '').replace(/\D/g, '');
          const ownerChatJid = findOwnerPrivateChatJid(message, ownerNumber);
          if (ownerChatJid) {
            currentSock.spiTechOwnerChatJid = ownerChatJid;
            await recordOwnerActivity();
          }
          await handleMessage(currentSock, message);
        } catch (error) {
          recordRuntimeError('Message handling', error);
        }
      }
    });

    currentSock.ev.on('group-participants.update', async (update) => {
      if (sock !== currentSock) return;

      try {
        await handleParticipantUpdate(currentSock, update);
      } catch (error) {
        recordRuntimeError('Group participant update', error);
      }
    });

  } catch (error) {
    recordRuntimeError('WhatsApp startup', error);

    isConnected = false;
    sock = null;
    clearIdleTimers();

    // A rate-limited version source should not be hammered on the normal
    // short reconnect cadence. Wait 15 minutes before trying both live sources again.
    scheduleReconnect(/\b429\b/.test(String(error?.message || '')) ? 15 * 60 * 1000 : null);
  } finally {
    isStarting = false;
  }
}

startWhatsApp();


async function shutdown(signal) {
  if (shuttingDown) return;
  shuttingDown = true;
  console.log(`Spi_tech received ${signal}; shutting down cleanly.`);
  if (reconnectTimer) clearTimeout(reconnectTimer);
  clearInterval(proactiveCheckinTimer);
  clearInterval(autonomyTimer);
  clearInterval(cloudMemoryTimer);
  clearInterval(ownerGreetingTimer);
  clearInterval(suspensionTimer);
  clearInterval(groupIntelligenceTimer);
  clearInterval(aiCoreTimer);
  clearIdleTimers();
  const activeSocket = sock;
  if (activeSocket?.ws && activeSocket.ws.readyState !== 3) {
    await new Promise((resolve) => {
      const timeout = setTimeout(resolve, 5000);
      activeSocket.ws.once('close', () => {
        clearTimeout(timeout);
        resolve();
      });
      try {
        activeSocket.end?.(new Error(`Process shutdown: ${signal}`));
      } catch (error) {
        console.warn('Spi_tech socket shutdown warning:', error.message);
        clearTimeout(timeout);
        resolve();
      }
    });
  } else {
    try { activeSocket?.end?.(new Error(`Process shutdown: ${signal}`)); } catch (error) {
      console.warn('Spi_tech socket shutdown warning:', error.message);
    }
  }
  sock = null;
  isConnected = false;
  if (releaseWhatsAppInstanceLock) {
    const release = releaseWhatsAppInstanceLock;
    releaseWhatsAppInstanceLock = null;
    try {
      await release();
      console.info('Spi_tech released the exclusive WhatsApp session lock.');
    } catch (error) {
      console.warn('Spi_tech WhatsApp session lock release warning:', error.message);
    }
  }
  const closeServer = new Promise((resolve) => server.close(() => resolve()));
  const closeTasks = [closeServer, closeStore(), closeDeviceGateway(), closePersonalVaultPool(), closeCloudMemoryPool(), closeResearchKnowledgePool(), closeAutonomousWorkPool()];
  if (globalThis.spiTechSupabasePool) {
    const pool = globalThis.spiTechSupabasePool;
    globalThis.spiTechSupabasePool = null;
    closeTasks.push(pool.end());
  }
  await Promise.allSettled(closeTasks);
  process.exitCode = 0;
}

process.once('SIGTERM', () => { void shutdown('SIGTERM'); });
process.once('SIGINT', () => { void shutdown('SIGINT'); });
