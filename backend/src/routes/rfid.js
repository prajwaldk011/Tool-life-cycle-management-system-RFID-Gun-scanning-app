const express = require('express');
const router = express.Router();
const { getPool } = require('../config/db');
const { insertScanLog, getScanHistory, deleteScanLog, clearAllScanLog } = require('../services/scanLog');
const { ensureTable: ensureExclusionTable } = require('./exclusion');

// Returns true if the tag is in the rfid_exclusions table (fails open on error)
async function isTagExcluded(normalizedEpc) {
  try {
    await ensureExclusionTable();
    const pool = await getPool();
    const [rows] = await pool.execute(
      'SELECT id FROM rfid_exclusions WHERE rfid_tag = ? LIMIT 1',
      [normalizedEpc]
    );
    return rows.length > 0;
  } catch (err) {
    return false;
  }
}


// ─── Helpers ──────────────────────────────────────────────────────────────────


function normalizeRfid(rfid) {
 return rfid.replace(/\s+/g, '').toUpperCase().trim();
}


function typeNameToTableName(typeName) {
 return typeName.toLowerCase().trim().replace(/[^a-z0-9]+/g, '_').replace(/^_+|_+$/g, '');
}


// ─── Core lookup ──────────────────────────────────────────────────────────────


/**
* Look up one or more RFID tags across ALL per-type tables.
* Discovers tables dynamically from type_details.
*/
async function lookupByRfids(rfidTags) {
 const pool = await getPool();


 const [typeRows] = await pool.execute(
   'SELECT TypeName, Category FROM type_details'
 );


 if (typeRows.length === 0) return [];


 // Only include tables that actually exist in the DB
 const dbName = process.env.DB_NAME;


 const [existingTables] = await pool.execute(
   `SELECT TABLE_NAME FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA = ?`,
   [dbName]
 );
 const existingSet = new Set(existingTables.map((r) => r.TABLE_NAME.toLowerCase()));


 const validRows = typeRows.filter((row) =>
   existingSet.has(typeNameToTableName(row.TypeName))
 );


 if (validRows.length === 0) return [];


 const unionBranches = validRows.map((row) => {
   const tbl       = typeNameToTableName(row.TypeName);
   const nameCol   = row.Category === 'Instrument' ? 'InstrumentName' : 'GaugeName';
   const typeLabel = row.Category === 'Instrument' ? 'Instrument' : 'Gauge';


   return (
     `SELECT ControlNo, '${typeLabel}' AS Type, \`${nameCol}\` AS Name, ` +
     `Color, RFID_tag ` +
     `FROM \`${tbl}\` ` +
     `WHERE UPPER(REPLACE(RFID_tag, ' ', '')) = ?`
   );
 });


 const unionQuery = unionBranches.join('\nUNION ALL\n') + '\nLIMIT 1';


 const results = [];


 for (const rawRfid of rfidTags) {
   const normalized = normalizeRfid(rawRfid);
   const params     = Array(validRows.length).fill(normalized);
   const [rows]     = await pool.execute(unionQuery, params);


   if (rows.length > 0) {
     const row = rows[0];
     results.push({
       epc:       normalizeRfid(row.RFID_tag),
       tool_name: row.Name,
       tool_code: row.ControlNo,
       colour:    row.Color,
       type:      row.Type,
     });
   }
 }


 return results;
}


// ─── 3-Step Interchangeability Lookup ─────────────────────────────────────────


/**
 * Step 1: interchangeability → ControlNo + InstrumentName
 * Step 2: InstrumentName → table name
 * Step 3: table → full master row
 */
