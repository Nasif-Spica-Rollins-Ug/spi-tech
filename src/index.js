import 'dotenv/config';
import express from 'express';
import pino from 'pino';
import qrcode from 'qrcode-terminal';
import makeWASocket, {
  DisconnectReason,
  useMultiFileAuthState,
  fetchLatestBaileysVersion
} from '@whiskeysockets/baileys';
import { handleMessage } from './message-handler.js';

const app = express();
app.get('/health', (_req, res) => res.status(200).send('ok'));
const port = Number(process.env.PORT || 3000);
app.listen(port, () => console.log(`Health server listening on ${port}`));

const logger = pino({ level: 'info' });
let sock;

async function connectWhatsApp() {
  const { state, saveCreds } = await useMultiFileAuthState('./auth_info');
  const { version } = await fetchLatestBaileysVersion();

  sock = makeWASocket({
    version,
    auth: state,
    logger,
    printQRInTerminal: false,
    browser: ['Kito Group AI', 'Chrome', '1.0.0'],
    markOnlineOnConnect: false,
    syncFullHistory: false
  });

  sock.ev.on('creds.update', saveCreds);

  sock.ev.on('connection.update', async (update) => {
    const { connection, lastDisconnect, qr } = update;

    if (qr) {
      console.log('Scan this QR with WhatsApp > Linked devices:');
      qrcode.generate(qr, { small: true });
    }

    if (connection === 'open') {
      console.log('WhatsApp connected.');
    }

    if (connection === 'close') {
      const code = lastDisconnect?.error?.output?.statusCode;
      const loggedOut = code === DisconnectReason.loggedOut;
      console.log('WhatsApp connection closed. Logged out:', loggedOut);
      if (!loggedOut) setTimeout(connectWhatsApp, 4000);
      else console.error('Session logged out. Remove auth_info and pair again.');
    }
  });

  sock.ev.on('messages.upsert', async ({ messages, type }) => {
    if (type !== 'notify') return;
    for (const message of messages) {
      try {
        await handleMessage(sock, message);
      } catch (error) {
        logger.error({ err: error }, 'Message handler failed');
      }
    }
  });
}

connectWhatsApp().catch((error) => {
  logger.error({ err: error }, 'Could not start WhatsApp connection');
  process.exit(1);
});
