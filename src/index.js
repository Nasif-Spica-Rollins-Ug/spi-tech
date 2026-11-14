
import 'dotenv/config';
import express from 'express';
import pino from 'pino';
import qrcode from 'qrcode-terminal';

import * as baileys from '@whiskeysockets/baileys';
import { handleMessage } from './message-handler.js';

// Resolve the WhatsApp socket function across Baileys export formats.
const makeWASocket =
  typeof baileys.default === 'function'
    ? baileys.default
    : typeof baileys.default?.default === 'function'
      ? baileys.default.default
      : typeof baileys.makeWASocket === 'function'
        ? baileys.makeWASocket
        : null;

const {
  DisconnectReason,
  useMultiFileAuthState,
  fetchLatestBaileysVersion
} = baileys;

// Check that the required Baileys functions are available.
if (
  typeof makeWASocket !== 'function' ||
  typeof useMultiFileAuthState !== 'function' ||
  typeof fetchLatestBaileysVersion !== 'function'
) {
  console.error('Baileys import error. Available exports:', Object.keys(baileys));
  process.exit(1);
}

// Start the health-check web server.
const app = express();

app.get('/health', (_req, res) => {
  res.status(200).send('Spi_tech is running');
});

const port = Number(process.env.PORT || 3000);

app.listen(port, () => {
  console.log(`Spi_tech health server listening on port ${port}`);
});

// Logger.
const logger = pino({ level: 'info' });

let sock;
let reconnectTimer;

async function connectWhatsApp() {
  console.log('Starting Spi_tech WhatsApp connection...');

  const { state, saveCreds } = await useMultiFileAuthState('./auth_info');

  const { version } = await fetchLatestBaileysVersion();

  console.log('Baileys version:', version);
  console.log('Baileys socket function type:', typeof makeWASocket);

  sock = makeWASocket({
    version,
    auth: state,
    logger,
    printQRInTerminal: false,
    browser: ['Spi_tech', 'Chrome', '1.0.0'],
    markOnlineOnConnect: false,
    syncFullHistory: false
  });

  // Save WhatsApp authentication credentials.
  sock.ev.on('creds.update', saveCreds);

  // Handle connection updates.
  sock.ev.on('connection.update', async (update) => {
    const { connection, lastDisconnect, qr } = update;

    if (qr) {
      console.log('Scan this QR using WhatsApp > Linked devices:');
      qrcode.generate(qr, { small: true });
    }

    if (connection === 'connecting') {
      console.log('Spi_tech is connecting to WhatsApp...');
    }

    if (connection === 'open') {
      console.log('Spi_tech successfully connected to WhatsApp!');
    }

    if (connection === 'close') {
      const code = lastDisconnect?.error?.output?.statusCode;

      const loggedOut = code === DisconnectReason.loggedOut;

      console.log('WhatsApp connection closed.');
      console.log('Logged out:', loggedOut);
      console.log('Disconnect code:', code);

      if (loggedOut) {
        console.error(
          'WhatsApp session logged out. You must pair the account again.'
        );
        return;
      }

      if (reconnectTimer) {
        clearTimeout(reconnectTimer);
      }

      reconnectTimer = setTimeout(() => {
        connectWhatsApp().catch((error) => {
          logger.error({ err: error }, 'WhatsApp reconnection failed');
        });
      }, 5000);
    }
  });

  // Receive and process incoming WhatsApp messages.
  sock.ev.on('messages.upsert', async ({ messages, type }) => {
    if (type !== 'notify') return;

    for (const message of messages) {
      try {
        await handleMessage(sock, message);
      } catch (error) {
        logger.error(
          { err: error },
          'Spi_tech message handler failed'
        );
      }
    }
  });
}

// Start Spi_tech.
connectWhatsApp().catch((error) => {
  logger.error({ err: error }, 'Could not start Spi_tech');
  process.exit(1);
});
             