async function lookupViaInterchangeability(rfidTags) {
  const pool   = await getPool();
  const dbName = process.env.DB_NAME;
  const results = [];

  for (const rawRfid of rfidTags) {
    const normalized = normalizeRfid(rawRfid);

    // Step 1 — central registry
    const [identityRows] = await pool.execute(
      `SELECT ControlNo, InstrumentName, Department, CycleName, Color, Status, RFID_tag
       FROM interchangeability
       WHERE UPPER(REPLACE(RFID_tag, ' ', '')) = ?
       LIMIT 1`,
      [normalized]
    );

    if (identityRows.length === 0) {
      results.push({ rfid_tag: rawRfid, status: 'NOT_IN_INTERCHANGEABILITY', identity: null, master_data: null });
      continue;
    }

    const identity = identityRows[0];
    console.log(`Interchangeability match for tag ${rawRfid}: ControlNo=${identity.ControlNo}, InstrumentName=${identity.InstrumentName}`);

    // Step 2 — derive table name + fetch category from type_details
    const tableName = typeNameToTableName(identity.InstrumentName);

    const [typeRows] = await pool.execute(
      `SELECT Category FROM type_details WHERE UPPER(TypeName) = UPPER(?) LIMIT 1`,
      [identity.InstrumentName]
    );
    const category = typeRows.length > 0 ? typeRows[0].Category : null;

    // Step 3 — fetch master data for size (only if table exists)
    let masterData = null;
    const [tableCheck] = await pool.execute(
      `SELECT TABLE_NAME FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA = ? AND TABLE_NAME = ? LIMIT 1`,
      [dbName, tableName]
    );

    if (tableCheck.length > 0) {
      const [masterRows] = await pool.execute(
        `SELECT * FROM \`${tableName}\` WHERE ControlNo = ? LIMIT 1`,
        [identity.ControlNo]
      );
      masterData = masterRows.length > 0 ? masterRows[0] : null;
    }

    results.push({
      rfid_tag:    rawRfid,
      status:      'FOUND',
      identity:    {
        controlNo:  identity.ControlNo,
        name:       identity.InstrumentName,
        department: identity.Department,
        cycleName:  identity.CycleName,
        color:      identity.Color,
        status:     identity.Status,
        category,
      },
      master_data: masterData,
    });
  }

  return results;
}


// ─── Flatten interchangeability result to the flat format Android expects ──────

function flattenResult(item) {
  if (item.status !== 'FOUND') return null;
  const id = item.identity;
  const m  = item.master_data || {};
  return {
    epc:        normalizeRfid(item.rfid_tag),
    tool_name:  id.name,                                          // interchangeability.InstrumentName
    tool_code:  id.controlNo,                                     // interchangeability.ControlNo
    department: id.department  || null,                           // interchangeability.Department
    status:     id.status      || null,                           // interchangeability.Status
    category:   id.category    || null,                           // type_details.Category
    size_range: m.SizeandRange ?? m.Size ?? m.SizeRange ?? null,  // master instrument table
    colour:     id.color || m.Color || null,                      // interchangeability → master
    cycle_name: id.cycleName   || null,
    type:       id.name,
    rfid_tag:   normalizeRfid(item.rfid_tag),
  };
}


// ─── Routes ───────────────────────────────────────────────────────────────────


/**
* POST /api/rfid/scan
* Called by RFID reader device. Logs every scan (registered or not).
* Body: { "rfid_tag": "E2806995..." }
*/
router.post('/scan', async (req, res) => {
 const { rfid_tag } = req.body;

 if (!rfid_tag || rfid_tag.trim() === '') {
   return res.status(400).json({ success: false, message: 'rfid_tag is required' });
 }

 try {
   if (await isTagExcluded(normalizeRfid(rfid_tag))) {
     return res.json({ success: true, status: 'EXCLUDED', message: 'Tag is in exclusion list. Scan not recorded.' });
   }

   const lookups = await lookupViaInterchangeability([rfid_tag.trim()]);
   const found   = lookups.length > 0 ? flattenResult(lookups[0]) : null;

   // Log every scan — registered or not
   await insertScanLog(rfid_tag.trim(), found);

   if (!found) {
     return res.json({
       success: true,
       status:  'UNREGISTERED',
       message: 'Tag not registered. Scan recorded.',
       data:    null,
     });
   }

   return res.json({
     success: true,
     status:  'REGISTERED',
     message: 'Tag found and scan recorded.',
     data:    [found],
   });
 } catch (err) {
   console.error('Scan error:', err.message);
   return res.status(500).json({ success: false, message: 'Internal server error: ' + err.message });
 }
});


/**
* GET /api/rfid/scan-history
* Server dashboard — returns recent scan log (registered + unregistered).
* Query: ?limit=50  (default 100)
*/
router.get('/scan-history', async (req, res) => {
 const limit = parseInt(req.query.limit) || 100;
 try {
   const logs = await getScanHistory(limit);
   return res.json({ success: true, count: logs.length, data: logs });
 } catch (err) {
   console.error('Scan history error:', err.message);
   return res.status(500).json({ success: false, message: 'Internal server error' });
 }
});


