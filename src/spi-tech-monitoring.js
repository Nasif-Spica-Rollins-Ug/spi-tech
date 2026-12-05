export const SPI_TECH_MONITORING_API_VERSION = '1.1.0';
export const SPI_TECH_MONITORING_SCHEMA_VERSION = 2;

const EVENT_TYPES = new Set([
  'message_received',
  'message_processed',
  'message_processing_failed',
  'message_sent',
  'message_delivery',
  'message_read',
  'message_send_failed',
  'connection_changed',
  'runtime_error',
  'bot_started',
  'phone_command_queued',
  'phone_command_completed',
  'phone_command_failed'
]);

const SCOPES = new Set(['group', 'private', 'system']);

export function sanitizeSpiTechMonitoringEvent(input) {
  if (!input || typeof input !== 'object') return null;
  const eventType = String(input.eventType || '');
  if (!EVENT_TYPES.has(eventType)) return null;

  const scope = SCOPES.has(input.scope) ? input.scope : 'system';
  const outcome = /^[a-z_]{1,24}$/.test(String(input.outcome || 'ok'))
    ? String(input.outcome || 'ok')
    : 'ok';
  const component = String(input.component || 'runtime')
    .toLowerCase()
    .replace(/[^a-z0-9_.-]/g, '_')
    .slice(0, 48) || 'runtime';
  const duration = Number(input.durationMs);

  return {
    eventType,
    scope,
    outcome,
    component,
    durationMs: Number.isFinite(duration) && Number.isInteger(duration) && duration >= 0 && duration <= 600000
      ? duration
      : null,
    // Operational diagnostic only: never accept message text, phone numbers,
    // JIDs, pairing codes, tokens, or arbitrary exception contents.
    detail: typeof input.detail === 'string' && /^(?:status=(?:[0-9]{3}|unknown);reason=(?:logged_out|transient_or_unknown)|owner_opt_in=true|manual_repair_required)$/.test(input.detail)
      ? input.detail
      : null
  };
}

export function normalizeMonitoringPeriod(value) {
  const period = String(value || 'day').toLowerCase();
  return ['day', 'week', 'month'].includes(period) ? period : null;
}

export function monitoringRange(period, now = Date.now()) {
  const normalized = normalizeMonitoringPeriod(period);
  if (!normalized) return null;

  // Reporting days follow the user's configured Kampala timezone (UTC+3).
  const kampalaOffsetMs = 3 * 60 * 60 * 1000;
  const localNow = new Date(now + kampalaOffsetMs);
  const localStart = new Date(Date.UTC(
    localNow.getUTCFullYear(),
    localNow.getUTCMonth(),
    localNow.getUTCDate()
  ));

  if (normalized === 'week') {
    const daysSinceMonday = (localStart.getUTCDay() + 6) % 7;
    localStart.setUTCDate(localStart.getUTCDate() - daysSinceMonday);
  } else if (normalized === 'month') {
    localStart.setUTCDate(1);
  }

  return {
    period: normalized,
    from: new Date(localStart.getTime() - kampalaOffsetMs).toISOString(),
    to: new Date(now).toISOString()
  };
}

export function normalizeMonitoringLimit(value, fallback = 30) {
  const parsed = Number.parseInt(String(value ?? ''), 10);
  return Number.isInteger(parsed) ? Math.min(100, Math.max(1, parsed)) : fallback;
}
