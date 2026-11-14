
import 'dotenv/config';
import express from 'express';
import pino from 'pino';
import * as baileys from '@whiskeysockets/baileys';
import { handleMessage } from './message-handler.js';

// Support different Baileys export formats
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

if (
  !makeWASocket ||
  !DisconnectReason ||
  !useMultiFileAuthState ||
  !fetchLatestBaileysVersion
) {
  throw new Error('Baileys exports are missing or incompatible.');
}

// Read the WhatsApp number from Render environment variables
const phoneNumber = process.env.WHATSAPP_PHONE_NUMBER;

if (!phoneNumber || !/^\d+$/.test(phoneNumber)) {
  throw new Error(
    'WHATSAPP_PHONE_NUMBER is missing or invalid. Use country code and digits only.'
  );
}

const logger = pino({ level: process.env.LOG_LEVEL || 'info' });

// Small web server for Render health checks
const app = express();
let whatsappConnected = false;

app.get('/', (_req, res) => {
  res.send('Spi_tech is running.');
});

app.get('/health', (_req, res) => {
  res.status(whatsappConnected ? 200 : 503).json({
    service: 'Spi_tech',
    whatsapp: whatsappConnected ? 'connected' : 'not connected'
  });
});

const PORT = process.env.PORT || 3000;

app.listen(PORT, '0.0.0.0', () => {
  console.log(`Spi_tech server listening on port ${PORT}`);
});

let reconnecting = false;

async function startWhatsApp() {
  try {
    console.log('Starting Spi_tech WhatsApp connection...');

    const { state, saveCreds } =
      await useMultiFileAuthState('./auth_info');

    const { version } = await fetchLatestBaileysVersion();

    const sock = makeWASocket({
      version,
      auth: state,
      logger,
      browser: ['Spi_tech', 'Chrome', '1.0.0'],
      printQRInTerminal: false,
      markOnlineOnConnect: false
    });

    let pairingCodeRequested = false;

    // Save WhatsApp authentication whenever it changes
    sock.ev.on('creds.update', saveCreds);

    // Handle connection changes and phone-number pairing
    sock.ev.on('connection.update', async (update) => {
      const { connection, lastDisconnect, qr } = update;

      if (
        qr &&
        !sock.authState.creds.registered &&
        !pairingCodeRequested
      ) {
        pairingCodeRequested = true;

        try {
          console.log('Requesting WhatsApp pairing code...');

          const code = await sock.requestPairingCode(phoneNumber);

          console.log('================================');
          console.log('SPI_TECH WHATSAPP PAIRING CODE:');
          console.log(code);
          console.log('================================');
          console.log(
            'Enter this code in WhatsApp > Linked Devices > Link with phone number instead.'
          );
        } catch (error) {
          pairingCodeRequested = false;
          console.error(
            'Could not request pairing code:',
            error.message
          );
        }
      }

      if (connection === 'open') {
        whatsappConnected = true;
        console.log('Spi_tech is successfully connected to WhatsApp!');
      }

      if (connection === 'close') {
        whatsappConnected = false;

        const statusCode =
          lastDisconnect?.error?.output?.statusCode;

        const shouldReconnect =
          statusCode !== DisconnectReason.loggedOut;

        console.log(
          'WhatsApp connection closed. Status:',
          statusCode ?? 'unknown'
        );

        if (shouldReconnect && !reconnecting) {
          reconnecting = true;

          console.log('Restarting WhatsApp connection...');

          setTimeout(async () => {
            reconnecting = false;
            await startWhatsApp();
          }, 5000);
        } else if (!shouldReconnect) {
          console.error(
            'WhatsApp logged out. Please reconnect the account.'
          );
        }
      }
    });

    // Pass incoming messages to Spi_tech's brain
    sock.ev.on('messages.upsert', async ({ messages }) => {
      for (const message of messages) {
        if (!message.message) continue;

        try {
          await handleMessage(sock, message);
        } catch (error) {
          console.error(
            'Message handling error:',
            error.message
          );
        }
      }
    });

  } catch (error) {
    console.error('WhatsApp startup error:', error);

    if (!reconnecting) {
      reconnecting = true;

      setTimeout(async () => {
        reconnecting = false;
        await startWhatsApp();
      }, 10000);
    }
  }
}

startWhatsApp();