/**
* DELETE /api/rfid/scan-history/:id
* Remove a single scan log entry by ScanID.
*/
router.delete('/scan-history/:id', async (req, res) => {
  const scanId = parseInt(req.params.id);
  if (isNaN(scanId)) {
    return res.status(400).json({ success: false, message: 'Invalid scan ID' });
  }
  try {
    const deleted = await deleteScanLog(scanId);
    if (!deleted) {
      return res.status(404).json({ success: false, message: 'Scan record not found' });
    }
    return res.json({ success: true, message: 'Scan record deleted' });
  } catch (err) {
    console.error('Delete scan error:', err.message);
    return res.status(500).json({ success: false, message: 'Internal server error' });
  }
});


/**
* DELETE /api/rfid/scan-history
* Clear ALL scan log entries.
*/
router.delete('/scan-history', async (_req, res) => {
  try {
    await clearAllScanLog();
    return res.json({ success: true, message: 'All scan records cleared' });
  } catch (err) {
    console.error('Clear scan history error:', err.message);
    return res.status(500).json({ success: false, message: 'Internal server error' });
  }
});


/**
 * GET /api/rfid/epc/:rfidList
 * Lookup by URL path (comma-separated tags). Does NOT log the scan.
 * Uses 3-step interchangeability lookup:
 *   Step 1 — interchangeability WHERE RFID_tag = tag  → ControlNo, InstrumentName
 *   Step 2 — InstrumentName → table name (e.g. vernier_caliper)
 *   Step 3 — SELECT * FROM <table> WHERE ControlNo = ?
 * Example: GET /api/rfid/epc/E2806995000050144B5570B7,435400
 */
router.get('/epc/:rfidList', async (req, res) => {
  try {
    const rfidTags = req.params.rfidList
      .split(',')
      .map((t) => t.trim())
      .filter(Boolean);

    if (rfidTags.length === 0) {
      return res.status(400).json({ success: false, message: 'Missing RFID tag(s) in path' });
    }

    const results  = await lookupViaInterchangeability(rfidTags);
    const flatData = results.map(flattenResult).filter(Boolean);

    if (flatData.length === 0) {
      return res.status(404).json({
        success: false,
        error:   'No records found for the provided RFID tag(s).',
        data:    [],
      });
    }

    return res.json({ success: true, count: flatData.length, data: flatData });
  } catch (err) {
    console.error('[rfid] /epc error:', err.message);
    return res.status(500).json({ success: false, message: 'Internal server error: ' + err.message });
  }
});


/**
 * GET /api/rfid/resolve?tags=E280...,E280...
 * 3-step lookup via interchangeability using a GET request (comma-separated tags in query).
 * No DB insert — returns full identity + master_data for each scanned tag.
 * Example: GET /api/rfid/resolve?tags=E2806995000050144B5570B7,435400
 */
router.get('/resolve', async (req, res) => {
  const { tags } = req.query;

  if (!tags || tags.trim() === '') {
    return res.status(400).json({ success: false, message: 'tags query param is required (comma-separated)' });
  }

  const rfidTags = tags.split(',').map((t) => t.trim()).filter(Boolean);

  if (rfidTags.length === 0) {
    return res.status(400).json({ success: false, message: 'No valid tags provided' });
  }

  try {
    const results = await lookupViaInterchangeability(rfidTags);
    return res.json({
      success:     true,
      found_count: results.filter((r) => r.status === 'FOUND').length,
      total:       results.length,
      data:        results,
    });
  } catch (err) {
    console.error('Resolve error:', err.message);
    return res.status(500).json({ success: false, message: 'Internal server error: ' + err.message });
  }
});


/**
 * POST /api/rfid/lookup-interchangeability
 * Preview 3-step lookup via interchangeability (no DB insert).
 * Body: { "rfid_tags": ["E280...", "E280..."] }
 */
