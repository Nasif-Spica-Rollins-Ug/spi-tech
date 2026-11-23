import { randomBytes } from 'node:crypto';
import { getGroup, updateGroup } from './store.js';

const clean = (value) => String(value || '').replace(/\s+/g, ' ').trim().slice(0, 300);

export function normalizeRulebookText(value) {
  return String(value || '').replace(/\r\n?/g, '\n').trim();
}

export async function importGroupRulebook(groupId, text) {
  const content = normalizeRulebookText(text);
  if (!groupId || content.length < 8) throw new Error('The rulebook must contain at least 8 characters.');
  if (content.length > 5000) throw new Error('The rulebook is too long. Keep it under 5,000 characters.');
  let result = null;
  await updateGroup(groupId, (group) => {
    group.rules = Array.isArray(group.rules) ? group.rules : [];
    if (group.rules.some((rule) => rule.text === content)) {
      throw new Error('This exact rulebook is already imported for this group.');
    }
    if (group.rules.length >= 50) throw new Error('This group already has 50 approved rule entries.');
    result = { id: makeId(), text: content, createdAt: new Date().toISOString(), type: 'rulebook' };
    group.rules.push(result);
    return group;
  });
  return result;
}
const makeId = () => randomBytes(3).toString('hex');

export function extractRuleSuggestion(text) {
  const value = clean(text);
  if (!value) return null;
  const match = value.match(/^(?:suggest(?:ion)?\s+(?:a\s+)?rule|group\s+rule)\s*[:,-]\s*(.{8,})$/i);
  return match ? clean(match[1]) : null;
}

export async function addRuleSuggestion(groupId, text) {
  const content = clean(text);
  if (!groupId || content.length < 8) return null;
  let result = null;
  await updateGroup(groupId, (group) => {
    group.pendingRuleSuggestions = Array.isArray(group.pendingRuleSuggestions) ? group.pendingRuleSuggestions : [];
    const duplicate = group.pendingRuleSuggestions.find((item) => item.text.toLowerCase() === content.toLowerCase());
    if (duplicate) { result = duplicate; return group; }
    if (group.pendingRuleSuggestions.length >= 50) throw new Error('The pending rule-suggestion queue is full.');
    result = { id: makeId(), text: content, suggestedAt: new Date().toISOString() };
    group.pendingRuleSuggestions.push(result);
    return group;
  });
  return result;
}

export async function getGroupRules(groupId) {
  const group = await getGroup(groupId);
  return Array.isArray(group.rules) ? group.rules : [];
}

export async function getPendingRuleSuggestions(groupId) {
  const group = await getGroup(groupId);
  return Array.isArray(group.pendingRuleSuggestions) ? group.pendingRuleSuggestions : [];
}

export async function addApprovedGroupRule(groupId, text) {
  const content = clean(text);
  if (!groupId || content.length < 8) throw new Error('A group rule must contain at least 8 characters.');
  let result = null;
  await updateGroup(groupId, (group) => {
    group.rules = Array.isArray(group.rules) ? group.rules : [];
    if (group.rules.some((rule) => rule.text.toLowerCase() === content.toLowerCase())) {
      throw new Error('That rule already exists in this group.');
    }
    if (group.rules.length >= 50) throw new Error('This group already has 50 rules.');
    result = { id: makeId(), text: content, createdAt: new Date().toISOString() };
    group.rules.push(result);
    return group;
  });
  return result;
}

export async function approveRuleSuggestion(groupId, suggestionId) {
  let approved = null;
  await updateGroup(groupId, (group) => {
    group.rules = Array.isArray(group.rules) ? group.rules : [];
    group.pendingRuleSuggestions = Array.isArray(group.pendingRuleSuggestions) ? group.pendingRuleSuggestions : [];
    const index = group.pendingRuleSuggestions.findIndex((item) => item.id === String(suggestionId || ''));
    if (index < 0) return group;
    const [suggestion] = group.pendingRuleSuggestions.splice(index, 1);
    const duplicate = group.rules.find((rule) => rule.text.toLowerCase() === suggestion.text.toLowerCase());
    if (duplicate) { approved = duplicate; return group; }
    if (group.rules.length >= 50) {
      group.pendingRuleSuggestions.splice(index, 0, suggestion);
      throw new Error('This group already has 50 rules.');
    }
    approved = { id: makeId(), text: suggestion.text, createdAt: new Date().toISOString() };
    group.rules.push(approved);
    return group;
  });
  return approved;
}

export async function rejectRuleSuggestion(groupId, suggestionId) {
  let rejected = false;
  await updateGroup(groupId, (group) => {
    const pending = Array.isArray(group.pendingRuleSuggestions) ? group.pendingRuleSuggestions : [];
    group.pendingRuleSuggestions = pending.filter((item) => item.id !== String(suggestionId || ''));
    rejected = pending.length !== group.pendingRuleSuggestions.length;
    return group;
  });
  return rejected;
}

export async function removeGroupRule(groupId, ruleId) {
  let removed = false;
  await updateGroup(groupId, (group) => {
    const rules = Array.isArray(group.rules) ? group.rules : [];
    group.rules = rules.filter((item) => item.id !== String(ruleId || ''));
    removed = rules.length !== group.rules.length;
    return group;
  });
  return removed;
}
