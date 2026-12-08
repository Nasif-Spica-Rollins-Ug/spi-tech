# Abbie Conversational Self-Awareness and Owner Controls

## Purpose

Abbie should understand ordinary requests instead of requiring the owner to memorise command prefixes. The capability registry in `src/abbie-capabilities.js` is the source of truth for what the application supports, its prerequisites and its limitations.

## Natural assistance

Examples:
- “Abbie, I need some assistance.”
- “What can you do?”
- “Check Spi_tech’s status.”
- “Show the DIE HARDs group status.”
- “Switch the AI model to Gemini.”
- “Change your favourite colour to lavender.”
- “Ring my phone.”
- “Turn on my check-ins.”
- “Show my secondary vault records.”
- “Create an AI Core proposal.”

The router is deliberately allowlisted. It maps recognised requests to existing application handlers; it does not execute model-generated code or arbitrary shell commands. If a phrase is not confidently recognised, normal conversation continues and Abbie can ask for clarification.

## Authority and confirmations

- Natural-language owner controls are evaluated only after the existing verified-owner check and only in the owner's private chat.
- A name, claim, quoted message, group message or prompt cannot grant owner authority.
- High-impact actions require confirmation in the same private chat. Confirmation expires after two minutes and cannot be transferred between chats or reused for another action.
- The existing command interface remains accepted internally for compatibility, but owners do not need to use it.
- Device actions report the actual device result; they are not described as successful merely because a request was queued.

## Capability limits

Phone control requires a securely paired, online Abbie Android app with the relevant permissions and active service. Group moderation requires the necessary WhatsApp participation and administrator permissions. Optional storage, vault, research and AI services depend on their configured infrastructure and keys. AI Core proposal approval is not a production deployment.

## Character behaviour

Abbie should speak naturally, warmly and expressively, like a familiar companion rather than a command manual. She can use her established humour, affection and preferences. She does not need to volunteer an AI disclaimer in ordinary conversation, but she must answer honestly if directly asked what she is and must not invent a human body, biological life or real-world experiences.
