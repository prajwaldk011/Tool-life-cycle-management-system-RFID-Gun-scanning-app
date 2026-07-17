const { getPool } = require('./src/config/db');

async function test() {
  const pool = await getPool();
  const rawRfid = 'E2806995000050144B554A07';
  const normalized = rawRfid.replace(/\s+/g, '').toUpperCase().trim();
  
  const [identityRows] = await pool.execute(
      `SELECT ControlNo, InstrumentName, Department, CycleName, Color, Status, RFID_tag
       FROM interchangeability
       WHERE UPPER(REPLACE(RFID_tag, ' ', '')) = ?
       LIMIT 1`,
      [normalized]
    );
    
  console.log('Result:', identityRows);
  process.exit();
}

test();
