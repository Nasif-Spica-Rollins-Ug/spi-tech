// Private conversation orchestration: model understanding, response generation,
// canonical identity context, and bounded short-term state form one application-level turn.
import { ABBIE_IDENTITY } from './abbie-identity.js';

const states = new Map();
const STATE_TTL_MS = 12 * 60 * 60 * 1000;
const MAX_STATES = 500;
const MAX_TRANSCRIPT_TURNS = 16;

function cleanText(value, limit) {
  return String(value || '')
    .replace(/[\u0000-\u001f\u007f]/g, ' ')
    .replace(/\s+/g, ' ')
    .trim()
    .slice(0, limit);
}

function safeMemoryText(value, limit) {
  const text = cleanText(value, limit);
  // Short-term conversational memory must never become a secret or sensitive
  // profile store. If a candidate summary looks sensitive, discard that field.
  if (!text || /\b(password|passcode|api.?key|access token|secret|credential|medical|diagnos(?:is|ed)|religion|politic(?:al|s)?|sexual|bank account)\b/i.test(text)) return '';
  if (/\b\+?\d[\d\s().-]{7,}\b/.test(text) || /\b[A-Z0-9._%+-]+@[A-Z0-9.-]+\.[A-Z]{2,}\b/i.test(text)) return '';
  return text;
}

function currentState(chatId, now = Date.now()) {
  const state = states.get(String(chatId));
  if (!state) return emptyState();
  if (now - state.updatedAt > STATE_TTL_MS) {
    states.delete(String(chatId));
    return emptyState();
  }
  return { ...state, openThreads: [...state.openThreads] };
}

function emptyState() {
  return { summary: '', activeTopic: '', openThreads: [], turns: 0, updatedAt: 0 };
}

