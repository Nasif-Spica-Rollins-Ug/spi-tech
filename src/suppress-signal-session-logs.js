import { installSignalSessionLogFilter } from './signal-session-log-filter.js';

// Install before Baileys/libsignal is imported so captured stdout/stderr writers
// are filtered too.
installSignalSessionLogFilter();