router.post('/lookup-interchangeability', async (req, res) => {
  const { rfid_tags } = req.body;

  if (!rfid_tags || !Array.isArray(rfid_tags) || rfid_tags.length === 0) {
    return res.status(400).json({ success: false, message: 'rfid_tags array is required' });
  }

  try {
    const results = await lookupViaInterchangeability(rfid_tags);
    return res.json({
      success: true,
      found_count: results.filter((r) => r.status === 'FOUND').length,
      total:       results.length,
      data:        results,
    });
  } catch (err) {
    console.error('Lookup interchangeability error:', err.message);
    return res.status(500).json({ success: false, message: 'Internal server error: ' + err.message });
  }
});


/**
 * POST /api/rfid/submit
 * Submit scanned RFID tags — inserts into `receive` table, updates interchangeability status,
 * and returns full metadata for every scanned tag so the frontend can display results.
 *
 * Body: {
 *   "rfid_tags":   ["E280...", "E280..."],   // required
 *   "received_by": "Admin",                  // optional, default "RFID System"
 *   "remarks":     "Returned after use"      // optional
 * }
 */
router.post('/submit', async (req, res) => {
  const { rfid_tags, received_by = 'RFID System', remarks = '' } = req.body;

  if (!rfid_tags || !Array.isArray(rfid_tags) || rfid_tags.length === 0) {
    return res.status(400).json({ success: false, message: 'rfid_tags array is required' });
  }

  try {
    const pool    = await getPool();
    const lookups = await lookupViaInterchangeability(rfid_tags);

    const now    = new Date();
    const date   = now.toISOString().split('T')[0];
    const time   = now.toTimeString().split(' ')[0];

    const data = [];

    for (const item of lookups) {
      if (item.status !== 'FOUND') {
        data.push({ ...item, insert_status: 'SKIPPED', receive_id: null });
        continue;
      }

      const { identity } = item;

      // Insert into receive table
      const [insertResult] = await pool.execute(
        `INSERT INTO receive (ControlNo, ReceiveDate, Time, CycleName, Department, InstrumentName, Color, Remarks, ReceivedBy, RFID_tag)
         VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
        [
          identity.controlNo,
          date,
          time,
          identity.cycleName    || '',
          identity.department   || '',
          identity.name         || '',
          identity.color        || '',
          remarks,
          received_by,
          item.rfid_tag,
        ]
      );

      // Update interchangeability status → Received
      await pool.execute(
        `UPDATE interchangeability
         SET Status = 'Received', ActionDate = ?, ActionTime = ?, ActionBy = ?, RFID_tag = ?
         WHERE ControlNo = ? AND CycleName = ?`,
        [date, time, received_by, item.rfid_tag, identity.controlNo, identity.cycleName]
      );

      data.push({ ...item, insert_status: 'INSERTED', receive_id: insertResult.insertId });
    }

    const inserted = data.filter((r) => r.insert_status === 'INSERTED').length;

    return res.json({
      success:         true,
      message:         `${inserted} item(s) submitted successfully`,
      submitted_count: inserted,
      skipped_count:   data.length - inserted,
      data,
    });
  } catch (err) {
    console.error('Submit error:', err.message);
    return res.status(500).json({ success: false, message: 'Internal server error: ' + err.message });
  }
});


/**
 * GET /api/rfid/tool-search?controlNo=F1-0001
 *
 * 1. Extract prefix from controlNo (e.g. "F1" from "F1-0001")
 * 2. Lookup type_details WHERE BasePrefix = prefix  → TypeName
 * 3. Convert TypeName → table name (e.g. "Vernier Caliper" → "vernier_caliper")
 * 4. Query that table for the ControlNo  → tool master data
 * 5. Query interchangeability for RFID tag linkage
 *
 * Response statuses:
 *   PREFIX_NOT_FOUND   — prefix not registered in type_details
 *   NOT_FOUND          — ControlNo not in master table
 *   RFID_NOT_LINKED    — tool exists but no RFID tag assigned
 *   FOUND              — tool found with linked RFID tag
 */
router.get('/tool-search', async (req, res) => {
  const controlNo = (req.query.controlNo || '').trim();
  if (!controlNo) {
    return res.status(400).json({ success: false, message: 'controlNo query param is required' });
  }

  try {
    const pool   = await getPool();
    const dbName = process.env.DB_NAME;

    console.log(`Looking up control number "${controlNo}"`);

    // Step 1: check interchangeability first — authoritative source for linked tools
    const [interRows] = await pool.execute(
      `SELECT ControlNo, InstrumentName, Department, CycleName, Color, Status, RFID_tag
       FROM interchangeability WHERE ControlNo = ? LIMIT 1`,
      [controlNo]
    );
    const inter = interRows.length > 0 ? interRows[0] : null;

    if (inter) {
      // Found in interchangeability — enrich with master table data (size_range) via prefix
      const prefixRaw = controlNo.split('-')[0].trim().toUpperCase();
      const prefix    = prefixRaw.match(/[A-Z]+/)?.[0] || '';

      let master   = null;
      let typeName = null;
      let category = null;

      const [typeRows] = await pool.execute(
        `SELECT TypeName, Category FROM type_details WHERE UPPER(BasePrefix) = ? LIMIT 1`,
        [prefix]
      );
      if (typeRows.length > 0) {
        typeName = typeRows[0].TypeName;
        category = typeRows[0].Category;
        const tbl = typeNameToTableName(typeName);
        const [tblCheck] = await pool.execute(
          `SELECT TABLE_NAME FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA = ? AND TABLE_NAME = ? LIMIT 1`,
          [dbName, tbl]
        );
        if (tblCheck.length > 0) {
          const [masterRows] = await pool.execute(
            `SELECT * FROM \`${tbl}\` WHERE ControlNo = ? LIMIT 1`,
            [controlNo]
          );
          if (masterRows.length > 0) master = masterRows[0];
        }
      }

      const [calRows] = await pool.execute(
        `SELECT is_calibrated FROM regular_calibration WHERE control_no = ? LIMIT 1`,
        [controlNo]
      );
      const calInfo   = calRows.length > 0 ? calRows[0] : null;
      const sizeRange = master?.SizeandRange ?? master?.Size ?? master?.SizeRange ?? master?.Range ?? null;
      const rfidTag   = inter.RFID_tag || master?.RFID_tag || null;

      const tool = {
        control_no:    inter.ControlNo || controlNo,
        tool_name:     inter.InstrumentName || master?.InstrumentName || master?.GaugeName || typeName || null,
        type_name:     typeName,
        category:      category,
        colour:        inter.Color     || master?.Color || null,
        department:    inter.Department || null,
        cycle_name:    inter.CycleName  || null,
        size_range:    sizeRange,
        link_status:   inter.Status     || null,
        is_calibrated: calInfo?.is_calibrated || 'NO',
        rfid_tag:      rfidTag ? normalizeRfid(rfidTag) : null,
      };

      if (!rfidTag || rfidTag.trim() === '') {
        return res.json({ success: true, status: 'RFID_NOT_LINKED',
          message: `Tool found but RFID tag not linked to "${controlNo}".`, tool });
      }
      return res.json({ success: true, status: 'FOUND',
        message: `Tool found with RFID tag.`, tool });
    }

    // Not in interchangeability — search every master table derived from type_details
    const [allTypes] = await pool.execute(`SELECT TypeName, Category FROM type_details`);

    for (const typeRow of allTypes) {
      const tableName = typeNameToTableName(typeRow.TypeName);

      const [tblCheck] = await pool.execute(
        `SELECT TABLE_NAME FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA = ? AND TABLE_NAME = ? LIMIT 1`,
        [dbName, tableName]
      );
      if (tblCheck.length === 0) continue;

      const [masterRows] = await pool.execute(
        `SELECT * FROM \`${tableName}\` WHERE ControlNo = ? LIMIT 1`,
        [controlNo]
      );
      if (masterRows.length === 0) continue;

      const master = masterRows[0];

      const [calRows] = await pool.execute(
        `SELECT is_calibrated FROM regular_calibration WHERE control_no = ? LIMIT 1`,
        [controlNo]
      );
      const calInfo   = calRows.length > 0 ? calRows[0] : null;
      const sizeRange = master.SizeandRange ?? master.Size ?? master.SizeRange ?? master.Range ?? null;
      const rfidTag   = master.RFID_tag || null;

      const tool = {
        control_no:    controlNo,
        tool_name:     master.InstrumentName || master.GaugeName || typeRow.TypeName,
        type_name:     typeRow.TypeName,
        category:      typeRow.Category,
        colour:        master.Color || null,
        department:    null,
        cycle_name:    null,
        size_range:    sizeRange,
        link_status:   null,
        is_calibrated: calInfo?.is_calibrated || 'NO',
        rfid_tag:      rfidTag ? normalizeRfid(rfidTag) : null,
      };

      if (!rfidTag || rfidTag.trim() === '') {
        return res.json({ success: true, status: 'RFID_NOT_LINKED',
          message: `Tool found in ${typeRow.TypeName} but RFID not linked.`, tool });
      }
      return res.json({ success: true, status: 'FOUND',
        message: `Tool found in ${typeRow.TypeName}.`, tool });
    }

    return res.json({ success: true, status: 'NOT_FOUND',
      message: `Control number "${controlNo}" not found in any table.`, tool: null });

  } catch (err) {
    console.error('[rfid] /tool-search error:', err.message);
    return res.status(500).json({ success: false, message: 'Internal server error: ' + err.message });
  }
});


