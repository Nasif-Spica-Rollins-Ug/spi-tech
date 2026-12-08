# Spi_tech Autonomous Intelligence

This feature adds an autonomous activity layer without replacing the existing brain, persona instructions, message handler, group-memory model, image generator, voice-note generator, or Baileys socket.

## Defaults

- High autonomy is enabled by default, matching the approved owner configuration.
- The planner may choose no action, one group contribution, or one WhatsApp status per cycle.
- A cycle runs no more often than every six hours.
- At most one group contribution is sent per cycle, and each group has a 24-hour cooldown.
- Status publishing has a separate 24-hour cooldown.
- Groups are eligible only when enabled, currently joined, and explicitly awake (`conversationSleeping === false`).
- Text, image, and audio group actions reuse the existing AI, image, and voice services.
- Statuses support text and image content. The status recipient list is limited to the bot's own account and verified participants from its currently joined groups. It does not assume that every phone contact is available to the service.

## Privacy and scope

The planner receives aggregate group activity only. It does not read private-chat transcripts, enumerate a contact list, or forward private messages into groups or statuses. Proactive private-chat messaging remains governed by existing opt-in/check-in behaviour; this feature does not start unsolicited private conversations.

Status publication uses Baileys' `status@broadcast` mechanism with an explicit `statusJidList`. WhatsApp/Baileys behaviour can change, and an accepted send operation is not proof that a status is visible to every contact. Verify actual visibility from a linked phone before treating status publishing as production-confirmed.

## Owner controls

The authenticated owner dashboard exposes:
- `GET /api/dashboard/autonomy` — current state and recent audit entries.
- `POST /api/dashboard/autonomy` — accepts only boolean `enabled` and `statusAutoPublish` values.

Disabling autonomy stops autonomous group actions and status publishing without disabling the WhatsApp connection or existing commands.

## Reliability

Every accepted autonomous send is recorded in the existing persistent bot settings store. Planner output is constrained to a fixed action allowlist and bounded text/prompt lengths. A malformed AI response is ignored. The scheduler is serialized within the process and uses the existing WhatsApp socket; it does not create another Baileys session.

## Validation still required

- Run the repository's complete `yarn test` suite and CI workflows.
- Verify status visibility and recipient behaviour using a real linked WhatsApp phone.
- Verify configured image/TTS provider quotas before enabling image/audio actions in a production environment.
- Private-chat autonomous initiation is intentionally not included until a per-contact opt-in mechanism exists.
