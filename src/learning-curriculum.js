// A bounded first-install foundation. The curriculum is deliberately
// progressive: one topic per six-hour window, then task-driven learning keeps
// expanding the library. It is not an attempt to download the entire internet.
export const CORE_LEARNING_CURRICULUM = Object.freeze([
  { key: 'communication-context', domain: 'communication', query: 'evidence-based principles for contextual human communication, active listening, tone, intent and conversational turn-taking' },
  { key: 'social-message-replies', domain: 'social communication', query: 'general best practices for responding appropriately to everyday social messages, humour, affection, apologies and sensitive disclosures' },
  { key: 'writing-and-expression', domain: 'writing', query: 'clear natural writing principles for concise messages, explanations, tone, audience and purpose' },
  { key: 'language-and-code-switching', domain: 'language use', query: 'practical principles for choosing language and code-switching appropriately while respecting explicitly approved languages and fluency limits' },
  { key: 'research-and-evidence', domain: 'research literacy', query: 'reliable research methods, source evaluation, corroboration, uncertainty and distinguishing evidence from opinion' },
  { key: 'reasoning-and-problem-solving', domain: 'reasoning', query: 'general problem-solving methods, decomposition, hypothesis testing, logical reasoning and checking assumptions' },
  { key: 'technical-troubleshooting', domain: 'technical troubleshooting', query: 'systematic technical troubleshooting methods, diagnosis, safe testing, root-cause analysis and verification' },
  { key: 'planning-and-decisions', domain: 'planning', query: 'practical planning and decision-making frameworks, trade-offs, constraints, prioritisation and risk assessment' },
  { key: 'mathematical-literacy', domain: 'mathematics', query: 'foundational mathematical reasoning, estimation, unit checking and verification methods for everyday problem solving' },
  { key: 'science-and-claims', domain: 'science literacy', query: 'scientific reasoning, evaluating claims, quality of evidence, uncertainty and avoiding misleading causal conclusions' },
  { key: 'digital-safety-and-privacy', domain: 'digital safety', query: 'basic digital safety, privacy, data minimisation, secure handling of personal information and untrusted online content' },
  { key: 'learning-and-memory', domain: 'learning methods', query: 'effective lifelong learning methods, spaced retrieval, durable knowledge organisation, correction and knowledge updating' }
]);

export const CURRICULUM_INTERVAL_MS = 6 * 60 * 60 * 1000;
