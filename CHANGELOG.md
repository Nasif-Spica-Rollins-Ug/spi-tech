# Changelog

All notable changes to Spi_tech are recorded here. Versions follow Semantic Versioning conventions.

## [0.1.5] - 2026-12-05

### Improved
- Added WhatsApp delivery and read receipt event support to monitoring telemetry.
- Added Abbie's Android monitoring insights for connection health, processing gaps, failures, memory, CPU load, and uptime.

### Fixed
- Accepted delivery and read receipt event types that were previously emitted but rejected by the monitoring event sanitizer.

## [0.1.4] - 2026-12-05

### Fixed
- Added private-chat reply shaping so simple greetings do not gain automatic follow-up questions.
- Kept short boredom remarks to a brief acknowledgement instead of unsolicited suggestions or a list of activities.
- Added focused regression tests for greetings, casual remarks, and genuine requests for advice.

## [0.1.3] - 2026-12-05

### Improved
- Made Abbie's everyday small talk more natural, responsive, and less scripted.
- Removed pressure to end every message with a question; natural statements and reactions can complete a turn.
- Added explicit guidance against repetitive greetings and overusing forms of address such as “bro”.
- Prevented invented offline activities, such as claiming to listen to music or scroll through videos.
- Added examples showing how to respond simply to ordinary check-ins and open-ended remarks without unsolicited advice.

## [0.1.2] - 2026-12-05

### Improved
- Made private chats and group conversations feel more natural and less like customer-service scripts.
- Kept greetings and everyday small talk brief, with one conversational thought at a time.
- Reduced unsolicited advice, unnecessary lists, and follow-up questions added just to keep a chat going.
- Allowed fuller answers for complex questions, explicit requests for detail, and meaningful news updates.
- Preserved Spi_tech's established assistant name and identity.

### Versioning
- The package version is the source-of-truth release number.
- Future releases should update this changelog with their improvements and fixes.
