const express = require('express');
const router = express.Router();
const { insertScanLog } = require('../services/scanLog');

// ─── In-memory session state ───────────────────────────────────────────────

let activeSession = null;
const sseClients = new Set();

function broadcastToClients(eventType, data) {
    const payload = `event: ${eventType}\ndata: ${JSON.stringify(data)}\n\n`;
    for (const res of sseClients) {
        try {
            res.write(payload);
        } catch (_) {
            sseClients.delete(res);
        }
    }
}

// ─── POST /session/start ───────────────────────────────────────────────────

router.post('/session/start', (req, res) => {
    const { session_name } = req.body;

    console.log('Starting new scan session:', session_name || 'RFID Scan Session');

    // End any existing active session before starting new one
    if (activeSession) {
        activeSession.status = 'ended';
        activeSession.ended_at = new Date().toISOString();
    }

    activeSession = {
        session_id: Date.now().toString(),
        session_name: session_name || 'RFID Scan Session',
        started_at: new Date().toISOString(),
        status: 'active',
        tags: []
    };

    broadcastToClients('session_started', {
        session_id: activeSession.session_id,
        session_name: activeSession.session_name,
        started_at: activeSession.started_at
    });

    res.json({ success: true, session: activeSession });
});

// ─── POST /session/tags ────────────────────────────────────────────────────

router.post('/session/tags', async (req, res) => {
    const { rfid_tag } = req.body;

    if (!rfid_tag) {
        return res.status(400).json({ success: false, message: 'rfid_tag is required' });
    }

    if (!activeSession || activeSession.status !== 'active') {
        return res.status(400).json({ success: false, message: 'No active scan session' });
    }

    const normalized = rfid_tag.replace(/\s+/g, '').toUpperCase().trim();

    // Deduplicate within the session
    if (activeSession.tags.some(t => t.rfid_tag === normalized)) {
        return res.json({ success: true, duplicate: true, message: 'Tag already in session' });
    }

    const tagEntry = {
        rfid_tag: normalized,
        scanned_at: new Date().toISOString()
    };

    activeSession.tags.push(tagEntry);

    // Persist to scan log (best effort)
    try {
        await insertScanLog(normalized, null);
    } catch (e) {
        console.error('scanSession: failed to log tag:', e.message);
    }

    broadcastToClients('tag_added', {
        session_id: activeSession.session_id,
        tag: tagEntry,
        total_count: activeSession.tags.length
    });

    res.json({
        success: true,
        duplicate: false,
        tag: tagEntry,
        total_count: activeSession.tags.length
    });
});

// ─── GET /session/active ───────────────────────────────────────────────────

router.get('/session/active', (req, res) => {
    res.json({ success: true, session: activeSession });
});

// ─── GET /session/stream — SSE endpoint ───────────────────────────────────
// Desktop/web connects here to receive real-time tag events

router.get('/session/stream', (req, res) => {
    res.setHeader('Content-Type', 'text/event-stream');
    res.setHeader('Cache-Control', 'no-cache');
    res.setHeader('Connection', 'keep-alive');
    res.setHeader('Access-Control-Allow-Origin', '*');
    res.flushHeaders();

    // Push current session state immediately on connect
    const initPayload = JSON.stringify({
        session: activeSession,
        timestamp: new Date().toISOString()
    });
    res.write(`event: init\ndata: ${initPayload}\n\n`);

    sseClients.add(res);

    // Heartbeat to keep connection alive
    const heartbeat = setInterval(() => {
        try {
            res.write(':heartbeat\n\n');
        } catch (_) {
            clearInterval(heartbeat);
        }
    }, 25000);

    req.on('close', () => {
        sseClients.delete(res);
        clearInterval(heartbeat);
    });
});

// ─── POST /session/end ─────────────────────────────────────────────────────

router.post('/session/end', (req, res) => {
    if (!activeSession) {
        return res.json({ success: true, message: 'No active session to end' });
    }

    activeSession.status = 'ended';
    activeSession.ended_at = new Date().toISOString();

    broadcastToClients('session_ended', {
        session_id: activeSession.session_id,
        total_tags: activeSession.tags.length
    });

    const ended = activeSession;
    activeSession = null;

    res.json({ success: true, session: ended });
});

module.exports = router;
