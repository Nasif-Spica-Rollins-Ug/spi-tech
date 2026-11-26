import { getBotSettings, updateBotSettings } from './store.js';
import { generateAIText } from './brain.js';

const MAX_PROPOSALS = 20;
const MAX_EVENTS = 40;

const DEFAULT_STATE = Object.freeze({
  version: 1,
  automaticPlanningEnabled: true,
  nextId: 1,
  proposals: [],
  events: [],
  lastProposalAt: null,
  lastPlanningAttemptAt: null
});

function normalizeState(value = {}) {
  return {
    ...DEFAULT_STATE,
    ...value,
    automaticPlanningEnabled: true,
    nextId: Math.max(1, Number(value.nextId) || 1),
    proposals: Array.isArray(value.proposals) ? value.proposals.slice(-MAX_PROPOSALS) : [],
    events: Array.isArray(value.events) ? value.events.slice(-MAX_EVENTS) : []
  };
}

export function parseCoreProposal(raw) {
  const text = String(raw || '').trim();
  if (!text) return null;
  const unfenced = text.replace(/^\`\`\`(?:json)?\s*/i, '').replace(/\s*\`\`\`$/, '').trim();
  const start = unfenced.indexOf('{');
  const end = unfenced.lastIndexOf('}');
  if (start < 0 || end <= start) return null;

  try {
    const parsed = JSON.parse(unfenced.slice(start, end + 1));
    const title = String(parsed.title || '').trim().slice(0, 180);
    const rationale = String(parsed.rationale || '').trim().slice(0, 900);
    const planValue = Array.isArray(parsed.plan) ? parsed.plan : String(parsed.plan || '').split(/\n+/);
    const plan = planValue
      .map((step) => String(step || '').replace(/^\s*(?:[-*•]|\d+[.)])\s*/, '').trim())
      .filter(Boolean)
      .slice(0, 6)
      .map((step) => step.slice(0, 350));
    if (!title || !rationale || plan.length < 2) return null;
    return { title, rationale, plan };
  } catch {
    return null;
  }
}

function eventFor(state, type, detail) {
  return [{
    type,
    detail: String(detail || '').slice(0, 300),
    at: new Date().toISOString()
  }, ...state.events].slice(0, MAX_EVENTS);
}

export async function getAICoreState() {
  const settings = await getBotSettings();
  return normalizeState(settings.aiCore);
}

export function getAICoreIntervalMs() {
  const hours = Number(process.env.AI_CORE_INTERVAL_HOURS || 6);
  const safeHours = Number.isFinite(hours) ? Math.min(168, Math.max(1, hours)) : 6;
  return safeHours * 60 * 60 * 1000;
}

// Persist the planning window before making an AI request so a restart or
// transient provider failure cannot cause a request every scheduler tick.
export async function claimAICorePlanningWindow(now = Date.now()) {
  const current = await getAICoreState();
  if (!current.automaticPlanningEnabled) return false;
  const last = current.lastPlanningAttemptAt ? new Date(current.lastPlanningAttemptAt).getTime() : 0;
  if (last && now - last < getAICoreIntervalMs()) return false;
  await updateBotSettings((settings) => {
    const state = normalizeState(settings.aiCore);
    return {
      ...settings,
      aiCore: {
        ...state,
        lastPlanningAttemptAt: new Date(now).toISOString(),
        events: eventFor(state, 'planning_started', 'Automatic improvement proposal cycle started.')
      }
    };
  });
  return true;
}

export async function getPendingAICoreNotifications() {
  const state = await getAICoreState();
  return state.proposals.filter((proposal) =>
    proposal.status === 'proposed' && !proposal.notificationSentAt
  );
}

export async function markAICoreProposalNotified(id) {
  const wanted = String(id || '').trim();
  if (!wanted) return false;
  let marked = false;
  await updateBotSettings((settings) => {
    const state = normalizeState(settings.aiCore);
    const proposals = state.proposals.map((proposal) => {
      if (proposal.id !== wanted || proposal.notificationSentAt) return proposal;
      marked = true;
      return { ...proposal, notificationSentAt: new Date().toISOString() };
    });
    return marked ? { ...settings, aiCore: { ...state, proposals } } : settings;
  });
  return marked;
}

export function formatAICoreProposalNotification(proposal, prefix = '!') {
  return [
    `AI Core proposal ready [${proposal.id}]`,
    proposal.title,
    '',
    `Why: ${proposal.rationale}`,
    '',
    'Proposed steps:',
    ...proposal.plan.map((step, index) => `${index + 1}. ${step}`),
    '',
    'This is a review proposal only — no code has been changed or deployed.',
    `Review: ${prefix}core proposals`,
    `Approve for manual work: ${prefix}core approve ${proposal.id}`,
    `Reject: ${prefix}core reject ${proposal.id}`
  ].join('\n');
}

export async function createAICoreProposal() {
  const current = await getAICoreState();
  const recentTitles = current.proposals.slice(0, 8).map((item) => item.title);
  const systemPrompt = [
    'You are the planning component of Spi_tech, a WhatsApp assistant.',
    'You may only recommend work. You cannot execute tools, change code, deploy, send messages, access credentials, or make external changes.',
    'Be realistic, careful, privacy-preserving, and specific. Never invent current system status or claim a feature is broken without evidence.',
    'Return one JSON object only, with keys: title, rationale, plan. plan must be an array of 2 to 6 short steps.'
  ].join(' ');
  const userPrompt = [
    'Propose one small, useful improvement for this project.',
    'Known context: Spi_tech is a Node.js WhatsApp assistant using Baileys. It already has group and private conversation handling, owner-only commands, moderation, Uganda news and trends, image generation, voice replies, an existing AI-provider router, and PostgreSQL-backed persistent settings.',
    'Choose a bounded improvement in reliability, safety, maintainability, testing, or user usefulness.',
    'Do not suggest payment integrations, credential handling, collecting private conversations, autonomous code changes, deployments, sending WhatsApp messages, moderation actions, or other external side effects.',
    'All proposals require the owner to review and manually implement them. Approval in this system does not execute anything.',
    recentTitles.length ? 'Avoid repeating these recent proposals: ' + recentTitles.join(' | ') : 'There are no earlier proposals to avoid.',
    'Return JSON only.'
  ].join('\n\n');

  const answer = await generateAIText({
    systemPrompt,
    userPrompt,
    maxOutputTokens: 1000,
    temperature: 0.25
  });
  const parsed = parseCoreProposal(answer);
  if (!parsed) {
    await updateBotSettings((settings) => {
      const state = normalizeState(settings.aiCore);
      return {
        ...settings,
        aiCore: {
          ...state,
          events: eventFor(state, 'planning_unavailable', answer ? 'The model response was not valid proposal JSON.' : 'No configured AI provider returned a proposal.')
        }
      };
    });
    return null;
  }

  let savedProposal = null;
  await updateBotSettings((settings) => {
    const state = normalizeState(settings.aiCore);
    savedProposal = {
      id: String(state.nextId),
      ...parsed,
      status: 'proposed',
      createdAt: new Date().toISOString()
    };
    return {
      ...settings,
      aiCore: {
        ...state,
        nextId: state.nextId + 1,
        proposals: [savedProposal, ...state.proposals].slice(0, MAX_PROPOSALS),
        events: eventFor(state, 'proposal_created', savedProposal.title),
        lastProposalAt: savedProposal.createdAt
      }
    };
  });
  return savedProposal;
}

export async function decideAICoreProposal(id, decision) {
  const wanted = String(id || '').trim();
  if (!wanted || !['approved_for_manual_work', 'rejected'].includes(decision)) return null;
  let updated = null;
  await updateBotSettings((settings) => {
    const state = normalizeState(settings.aiCore);
    const proposals = state.proposals.map((proposal) => {
      if (proposal.id !== wanted) return proposal;
      if (proposal.status !== 'proposed') return proposal;
      updated = { ...proposal, status: decision, decidedAt: new Date().toISOString() };
      return updated;
    });
    if (!updated) return settings;
    return {
      ...settings,
      aiCore: {
        ...state,
        proposals,
        events: eventFor(state, decision, `Proposal ${wanted}: ${updated.title}`)
      }
    };
  });
  return updated;
}

export function formatAICoreStatus(state) {
  const proposals = state.proposals || [];
  const pending = proposals.filter((item) => item.status === 'proposed').length;
  const approved = proposals.filter((item) => item.status === 'approved_for_manual_work').length;
  return [
    'Spi_tech AI Core',
    'Integration: inside Spi_tech',
    'Planning: automatic proposal preparation',
    'Automatic planning: ON (one proposal per configured interval)',
    `Saved proposals: ${proposals.length} (${pending} pending, ${approved} approved for manual work)`,
    `Last proposal: ${state.lastProposalAt || 'never'}`,
    `Last planning attempt: ${state.lastPlanningAttemptAt || 'not yet'}`,
    'Safety: proposals only; no code changes, merges, deployments or WhatsApp group actions are executed.'
  ].join('\n');
}
