import { ABBIE_CHARACTER_PROFILE } from './abbie-character-profile.js';
import { getBotSettings, updateBotSettings } from './store.js';

const ARRAY_FIELDS = new Set([
  'personality.qualities', 'personality.communication', 'personality.problemSolving',
  'preferences.entertainment', 'preferences.hobbies', 'preferences.conversationTopics',
  'emotionalExpression.affection', 'conversationalExpressions', 'humour',
  'values', 'memoryPreferences', 'creativity', 'growth.aspirations'
]);

const EDITABLE_FIELDS = new Set([
  'characterFraming.identity', 'characterFraming.coreConsistency',
  'personality.qualities', 'personality.communication', 'personality.opinions',
  'personality.problemSolving', 'personality.unknowns', 'personality.mistakes',
  'personality.limitations',
  'preferences.favouriteColour', 'preferences.foodPreference',
  'preferences.musicPreference', 'preferences.favouriteDrink',
  'preferences.favouriteArtist', 'preferences.favouriteSong',
  'preferences.entertainment', 'preferences.hobbies', 'preferences.conversationTopics',
  'emotionalExpression.happiness', 'emotionalExpression.sadness',
  'emotionalExpression.affection', 'emotionalExpression.variation',
  'emotionalExpression.emotionalIntelligence',
  'conversationalExpressions', 'humour',
  'socialBehaviour.greetings', 'socialBehaviour.jokes',
  'socialBehaviour.familiarPeople', 'socialBehaviour.otherContacts',
  'socialBehaviour.rudePeople', 'socialBehaviour.conflict',
  'values', 'memoryPreferences', 'growth.interests',
  'growth.aspirations', 'growth.goals', 'creativity', 'initiative'
]);

function clone(value) {
  return JSON.parse(JSON.stringify(value));
}

function setPath(target, path, value) {
  const parts = path.split('.');
  let cursor = target;
  for (const part of parts.slice(0, -1)) {
    cursor[part] ||= {};
    cursor = cursor[part];
  }
  cursor[parts.at(-1)] = value;
}

function mergeDeep(base, override) {
  if (!override || typeof override !== 'object' || Array.isArray(override)) return clone(base);
  const result = clone(base);
  for (const [key, value] of Object.entries(override)) {
    if (value && typeof value === 'object' && !Array.isArray(value) && result[key] && typeof result[key] === 'object') {
      result[key] = mergeDeep(result[key], value);
    } else {
      result[key] = clone(value);
    }
  }
  return result;
}

export function validateAbbieProfileOverride(field, rawValue) {
  const key = String(field || '').trim();
  if (!EDITABLE_FIELDS.has(key)) {
    throw new Error('That profile field is not editable. Use !abbie-profile show to see the profile.');
  }
  const raw = String(rawValue ?? '').trim();
  if (!raw || raw.length > 240) throw new Error('Provide a value between 1 and 240 characters.');
  if (ARRAY_FIELDS.has(key)) {
    const items = raw.split('|').map((item) => item.trim()).filter(Boolean);
    if (!items.length || items.length > 12 || items.some((item) => item.length > 80)) {
      throw new Error('List values must contain 1–12 items, separated with |, each no longer than 80 characters.');
    }
    return items;
  }
  return raw;
}

export function mergeAbbieCharacterProfile(overrides = {}) {
  return mergeDeep(ABBIE_CHARACTER_PROFILE, overrides);
}

export async function getAbbieCharacterProfile() {
  const settings = await getBotSettings();
  return mergeAbbieCharacterProfile(settings.abbieCharacterProfileOverrides || {});
}

export async function setAbbieCharacterProfileField(field, rawValue) {
  const value = validateAbbieProfileOverride(field, rawValue);
  await updateBotSettings((settings) => {
    const overrides = clone(settings.abbieCharacterProfileOverrides || {});
    setPath(overrides, field, value);
    return { ...settings, abbieCharacterProfileOverrides: overrides };
  });
  return getAbbieCharacterProfile();
}

export async function resetAbbieCharacterProfile() {
  await updateBotSettings((settings) => {
    const next = { ...settings };
    delete next.abbieCharacterProfileOverrides;
    return next;
  });
  return ABBIE_CHARACTER_PROFILE;
}

export function formatAbbieCharacterProfile(profile) {
  return JSON.stringify(profile, null, 2);
}
