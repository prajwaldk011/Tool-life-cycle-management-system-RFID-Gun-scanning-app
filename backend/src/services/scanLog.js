const { getPool } = require('../config/db');

/**
 * Insert a scan record into tbl_ScanLog.
 * Works for both registered and unregistered tags.
 *
 * @param {string} rfidTag   - raw tag value from scanner
 * @param {object|null} item - matched item row, or null if unregistered
 */
async function insertScanLog(rfidTag, item) {
  const pool = await getPool();
  const isRegistered = item !== null;

  await pool.execute(
    `INSERT INTO tbl_ScanLog (RFID_tag, ControlNo, ItemType, ItemName, Color, Status)
     VALUES (?, ?, ?, ?, ?, ?)`,
    [
      rfidTag,
      isRegistered ? item.tool_code  : null,
      isRegistered ? item.type       : null,
      isRegistered ? item.tool_name  : null,
      isRegistered ? item.colour     : null,
      isRegistered ? 'REGISTERED'    : 'UNREGISTERED',
    ]
  );
}

/**
 * Fetch recent scan history for the server dashboard screen.
 *
 * @param {number} limit - max rows to return (default 100)
 */
async function getScanHistory(limit = 100) {
  const pool = await getPool();

  const [rows] = await pool.execute(
    `SELECT ScanID, RFID_tag, ControlNo, ItemType, ItemName, Color, Status, ScannedAt
     FROM tbl_ScanLog
     ORDER BY ScannedAt DESC
     LIMIT ?`,
    [limit]
  );

  return rows;
}

async function deleteScanLog(scanId) {
  const pool = await getPool();
  const [result] = await pool.execute(
    `DELETE FROM tbl_ScanLog WHERE ScanID = ?`,
    [scanId]
  );
  return result.affectedRows > 0;
}

async function clearAllScanLog() {
  const pool = await getPool();
  await pool.execute(`DELETE FROM tbl_ScanLog`);
}

module.exports = { insertScanLog, getScanHistory, deleteScanLog, clearAllScanLog };
