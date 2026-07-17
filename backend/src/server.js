const path = require('path');
const os = require('os');
const fs = require('fs');
const readline = require('readline');

const envPath = process.pkg
  ? path.join(path.dirname(process.execPath), '.env')
  : path.resolve(__dirname, '../.env');
require('dotenv').config({ path: envPath });

const express = require('express');
const rfidRoutes = require('./routes/rfid');
const scanSessionRoutes = require('./routes/scanSession');
const { router: exclusionRoutes } = require('./routes/exclusion');

const app = express();

app.use(express.json());

// Routes — exclusion must be mounted before the broad /api/rfid catch-all
app.use('/api/rfid/exclusions', exclusionRoutes);
app.use('/api/rfid', rfidRoutes);
app.use('/api', scanSessionRoutes);

// Health check
app.get('/health', (req, res) => {
  res.json({ status: 'ok', timestamp: new Date().toISOString() });
});

// 404 fallback
app.use((req, res) => {
  res.status(404).json({ success: false, message: 'Route not found' });
});

function getLocalIP() {
  const interfaces = os.networkInterfaces();
  for (const ifaces of Object.values(interfaces)) {
    for (const iface of ifaces) {
      if (iface.family === 'IPv4' && !iface.internal) return iface.address;
    }
  }
  return process.env.SERVER_HOST || '0.0.0.0';
}

function updateEnvFile(filePath, updates) {
  let content = '';
  try { content = fs.readFileSync(filePath, 'utf8'); } catch (_) {}
  for (const [key, value] of Object.entries(updates)) {
    const re = new RegExp(`^${key}=.*$`, 'm');
    content = re.test(content)
      ? content.replace(re, `${key}=${value}`)
      : content + `\n${key}=${value}`;
  }
  fs.writeFileSync(filePath, content, 'utf8');
}

function ask(rl, question) {
  return new Promise(resolve => rl.question(question, resolve));
}

async function interactiveStartup() {
  const rl = readline.createInterface({ input: process.stdin, output: process.stdout });

  const defPort = process.env.PORT || '3000';
  const autoIP = getLocalIP();
  const defHost = process.env.SERVER_HOST || autoIP || '10.35.45.68';
  const defDbHost = process.env.DB_HOST || 'localhost';
  const defDbPort = process.env.DB_PORT || '3306';
  const defDbName = process.env.DB_NAME || 'hondadb_02';
  const defDbUser = process.env.DB_USER || 'rfid_user';
  const defDbPass = process.env.DB_PASSWORD || 'password123';
  const defDbEncrypt = process.env.DB_ENCRYPT || 'false';
  const defDbTrust = process.env.DB_TRUST_SERVER_CERTIFICATE || 'true';

  console.log('\n=== RFID Server Startup ===\n');

  const inHost = await ask(rl, `SERVER_HOST [${defHost}]: `);
  const newHost = inHost.trim() || defHost;

  const inPort = await ask(rl, `PORT [${defPort}]: `);
  const newPort = inPort.trim() || defPort;

  const inDbHost = await ask(rl, `DB_HOST [${defDbHost}]: `);
  const newDbHost = inDbHost.trim() || defDbHost;

  const inDbPort = await ask(rl, `DB_PORT [${defDbPort}]: `);
  const newDbPort = inDbPort.trim() || defDbPort;

  const inDbName = await ask(rl, `DB_NAME [${defDbName}]: `);
  const newDbName = inDbName.trim() || defDbName;

  const inDbUser = await ask(rl, `DB_USER [${defDbUser}]: `);
  const newDbUser = inDbUser.trim() || defDbUser;

  const inDbPass = await ask(rl, `DB_PASSWORD [${defDbPass}]: `);
  const newDbPass = inDbPass.trim() || defDbPass;

  const inDbEncrypt = await ask(rl, `DB_ENCRYPT [${defDbEncrypt}]: `);
  const newDbEncrypt = inDbEncrypt.trim() || defDbEncrypt;

  const inDbTrust = await ask(rl, `DB_TRUST_SERVER_CERTIFICATE [${defDbTrust}]: `);
  const newDbTrust = inDbTrust.trim() || defDbTrust;

  const saveInput = await ask(rl, `Save to .env? (y/n) [y]: `);
  rl.close();

  const envUpdates = {
    PORT: newPort,
    SERVER_HOST: newHost,
    DB_HOST: newDbHost,
    DB_PORT: newDbPort,
    DB_NAME: newDbName,
    DB_USER: newDbUser,
    DB_PASSWORD: newDbPass,
    DB_ENCRYPT: newDbEncrypt,
    DB_TRUST_SERVER_CERTIFICATE: newDbTrust
  };

  if (saveInput.trim().toLowerCase() !== 'n') {
    updateEnvFile(envPath, envUpdates);
    console.log('Saved.\n');
  } else {
    console.log('');
  }

  Object.assign(process.env, envUpdates);
}

interactiveStartup().then(() => {
  const HOST = process.env.SERVER_HOST || '0.0.0.0';
  const PORT  = parseInt(process.env.PORT) || 3000;
  app.listen(PORT, HOST, () => {
    console.log(`RFID Backend running on http://${HOST}:${PORT}`);
    console.log(`DB: ${process.env.DB_HOST}:${process.env.DB_PORT} / ${process.env.DB_NAME}`);
  });
});