/**
 * GET /api/rfid/departments
 * Fetch all department names from departmentmaster table.
 */
router.get('/departments', async (_req, res) => {
  try {
    const pool = await getPool();
    const [rows] = await pool.execute('SELECT DepartmentName FROM departmentmaster ORDER BY DepartmentName ASC');
    const departments = rows.map((r) => r.DepartmentName);
    return res.json({ success: true, count: departments.length, data: departments });
  } catch (err) {
    console.error('Fetch departments error:', err.message);
    return res.status(500).json({ success: false, message: 'Internal server error: ' + err.message });
  }
});


/**
 * GET /api/rfid/type-categories
 * All type names from type_details grouped by Category (Instrument / Gauge).
 */
router.get('/type-categories', async (_req, res) => {
  try {
    const pool = await getPool();
    const [rows] = await pool.execute(
      'SELECT TypeName, Category FROM type_details ORDER BY TypeName ASC'
    );
    const instruments = rows.filter(r => r.Category === 'Instrument').map(r => r.TypeName);
    const gauges      = rows.filter(r => r.Category === 'Gauge').map(r => r.TypeName);
    return res.json({ success: true, data: { instruments, gauges } });
  } catch (err) {
    console.error('Type categories error:', err.message);
    return res.status(500).json({ success: false, message: 'Internal server error' });
  }
});


