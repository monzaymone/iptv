import express from 'express';
import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { initializeApp } from 'firebase-admin/app';
import { getAuth } from 'firebase-admin/auth';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const cfgPath = path.join(__dirname, 'firebase-applet-config.json');
const cfg = JSON.parse(fs.readFileSync(cfgPath, 'utf8'));

initializeApp({ projectId: cfg.projectId });
const adminAuth = getAuth();

const app = express();
app.use(express.json({ limit: '64kb' }));

const CODE_ALPHABET = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
const TTL_MS = 10 * 60 * 1000;
const MAX_PENDING = 500;

/** @type {Map<string, { secretHash: Buffer, expiresAt: number, payload: object | null }>} */
const pendingPairs = new Map();

function sha256(str) {
  return crypto.createHash('sha256').update(str, 'utf8').digest();
}

function normalizeCode(raw) {
  if (typeof raw !== 'string') return '';
  return raw.toUpperCase().replace(/[^A-Z0-9]/g, '');
}

function generateCode() {
  const bytes = crypto.randomBytes(6);
  let out = '';
  for (let i = 0; i < 6; i++) {
    out += CODE_ALPHABET[bytes[i] % CODE_ALPHABET.length];
  }
  return out;
}

function cleanupExpired() {
  const now = Date.now();
  for (const [k, v] of pendingPairs.entries()) {
    if (v.expiresAt <= now) pendingPairs.delete(k);
  }
}

app.get('/healthz', (_req, res) => {
  res.json({ ok: true });
});

app.post('/api/pair/start', (_req, res) => {
  cleanupExpired();
  if (pendingPairs.size >= MAX_PENDING) {
    // Evict oldest entry.
    const oldestKey = pendingPairs.keys().next().value;
    if (oldestKey) pendingPairs.delete(oldestKey);
  }
  let code = generateCode();
  while (pendingPairs.has(code)) {
    code = generateCode();
  }
  const deviceSecret = crypto.randomBytes(32).toString('hex');
  pendingPairs.set(code, {
    secretHash: sha256(deviceSecret),
    expiresAt: Date.now() + TTL_MS,
    payload: null,
  });
  res.json({ code, deviceSecret, expiresInSec: Math.floor(TTL_MS / 1000) });
});

app.post('/api/pair/complete', async (req, res) => {
  cleanupExpired();
  const authHeader = req.headers.authorization || '';
  const match = authHeader.match(/^Bearer\s+(.+)$/i);
  if (!match) {
    return res.status(401).json({ error: 'Missing Authorization Bearer token' });
  }
  const idToken = match[1].trim();
  const code = normalizeCode(req.body?.code);
  const refreshToken = typeof req.body?.refreshToken === 'string' ? req.body.refreshToken.trim() : '';

  if (code.length !== 6) {
    return res.status(400).json({ error: 'Enter the 6-character code shown on your TV.' });
  }
  if (!refreshToken || refreshToken.length > 2048) {
    return res.status(400).json({ error: 'Invalid session refresh token.' });
  }

  const entry = pendingPairs.get(code);
  if (!entry || entry.expiresAt <= Date.now()) {
    pendingPairs.delete(code);
    return res.status(404).json({ error: 'Pairing code expired or not found. Generate a new code on your TV.' });
  }

  try {
    const decoded = await adminAuth.verifyIdToken(idToken);
    entry.payload = {
      uid: decoded.uid,
      email: decoded.email || '',
      displayName: decoded.name || '',
      idToken,
      refreshToken,
    };
    return res.json({ ok: true, email: decoded.email || '' });
  } catch (err) {
    console.error('verifyIdToken failed:', err?.message || err);
    return res.status(401).json({ error: 'Could not verify Google sign-in token. Please sign in again.' });
  }
});

app.post('/api/pair/poll', (req, res) => {
  cleanupExpired();
  const code = normalizeCode(req.body?.code);
  const deviceSecret = typeof req.body?.deviceSecret === 'string' ? req.body.deviceSecret : '';
  if (code.length !== 6 || !deviceSecret) {
    return res.json({ status: 'expired' });
  }
  const entry = pendingPairs.get(code);
  if (!entry || entry.expiresAt <= Date.now()) {
    pendingPairs.delete(code);
    return res.json({ status: 'expired' });
  }
  const providedHash = sha256(deviceSecret);
  if (providedHash.length !== entry.secretHash.length || !crypto.timingSafeEqual(providedHash, entry.secretHash)) {
    return res.status(403).json({ status: 'invalid' });
  }
  if (!entry.payload) {
    return res.json({ status: 'pending' });
  }
  const result = entry.payload;
  pendingPairs.delete(code);
  return res.json({ status: 'approved', ...result });
});

app.use(express.static(path.join(__dirname, 'public')));

app.get('*', (_req, res) => {
  res.sendFile(path.join(__dirname, 'public', 'index.html'));
});

const port = Number(process.env.PORT || 8080);
app.listen(port, '0.0.0.0', () => {
  console.log(`StreamBox companion listening on port ${port}`);
});
