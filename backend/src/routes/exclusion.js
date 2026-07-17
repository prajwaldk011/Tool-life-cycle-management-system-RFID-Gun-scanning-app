const express = require('express');
const router = express.Router();
const { getPool } = require('../config/db');

async function ensureTable() {
  const pool = await getPool();
  await pool.execute(`
    CREATE TABLE IF NOT EXISTS rfid_exclusions (
      id INT AUTO_INCREMENT PRIMARY KEY,
      rfid_tag VARCHAR(100) NOT NULL UNIQUE,
      added_at DATETIME DEFAULT CURRENT_TIMESTAMP
    )
  `);
}

// GET /api/rfid/exclusions — list all excluded tags
router.get('/', async (req, res) => {
  try {
    await ensureTable();
    const pool = await getPool();
    const [rows] = await pool.execute(
      'SELECT rfid_tag, added_at FROM rfid_exclusions ORDER BY added_at DESC'
    );
    return res.json({ success: true, count: rows.length, data: rows });
  } catch (err) {
    console.error('Get exclusions error:', err.message);
    return res.status(500).json({ success: false, message: 'Internal server error' });
  }
});

// POST /api/rfid/exclusions — replace exclusion list with the full merged list sent by client
// Client always sends existing + new merged together, so DELETE + INSERT is safe here.
// Body: { "rfid_tags": ["EPC1", "EPC2", ...] }
router.post('/', async (req, res) => {
  const { rfid_tags } = req.body;
  if (!Array.isArray(rfid_tags)) {
    return res.status(400).json({ success: false, message: 'rfid_tags must be an array' });
  }
  try {
    await ensureTable();
    const pool = await getPool();
    const normalized = rfid_tags.map(t => t.replace(/\s+/g, '').toUpperCase().trim());

    // Atomic replace: client sends the complete merged list
    await pool.execute('DELETE FROM rfid_exclusions');
    if (normalized.length > 0) {
      const placeholders = normalized.map(() => '(?)').join(', ');
      await pool.execute(
        `INSERT INTO rfid_exclusions (rfid_tag) VALUES ${placeholders}`,
        normalized
      );
    }
    return res.json({
      success: true,
      message: `Exclusion list saved. ${normalized.length} tag(s) excluded.`,
      count: normalized.length,
    });
  } catch (err) {
    console.error('Save exclusions error:', err.message);
    return res.status(500).json({ success: false, message: 'Internal server error' });
  }
});

// DELETE /api/rfid/exclusions/:epc — remove one tag from exclusion list
router.delete('/:epc', async (req, res) => {
  const epc = req.params.epc.replace(/\s+/g, '').toUpperCase().trim();
  try {
    await ensureTable();
    const pool = await getPool();
    const [result] = await pool.execute(
      'DELETE FROM rfid_exclusions WHERE rfid_tag = ?',
      [epc]
    );
    if (result.affectedRows === 0) {
      return res.status(404).json({ success: false, message: 'Tag not in exclusion list' });
    }
    return res.json({ success: true, message: 'Tag removed from exclusion list' });
  } catch (err) {
    console.error('Delete exclusion error:', err.message);
    return res.status(500).json({ success: false, message: 'Internal server error' });
  }
});

module.exports = { router, ensureTable };