/**
 * GET /api/rfid/type-names
 * All type names from type_details — used for master search autocomplete.
 */
router.get('/type-names', async (_req, res) => {
  try {
    const pool = await getPool();
    const [rows] = await pool.execute('SELECT TypeName FROM type_details ORDER BY TypeName ASC');
    return res.json({ success: true, count: rows.length, data: rows.map(r => r.TypeName) });
  } catch (err) {
    console.error('Type names error:', err.message);
    return res.status(500).json({ success: false, message: 'Internal server error' });
  }
});


/**
 * GET /api/rfid/dept-tools?dept=Finance
 * All tools (with RFID tags) for a department from interchangeability.
 * dept=ALL returns every department.
 */
router.get('/dept-tools', async (req, res) => {
  const dept = (req.query.dept || 'ALL').trim();
  try {
    const pool = await getPool();
    let query =
      'SELECT ControlNo, InstrumentName, Department, CycleName, Color, Status, RFID_tag ' +
      'FROM interchangeability';
    const params = [];
    if (dept.toUpperCase() !== 'ALL') {
      query += ' WHERE UPPER(Department) = UPPER(?)';
      params.push(dept);
    }
    query += ' ORDER BY Department, InstrumentName LIMIT 500';
    const [rows] = await pool.execute(query, params);
    return res.json({ success: true, count: rows.length, data: rows });
  } catch (err) {
    console.error('Dept tools error:', err.message);
    return res.status(500).json({ success: false, message: 'Internal server error: ' + err.message });
  }
});


/**
 * GET /api/rfid/master-search?type=Vernier%20Caliper
 * Returns all tools from the master table for the given type name,
 * enriched with department / RFID info from interchangeability.
 */
