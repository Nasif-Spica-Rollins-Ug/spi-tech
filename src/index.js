
import 'dotenv/config';
import express from 'express';
import pino from 'pino';
import * as baileys from '@whiskeysockets/baileys';
import { handleMessage } from './message-handler.js';

const makeWASocket =
  typeof baileys.default === 'function'
    ? baileys.default
    : typeof baileys.default?.default === 'function'
      ? baileys.default.default
      : baileys.makeWASocket;

const {
  DisconnectReason,
  useMultiFileAuthState,
  fetchLatestBaileysVersion
} = baileys;

if (typeof makeWASocket !== 'function') {
  throw new Error('Baileys makeWASocket function was not found.');
}

if (!useMultiFileAuthState || !fetchLatestBaileysVersion) {
  throw new Error('Required Baileys functions are missing.');
}

const app = express();
const PORT = process.env.PORT || 3000;

const phoneNumber = (process.env.WHATSAPP_PHONE_NUMBER || '')
  .replace(/\D/g, '');

if (!phoneNumber) {
  throw new Error('WHATSAPP_PHONE_NUMBER is missing in Render environment variables.');
}

const logger = pino({ level: 'info' });

let sock;
let isConnected = false;
let reconnectTimer;
let pairingCodeRequested = false;

app.get('/', (req, res) => {
  res.send('Spi_tech server is running.');
});

app.get('/health', (req, res) => {
  res.json({
    service: 'Spi_tech',
    server: 'running',
    whatsapp: isConnected ? 'connected' : 'not connected'
  });
});

app.listen(PORT, () => {
  console.log(`Spi_tech server listening on port ${PORT}`);
});

async function startWhatsApp() {
  try {
    console.log('Starting Spi_tech WhatsApp connection...');

    const { state, saveCreds } =
      await useMultiFileAuthState('./auth_info');

    const { version } = await fetchLatestBaileysVersion();

    sock = makeWASocket({
      version,
      logger,
      auth: state,
      browser: ['Ubuntu', 'Chrome', '20.0.04'],
      printQRInTerminal: false,
      markOnlineOnConnect: false,
      syncFullHistory: false
    });

    sock.ev.on('creds.update', saveCreds);

    sock.ev.on('connection.update', async (update) => {
      const { connection, lastDisconnect, qr } = update;

      if (
        qr &&
        !state.creds.registered &&
        !pairingCodeRequested
      ) {
        pairingCodeRequested = true;

        try {
          console.log('Requesting a fresh WhatsApp pairing code...');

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
          console.error('Could not request pairing code:', error.message);
        }
      }

      if (connection === 'open') {
        isConnected = true;
        console.log('Spi_tech WhatsApp connection: OPEN');
      }

      if (connection === 'close') {
        isConnected = false;

        const statusCode =
          lastDisconnect?.error?.output?.statusCode;

        console.log(
          'WhatsApp connection closed. Status:',
          statusCode || 'unknown'
        );

        if (statusCode === DisconnectReason.loggedOut) {
          console.log(
            'WhatsApp logged out. A new pairing is required.'
          );
          return;
        }

        console.log('Reconnecting Spi_tech in 5 seconds...');

        clearTimeout(reconnectTimer);

        reconnectTimer = setTimeout(() => {
          pairingCodeRequested = false;
          startWhatsApp();
        }, 5000);
      }
    });

    sock.ev.on('messages.upsert', async ({ messages, type }) => {
      if (type !== 'notify') return;

      for (const message of messages) {
        try {
          await handleMessage(sock, message);
        } catch (error) {
          console.error('Message handling error:', error);
        }
      }
    });

  } catch (error) {
    console.error('WhatsApp startup error:', error);

    clearTimeout(reconnectTimer);

    reconnectTimer = setTimeout(() => {
      pairingCodeRequested = false;
      startWhatsApp();
    }, 10000);
  }
}

startWhatsApp();
        
