// Keep the Groq model selection aligned with currently supported production IDs.
// Llama 3.1 8B and Llama 3.3 70B were retired for non-enterprise usage.
const RETIRED_GROQ_MODELS = Object.freeze({
  'llama-3.1-8b-instant': 'openai/gpt-oss-20b',
  'llama-3.3-70b-versatile': 'openai/gpt-oss-120b'
});

export function resolveGroqModel(configuredModel) {
  const model = typeof configuredModel === 'string'
    ? configuredModel.trim()
    : '';

  if (!model) return 'openai/gpt-oss-20b';
  return RETIRED_GROQ_MODELS[model] || model;
}