router.get('/master-search', async (req, res) => {
  const typeName = (req.query.type || '').trim();
  if (!typeName) {
    return res.status(400).json({ success: false, message: 'type param is required' });
  }
  try {
    const pool     = await getPool();
    const dbName   = process.env.DB_NAME;
    const tableName = typeNameToTableName(typeName);

    const [tableCheck] = await pool.execute(
      'SELECT TABLE_NAME FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA = ? AND TABLE_NAME = ? LIMIT 1',
      [dbName, tableName]
    );
    if (tableCheck.length === 0) {
      return res.json({ success: true, count: 0, data: [], message: `No master table for "${typeName}"` });
    }

    const [rows] = await pool.execute(`SELECT * FROM \`${tableName}\` ORDER BY ControlNo LIMIT 200`);
    if (rows.length === 0) {
      return res.json({ success: true, count: 0, data: [] });
    }

    // Enrich with interchangeability data
    const controlNos   = rows.map(r => r.ControlNo).filter(Boolean);
    const interMap     = {};
    if (controlNos.length > 0) {
      const placeholders = controlNos.map(() => '?').join(',');
      const [interRows]  = await pool.execute(
        `SELECT ControlNo, Department, CycleName, Status, RFID_tag, Color FROM interchangeability WHERE ControlNo IN (${placeholders})`,
        controlNos
      );
      interRows.forEach(r => { interMap[r.ControlNo] = r; });
    }

    const data = rows.map(row => {
      const inter     = interMap[row.ControlNo] || {};
      const nameKey   = Object.keys(row).find(k => ['instrumentname', 'gaugename', 'name'].includes(k.toLowerCase()));
      const sizeRange = row.SizeandRange ?? row.Size ?? row.SizeRange ?? row.Range ?? null;
      return {
        control_no: row.ControlNo,
        tool_name:  nameKey ? row[nameKey] : typeName,
        type_name:  typeName,
        size_range: sizeRange,
        colour:     row.Color || inter.Color || null,
        department: inter.Department || null,
        cycle_name: inter.CycleName  || null,
        status:     inter.Status     || null,
        rfid_tag:   inter.RFID_tag   ? normalizeRfid(inter.RFID_tag) : null,
      };
    });

    return res.json({ success: true, count: data.length, data });
  } catch (err) {
    console.error('Master search error:', err.message);
    return res.status(500).json({ success: false, message: 'Internal server error: ' + err.message });
  }
});


/**
 * POST /api/rfid/audit-check
 * Audit scan: look up RFID in interchangeability → get ControlNo → check regular_calibration.
 * Body: { "rfid_tag": "E2806..." }
 */
router.post('/audit-check', async (req, res) => {
  const { rfid_tag } = req.body;
  if (!rfid_tag || rfid_tag.trim() === '') {
    return res.status(400).json({ success: false, message: 'rfid_tag is required' });
  }

  try {
    const pool       = await getPool();
    const normalized = normalizeRfid(rfid_tag);

    const [interRows] = await pool.execute(
      `SELECT ControlNo, InstrumentName, Department, CycleName, Color, Status
       FROM interchangeability
       WHERE UPPER(REPLACE(RFID_tag, ' ', '')) = ?
       LIMIT 1`,
      [normalized]
    );

    if (interRows.length === 0) {
      return res.json({
        success:            true,
        status:             'NOT_REGISTERED',
        epc:                normalized,
        control_no:         null,
        instrument_name:    null,
        department:         null,
        cycle_name:         null,
        link_status:        null,
        is_calibrated:      'NO',
        calibration_status: null,
        calibrated_date:    null,
        due_date:           null,
      });
    }

    const identity = interRows[0];

    const [calRows] = await pool.execute(
      `SELECT is_calibrated, calibration_status, due_date, calibrated_date
       FROM regular_calibration
       WHERE control_no = ?
       LIMIT 1`,
      [identity.ControlNo]
    );
    const cal = calRows.length > 0 ? calRows[0] : null;

    return res.json({
      success:            true,
      status:             'FOUND',
      epc:                normalized,
      control_no:         identity.ControlNo,
      instrument_name:    identity.InstrumentName,
      department:         identity.Department,
      cycle_name:         identity.CycleName,
      link_status:        identity.Status,
      is_calibrated:      cal?.is_calibrated      || 'NO',
      calibration_status: cal?.calibration_status || null,
      calibrated_date:    cal?.calibrated_date    || null,
      due_date:           cal?.due_date           || null,
    });
  } catch (err) {
    console.error('[rfid] /audit-check error:', err.message);
    return res.status(500).json({ success: false, message: 'Internal server error: ' + err.message });
  }
});


module.exports = router;