const PROVOCATION_PATTERN = /\\b(?:useless|stupid|idiot|moron|shut up|nobody asked|can't do anything right|you never understand|annoying|dumb)\\b/i;
const POSITIVE_PATTERN = /\\b(?:miss(?:ed|ing)? you|miss(?:ed|ing)? talking|love you|thank(?:s| you)|sorry|my bad|haha|hahaha|lol|😂|🤣|too serious)\\b/i;
const BOUNDARY_PATTERN = /\\b(?:keep it respectful|i'm sorry you feel|i hear you're frustrated|i'm here to listen|i can pause|i'll pause|keep quiet|let's focus on that)\\b/i;

/**
 * Summarise only the immediate conversational tone so the response model can
 * react to the emotional sequence instead of resetting on every message.
 * This is derived from the bounded transcript and is never stored as a profile.
 */
export function deriveConversationContinuity(history = []) {
  const entries = (Array.isArray(history) ? history : []).slice(-12).map((entry) => ({
    role: entry?.role === 'model' ? 'assistant' : 'user',
    text: cleanText(entry?.parts?.map((part) => part?.text || '').join(' '), 1200)
  })).filter((entry) => entry.text);
  const provocations = entries
    .map((entry, index) => ({ ...entry, index }))
    .filter((entry) => entry.role === 'user' && PROVOCATION_PATTERN.test(entry.text));
  const lastProvocation = provocations.at(-1);
  const positiveAfterConflict = lastProvocation
    ? entries.slice(lastProvocation.index + 1).some((entry) => entry.role === 'user' && POSITIVE_PATTERN.test(entry.text))
    : false;
  const recentAssistantReplies = entries
    .filter((entry) => entry.role === 'assistant')
    .slice(-3)
    .map((entry) => entry.text.slice(0, 180));
  const repeatedProvocation = provocations.length >= 2;
  const recentBoundaryReplies = recentAssistantReplies.filter((reply) => BOUNDARY_PATTERN.test(reply)).length;

  return {
    recentConflict: Boolean(lastProvocation),
    provocationCount: provocations.length,
    repeatedProvocation,
    positiveAfterConflict,
    boundaryAlreadyUsed: recentBoundaryReplies > 0,
    recentAssistantReplies
  };
}

export function buildPrivateConversationTurn({ chatId, history = [], userText, isOwner = false, now = Date.now() }) {
  const transcript = (Array.isArray(history) ? history : [])
    .slice(-MAX_TRANSCRIPT_TURNS)
    .map((entry) => ({
      role: entry?.role === 'model' ? 'assistant' : 'user',
      text: cleanText(entry?.parts?.map((part) => part?.text || '').join(' '), 1200)
    }))
    .filter((entry) => entry.text);
  return {
    chatId: String(chatId || ''),
    isOwner: Boolean(isOwner),
    identityContext: {
      persona: {
        name: ABBIE_IDENTITY.personalName,
        serviceName: ABBIE_IDENTITY.botName,
        gender: ABBIE_IDENTITY.gender,
        dateOfBirth: ABBIE_IDENTITY.dateOfBirth
      },
      creator: {
        name: ABBIE_IDENTITY.creatorName,
        relationshipToAbbie: ABBIE_IDENTITY.creatorRelationship,
        isAlsoCreator: true,
        relationshipNature: ABBIE_IDENTITY.relationshipNature
      },
      currentSpeaker: isOwner
        ? {
            name: ABBIE_IDENTITY.creatorName,
            relationshipToAbbie: ABBIE_IDENTITY.creatorRelationship,
            isVerifiedCreator: true,
            addressDirectly: true
          }
        : {
            name: null,
            isVerifiedCreator: false,
            addressDirectly: false
          }
    },
    currentMessage: cleanText(userText, 2000),
    transcript,
    continuity: deriveConversationContinuity(history),
    priorState: currentState(chatId, now)
  };
}

export function parsePrivateConversationDecision(raw) {
  const source = String(raw || '').trim()
    .replace(/^```(?:json)?\s*/i, '')
    .replace(/\s*```$/, '');
  const start = source.startsWith('{') ? 0 : -1;
  const end = source.lastIndexOf('}');

  // Private chat replies must not depend on the model satisfying a JSON
  // metadata schema. Treat ordinary prose as the user-facing reply even if
  // it happens to contain braces; only parse JSON when the whole answer starts
  // with a JSON object.
  if (start < 0) {
    const reply = cleanText(source, 500);
    if (!reply || /^\[\[SILENT\]\]$/i.test(reply)) return null;
    return {
      understanding: {
        intent: 'general conversation',
        socialMeaning: 'natural conversational response',
        tone: 'neutral',
        responseStrategy: 'respond naturally to the latest message',
        confidence: 0.5
      },
      reply,
      preservePreviousState: true,
      conversationState: { summary: '', activeTopic: '', openThreads: [] }
    };
  }

  try {
    const parsed = JSON.parse(source.slice(start, end + 1));
    const understanding = parsed?.understanding && typeof parsed.understanding === 'object'
      ? parsed.understanding
      : {};
    const state = parsed?.conversationState && typeof parsed.conversationState === 'object'
      ? parsed.conversationState
      : null;
    const reply = cleanText(parsed?.reply, 500);

    // The user-facing reply is essential. Interpretation metadata and memory
    // are useful enhancements, but partial analysis must not discard a valid answer.
    if (!reply) return null;

    const intent = cleanText(understanding.intent, 120) || 'general conversation';
    const socialMeaning = cleanText(understanding.socialMeaning, 220) || intent;
    const responseStrategy = cleanText(understanding.responseStrategy, 160) ||
      'respond naturally to the latest message';
    const confidence = Number(understanding.confidence);
    return {
      understanding: {
        intent,
        socialMeaning,
        tone: cleanText(understanding.tone, 80) || 'neutral',
        responseStrategy,
        confidence: Number.isFinite(confidence) ? Math.max(0, Math.min(1, confidence)) : 0.5
      },
      reply,
      preservePreviousState: !state,
      conversationState: {
        summary: safeMemoryText(state?.summary, 700),
        activeTopic: safeMemoryText(state?.activeTopic, 120),
        openThreads: (Array.isArray(state?.openThreads) ? state.openThreads : [])
          .map((item) => safeMemoryText(item, 120))
          .filter(Boolean)
          .slice(0, 3)
      }
    };
  } catch {
    return null;
  }
}


/**
 * Keep low-stakes private small talk from turning into an interview.
 * Preserve the model's own wording, but remove the automatic follow-up
 * question/advice tail from simple greetings and short boredom remarks.
 */
export function shapePrivateSmallTalkReply(userText, answer) {
  const input = cleanText(userText, 300).toLowerCase();
  const reply = cleanText(answer, 500);
  if (!input || !reply) return reply;

  const simpleGreeting = /^(?:hi|hey|hello|yo|hiya|heya|good morning|morning(?: to you)?|good afternoon|afternoon|good evening|evening)(?:[.!]+)?$/.test(input);
  const shortBoredomRemark =
    input.split(/\s+/).length <= 12 &&
    /\b(?:boring|bored|dull)\b/.test(input) &&
    !/[?]/.test(input) &&
    !/\b(?:what|how|any ideas|suggest|recommend|should i|can you|give me|help me)\b/.test(input);

  if (!simpleGreeting && !shortBoredomRemark) return reply;

  let shaped = reply;
  if (shortBoredomRemark) {
    const adviceOrInterview = /\s+(?=(?:any particular reason|what'?s|would you like|do you want|are you up for|if you(?:'re| are) up for|maybe (?:a |you |try)|you could|try a |i(?:'ve| have) got|we could)\b)/i;
    const match = adviceOrInterview.exec(shaped);
    if (match) shaped = shaped.slice(0, match.index).trim();
  }

  // Preserve the model's own wording while dropping an engagement question
  // or advice tail. Include question marks as sentence boundaries.
  const firstSentence = shaped.match(/^.*?(?:[.!?…](?=\s|$)|$)/)?.[0]?.trim() || shaped;
  if (!firstSentence || /^\s*\?/.test(firstSentence)) return reply;
  return firstSentence.slice(0, 220);
}

export function commitPrivateConversationTurn(chatId, decision, now = Date.now()) {
  if (!chatId || !decision?.conversationState) return emptyState();
  const previous = currentState(chatId, now);
  const next = {
    ...(decision.preservePreviousState
      ? {
          summary: previous.summary,
          activeTopic: previous.activeTopic,
          openThreads: [...previous.openThreads]
        }
      : decision.conversationState),
    turns: previous.turns + 1,
    updatedAt: now
  };
  if (states.size >= MAX_STATES && !states.has(String(chatId))) {
    const oldest = [...states.entries()].sort((a, b) => a[1].updatedAt - b[1].updatedAt)[0];
    if (oldest) states.delete(oldest[0]);
  }
  states.set(String(chatId), next);
  return { ...next, openThreads: [...next.openThreads] };
}

export function clearPrivateConversationState(chatId) {
  if (chatId) states.delete(String(chatId));
  else states.clear();
}

export function getPrivateConversationState(chatId, now = Date.now()) {
  return currentState(chatId, now);
}
