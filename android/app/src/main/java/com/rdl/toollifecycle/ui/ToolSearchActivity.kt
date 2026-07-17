package com.rdl.toollifecycle.ui

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.text.InputType
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.rdl.toollifecycle.R
import com.rdl.toollifecycle.api.ApiResult
import com.rdl.toollifecycle.api.RetrofitClient
import com.rdl.toollifecycle.api.safeRawApiCall
import com.rdl.toollifecycle.databinding.ActivityToolSearchBinding
import com.rdl.toollifecycle.databinding.DialogSimulateScanBinding
import com.rdl.toollifecycle.models.DeptToolItem
import com.rdl.toollifecycle.models.MasterToolItem
import com.rdl.toollifecycle.models.ScannedTag
import com.rdl.toollifecycle.models.ToolSearchResult
import com.rdl.toollifecycle.rfid.RFIDHandler
import com.rdl.toollifecycle.rfid.ReaderState
import com.rdl.toollifecycle.utils.AppPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ToolSearchActivity : AppCompatActivity(), RFIDHandler.RFIDEventListener {

    private lateinit var binding: ActivityToolSearchBinding

    // ─── Tab 0 state ─────────────────────────────────────────────────────────
    private val controlNoList = mutableListOf<ControlNoEntry>()
    private val multiSeenTags = mutableSetOf<String>()

    // ─── Tab 1 state ─────────────────────────────────────────────────────────
    private val departments = mutableListOf<String>()
    private val selectedDepts = mutableSetOf<String>()
    private val deptTools = mutableListOf<DeptToolItem>()
    private var deptFoundCount = 0
    private var deptUnknownCount = 0
    private val deptSeenTags = mutableSetOf<String>()

    // ─── Tab 2 state ─────────────────────────────────────────────────────────
    private val instruments    = mutableListOf<String>()
    private val gauges         = mutableListOf<String>()
    private val selectedTypes  = mutableSetOf<String>()
    private val typeToolMap    = mutableMapOf<String, MasterToolItem>()
    private val typeSeenTags   = mutableSetOf<String>()
    private var typeFoundCount = 0
    private var typeUnknownCount = 0

    // ─── RFID ─────────────────────────────────────────────────────────────────
    private var rfidHandler: RFIDHandler? = null
    private var scanActive = false
    private var scanMode = ScanMode.NONE

    private var currentTab = 0

    // ─── Data classes ─────────────────────────────────────────────────────────

    enum class ScanMode { NONE, MULTI_LOCATE, DEPT_SCAN, TYPE_SCAN }

    data class ControlNoEntry(
        val controlNo: String,
        var toolName: String? = null,
        var rfidTag: String? = null,
        var status: EntryStatus = EntryStatus.FETCHING,
        var rowView: View? = null,
        var toolResult: ToolSearchResult? = null
    )

    enum class EntryStatus { FETCHING, FOUND, RFID_NOT_LINKED, NOT_FOUND, LOCATED }

    // ─── Lifecycle ────────────────────────────────────────────────────────────

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityToolSearchBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbar)
        supportActionBar?.apply {
            setDisplayHomeAsUpEnabled(true)
            title = "Tool Search"
        }

        setupTabButtons()
        setupTab0()
        setupTab1()
        setupTab2()

        // Connect once and keep the connection alive for the Activity's lifetime —
        // recreating Readers()/RFIDReader on every Start/Stop press is unreliable
        // and was preventing the physical trigger from ever reaching CONNECTED.
        rfidHandler = RFIDHandler(applicationContext).apply {
            eventListener = this@ToolSearchActivity
            init()
            connect()
        }
    }

    // ─── Tab switching ────────────────────────────────────────────────────────

    private fun setupTabButtons() {
        binding.btnTab0.setOnClickListener { switchTab(0) }
        binding.btnTab1.setOnClickListener { switchTab(1) }
        binding.btnTab2.setOnClickListener { switchTab(2) }
        applyTabStyle(0)
    }

    private fun switchTab(tab: Int) {
        if (tab == currentTab) return
        stopScan()
        currentTab = tab
        applyTabStyle(tab)
        binding.layoutTab0.visibility = if (tab == 0) View.VISIBLE else View.GONE
        binding.layoutTab1.visibility = if (tab == 1) View.VISIBLE else View.GONE
        binding.layoutTab2.visibility = if (tab == 2) View.VISIBLE else View.GONE
        if (tab == 1 && departments.isEmpty()) loadDepartments()
    }

    private fun applyTabStyle(selected: Int) {
        val buttons = listOf(binding.btnTab0, binding.btnTab1, binding.btnTab2)
        buttons.forEachIndexed { index, btn ->
            if (index == selected) {
                btn.backgroundTintList = ColorStateList.valueOf(Color.WHITE)
                btn.setTextColor(Color.parseColor("#2E7D32"))
                btn.strokeWidth = 0
            } else {
                btn.backgroundTintList = ColorStateList.valueOf(Color.TRANSPARENT)
                btn.setTextColor(Color.WHITE)
                btn.strokeWidth = 1.dpToPx()
                btn.strokeColor = ColorStateList.valueOf(Color.WHITE)
            }
        }
    }

    // ─── TAB 0: Multi Control Number ─────────────────────────────────────────

    private fun setupTab0() {
        binding.btnAddControlNo.setOnClickListener { addControlNoFromInput() }
        binding.etMultiControlNo.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) { addControlNoFromInput(); true } else false
        }
        binding.btnInsertDash.setOnClickListener {
            val et = binding.etMultiControlNo
            val start = et.selectionStart.coerceAtLeast(0)
            val end = et.selectionEnd.coerceAtLeast(0)
            et.text?.replace(minOf(start, end), maxOf(start, end), "-")
        }
        binding.btnClearAll.setOnClickListener {
            stopScan()
            controlNoList.clear()
            binding.containerControlNoList.removeAllViews()
            binding.cardControlNoList.visibility = View.GONE
            binding.btnStartMultiScan.visibility = View.GONE
        }
        binding.btnStartMultiScan.setOnClickListener { startMultiScan() }
        binding.btnStopMultiScan.setOnClickListener { stopScan() }
    }

    private fun addControlNoFromInput() {
        val raw = binding.etMultiControlNo.text.toString().trim().uppercase()
        if (raw.isEmpty()) {
            binding.tilMultiControlNo.error = "Enter a control number"
            return
        }
        binding.tilMultiControlNo.error = null
        if (controlNoList.any { it.controlNo == raw }) {
            binding.tilMultiControlNo.error = "Already in list"
            return
        }
        binding.etMultiControlNo.text?.clear()
        hideKeyboard()
        fetchAndAddControlNo(raw)
    }

    private fun fetchAndAddControlNo(controlNo: String) {
        val entry = ControlNoEntry(controlNo)
        controlNoList.add(entry)
        entry.rowView = createAndAddControlNoRow(entry)
        updateListCard()

        binding.layoutFetchLoading.visibility = View.VISIBLE
        binding.tvFetchStatus.text = "Fetching $controlNo..."

        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                safeRawApiCall {
                    RetrofitClient.getApiService(this@ToolSearchActivity).toolSearch(controlNo)
                }
            }
            binding.layoutFetchLoading.visibility = View.GONE
            when (result) {
                is ApiResult.Success -> {
                    val resp = result.data
                    when (resp.status) {
                        "FOUND" -> {
                            entry.toolName = resp.tool?.toolName
                            entry.rfidTag = resp.tool?.rfidTag
                            entry.toolResult = resp.tool
                            entry.status = EntryStatus.FOUND
                            playBeep()
                        }
                        "RFID_NOT_LINKED" -> {
                            entry.toolName = resp.tool?.toolName
                            entry.toolResult = resp.tool
                            entry.status = EntryStatus.RFID_NOT_LINKED
                        }
                        else -> entry.status = EntryStatus.NOT_FOUND
                    }
                }
                else -> entry.status = EntryStatus.NOT_FOUND
            }
            refreshControlNoRow(entry)
            updateListCard()
            updateScanButton()
        }
    }

    private fun updateListCard() {
        if (controlNoList.isEmpty()) {
            binding.cardControlNoList.visibility = View.GONE
            return
        }
        binding.cardControlNoList.visibility = View.VISIBLE
        val linked = controlNoList.count { it.status == EntryStatus.FOUND || it.status == EntryStatus.LOCATED }
        binding.tvListCount.text = "Added: ${controlNoList.size}   Linked: $linked"
    }

    private fun updateScanButton() {
        val hasScannable = controlNoList.any { it.status == EntryStatus.FOUND }
        binding.btnStartMultiScan.visibility =
            if (hasScannable && !scanActive) View.VISIBLE else View.GONE
    }

    private fun startMultiScan() {
        scanMode = ScanMode.MULTI_LOCATE
        multiSeenTags.clear()
        startRfid()
        binding.btnStartMultiScan.visibility = View.GONE
        binding.cardMultiScanning.visibility = View.VISIBLE
        val pending = controlNoList.count { it.status == EntryStatus.FOUND }
        binding.tvMultiScanStatus.text = "Looking for $pending tool(s). Press RFID trigger."
    }

    private fun handleMultiLocateTag(tag: ScannedTag) {
        val epc = normalizeEpc(tag.epc)
        if (multiSeenTags.contains(epc)) return
        multiSeenTags.add(epc)

        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                safeRawApiCall {
                    RetrofitClient.getApiService(this@ToolSearchActivity).resolveTags(epc)
                }
            }

            val controlNo = when (result) {
                is ApiResult.Success -> {
                    val item = result.data.data.firstOrNull()
                    if (item?.status == "FOUND") item.identity?.controlNo else null
                }
                else -> null
            }
            if (controlNo == null) return@launch  // not in interchangeability, or lookup failed

            val match = controlNoList.find { entry ->
                entry.controlNo.equals(controlNo, ignoreCase = true) &&
                        entry.status == EntryStatus.FOUND
            } ?: return@launch

            match.status = EntryStatus.LOCATED
            refreshControlNoRow(match)
            updateListCard()
            playBeep()
            val remaining = controlNoList.count { it.status == EntryStatus.FOUND }
            if (remaining == 0) {
                stopScan()
                playBeep(3)
                binding.tvMultiScanStatus.text = "All tools located!"
            } else {
                binding.tvMultiScanStatus.text = "Located! $remaining more to find."
            }
        }
    }

    // ─── Control No Row helpers ───────────────────────────────────────────────

    private fun createAndAddControlNoRow(entry: ControlNoEntry): View {
        val dp = resources.displayMetrics.density

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((12 * dp).toInt(), (10 * dp).toInt(), (12 * dp).toInt(), (10 * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                bottomMargin = (6 * dp).toInt()
            }
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F8F9FA"))
                cornerRadius = 8 * dp
                setStroke(1.dpToPx(), Color.parseColor("#E0E0E0"))
            }
            setOnClickListener {
                if (entry.status == EntryStatus.FOUND || entry.status == EntryStatus.RFID_NOT_LINKED ||
                    entry.status == EntryStatus.LOCATED) {
                    showToolDetailDialog(entry)
                }
            }
        }

        val dot = View(this).apply {
            layoutParams = LinearLayout.LayoutParams((10 * dp).toInt(), (10 * dp).toInt()).apply {
                marginEnd = (10 * dp).toInt()
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(entryDotColor(entry.status))
            }
            tag = "dot"
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
        }

        val tvControlNo = TextView(this).apply {
            text = entry.controlNo
            textSize = 14f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            setTextColor(Color.parseColor("#1A1A1A"))
        }

        val tvStatus = TextView(this).apply {
            text = entryStatusText(entry)
            textSize = 11f
            setTextColor(entryDotColor(entry.status))
            tag = "status"
        }

        content.addView(tvControlNo)
        content.addView(tvStatus)

        val btnDel = TextView(this).apply {
            text = "✕"
            textSize = 17f
            setTextColor(Color.parseColor("#BDBDBD"))
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams((36 * dp).toInt(), (36 * dp).toInt())
            setOnClickListener {
                controlNoList.remove(entry)
                binding.containerControlNoList.removeView(row)
                updateListCard()
                updateScanButton()
            }
        }

        row.addView(dot)
        row.addView(content)
        row.addView(btnDel)
        binding.containerControlNoList.addView(row)
        return row
    }

    private fun refreshControlNoRow(entry: ControlNoEntry) {
        val row = entry.rowView ?: return
        val dot = row.findViewWithTag<View>("dot")
        val tvStatus = row.findViewWithTag<TextView>("status")
        (dot.background as? GradientDrawable)?.setColor(entryDotColor(entry.status))
        tvStatus.text = entryStatusText(entry)
        tvStatus.setTextColor(entryDotColor(entry.status))
    }

    private fun entryDotColor(status: EntryStatus): Int = when (status) {
        EntryStatus.FETCHING -> Color.parseColor("#9E9E9E")
        EntryStatus.FOUND -> Color.parseColor("#2E7D32")
        EntryStatus.LOCATED -> Color.parseColor("#1565C0")
        EntryStatus.RFID_NOT_LINKED -> Color.parseColor("#F57F17")
        EntryStatus.NOT_FOUND -> Color.parseColor("#E53935")
    }

    private fun entryStatusText(entry: ControlNoEntry): String = when (entry.status) {
        EntryStatus.FETCHING -> "Fetching info..."
        EntryStatus.FOUND -> "${entry.toolName ?: "Tool found"} — Ready to locate"
        EntryStatus.LOCATED -> "✓ LOCATED  ${entry.toolName ?: ""}"
        EntryStatus.RFID_NOT_LINKED -> "${entry.toolName ?: "Tool"} — No RFID linked"
        EntryStatus.NOT_FOUND -> "Not found in system"
    }

    // ─── Tool Detail Popup ────────────────────────────────────────────────────

    private fun showToolDetailDialog(entry: ControlNoEntry) {
        val dp = resources.displayMetrics.density
        val tool = entry.toolResult

        val scroll = ScrollView(this)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((20 * dp).toInt(), (16 * dp).toInt(), (20 * dp).toInt(), (8 * dp).toInt())
        }
        scroll.addView(container)

        // ── Header: icon + "Tool Found" / "RFID Not Linked" ──────────────────
        val headerColor = when (entry.status) {
            EntryStatus.LOCATED -> "#1565C0"
            EntryStatus.RFID_NOT_LINKED -> "#F57F17"
            else -> "#2E7D32"
        }
        val headerText = when (entry.status) {
            EntryStatus.LOCATED -> "Tool Located"
            EntryStatus.RFID_NOT_LINKED -> "RFID Not Linked"
            else -> "Tool Found"
        }

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                bottomMargin = (12 * dp).toInt()
            }
        }
        val tvHeaderLabel = TextView(this).apply {
            text = headerText
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor(headerColor))
        }
        headerRow.addView(tvHeaderLabel)
        container.addView(headerRow)

        // ── Tool Name ─────────────────────────────────────────────────────────
        val tvToolName = TextView(this).apply {
            text = tool?.toolName ?: entry.toolName ?: entry.controlNo
            textSize = 20f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#1A1A1A"))
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                bottomMargin = (16 * dp).toInt()
            }
        }
        container.addView(tvToolName)

        // ── Detail grid (2 columns) ───────────────────────────────────────────
        fun detailField(label: String, value: String?): LinearLayout {
            return LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply {
                    bottomMargin = (10 * dp).toInt()
                }
                addView(TextView(this@ToolSearchActivity).apply {
                    text = label
                    textSize = 10f
                    setTextColor(Color.parseColor("#9E9E9E"))
                    typeface = Typeface.DEFAULT_BOLD
                    letterSpacing = 0.05f
                })
                addView(TextView(this@ToolSearchActivity).apply {
                    text = value?.takeIf { it.isNotBlank() } ?: "—"
                    textSize = 13f
                    setTextColor(Color.parseColor("#212121"))
                })
            }
        }

        val pairs = listOf(
            "Control No" to (tool?.controlNo ?: entry.controlNo),
            "Category" to tool?.category,
            "Type" to tool?.typeName,
            "Status" to tool?.linkStatus,
            "Colour" to tool?.colour,
            "Department" to tool?.department,
            "Cycle" to tool?.cycleName,
            "Size" to tool?.sizeRange
        )

        pairs.chunked(2).forEach { pair ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
            }
            pair.forEach { (label, value) -> row.addView(detailField(label, value)) }
            if (pair.size == 1) {
                row.addView(LinearLayout(this).apply {
                    layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
                })
            }
            container.addView(row)
        }

        // ── Divider ───────────────────────────────────────────────────────────
        container.addView(View(this).apply {
            setBackgroundColor(Color.parseColor("#E0E0E0"))
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, 1).apply {
                topMargin = (4 * dp).toInt()
                bottomMargin = (10 * dp).toInt()
            }
        })

        // ── RFID Tag ──────────────────────────────────────────────────────────
        val rfid = tool?.rfidTag ?: entry.rfidTag
        val rfidRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                bottomMargin = (4 * dp).toInt()
            }
        }
        rfidRow.addView(TextView(this).apply {
            text = "RFID: "
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#616161"))
        })
        rfidRow.addView(TextView(this).apply {
            text = rfid?.takeIf { it.isNotBlank() } ?: "Not linked"
            textSize = 13f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
            setTextColor(if (!rfid.isNullOrBlank()) Color.parseColor("#1A1A1A") else Color.parseColor("#E53935"))
        })
        container.addView(rfidRow)

        val dialog = AlertDialog.Builder(this)
            .setView(scroll)
            .create()

        // ── FIND IN DRAWERS button (only when RFID is linked) ─────────────────
        if (!rfid.isNullOrBlank() && entry.status != EntryStatus.RFID_NOT_LINKED) {
            val btnFind = com.google.android.material.button.MaterialButton(this).apply {
                text = "FIND IN DRAWERS"
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                backgroundTintList = ColorStateList.valueOf(Color.parseColor("#1565C0"))
                cornerRadius = (12 * dp).toInt()
                layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, (52 * dp).toInt()).apply {
                    topMargin = (12 * dp).toInt()
                }
                setOnClickListener {
                    dialog.dismiss()
                    if (!scanActive) startMultiScan()
                }
            }
            container.addView(btnFind)
        }

        dialog.show()
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.92).toInt(),
            android.view.ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    // ─── TAB 1: Department Search ─────────────────────────────────────────────

    private fun setupTab1() {
        binding.btnSelectDepts.setOnClickListener { showDeptPickerDialog() }
        binding.btnStartDeptScan.setOnClickListener { startDeptScan() }
        binding.btnStopDeptScan.setOnClickListener { stopScan() }
        binding.btnSimulateDeptScan.setOnClickListener { showDeptSimulateDialog() }
        binding.toggleDeptFilter.addOnButtonCheckedListener { _, _, isChecked ->
            if (isChecked) {
                applyDeptFilter()
            }
        }
    }

    private fun applyDeptFilter() {
        val filter = when (binding.toggleDeptFilter.checkedButtonId) {
            R.id.btnFilterMatched -> "MATCHED"
            R.id.btnFilterUnknown -> "UNKNOWN"
            else -> "ALL"
        }
        for (i in 0 until binding.containerDeptResults.childCount) {
            val child = binding.containerDeptResults.getChildAt(i)
            val tagStr = child.tag as? String
            if (filter == "ALL") {
                child.visibility = View.VISIBLE
            } else {
                child.visibility = if (tagStr == filter) View.VISIBLE else View.GONE
            }
        }
    }

    private fun loadDepartments() {
        binding.layoutDeptLoading.visibility = View.VISIBLE
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                safeRawApiCall {
                    RetrofitClient.getApiService(this@ToolSearchActivity).getDepartments()
                }
            }
            binding.layoutDeptLoading.visibility = View.GONE
            if (result is ApiResult.Success) {
                departments.clear()
                departments.addAll(result.data.data)
                updateDeptButton()
            }
        }
    }

    private fun updateDeptButton() {
        binding.btnSelectDepts.text = when {
            selectedDepts.isEmpty() -> "ALL DEPARTMENTS  ▼"
            selectedDepts.size == 1 -> "${selectedDepts.first()}  ▼"
            else -> "${selectedDepts.size} DEPARTMENTS SELECTED  ▼"
        }
    }

    private fun showDeptPickerDialog() {
        if (departments.isEmpty()) {
            Toast.makeText(this, "Loading departments...", Toast.LENGTH_SHORT).show()
            return
        }
        val items = departments.toTypedArray()
        val checked = items.map { selectedDepts.contains(it) }.toBooleanArray()

        AlertDialog.Builder(this)
            .setTitle("Select Departments")
            .setMultiChoiceItems(items, checked) { _, which, isChecked ->
                checked[which] = isChecked
            }
            .setPositiveButton("Apply") { _, _ ->
                selectedDepts.clear()
                items.forEachIndexed { i, name -> if (checked[i]) selectedDepts.add(name) }
                updateDeptButton()
            }
            .setNeutralButton("Clear All") { _, _ ->
                selectedDepts.clear()
                updateDeptButton()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun startDeptScan() {
        val deptLabel = when {
            selectedDepts.isEmpty() -> "ALL"
            selectedDepts.size == 1 -> selectedDepts.first()
            else -> "${selectedDepts.size} Depts"
        }
        binding.layoutDeptLoading.visibility = View.VISIBLE
        lifecycleScope.launch {
            val combinedTools = mutableListOf<DeptToolItem>()
            val deptsToFetch = if (selectedDepts.isEmpty()) listOf("ALL") else selectedDepts.toList()

            for (dept in deptsToFetch) {
                val result = withContext(Dispatchers.IO) {
                    safeRawApiCall {
                        RetrofitClient.getApiService(this@ToolSearchActivity).getDeptTools(dept)
                    }
                }
                if (result is ApiResult.Success) {
                    val existingKeys = combinedTools.map { it.rfidTag?.uppercase() }.toSet()
                    result.data.data.forEach { item ->
                        if (!existingKeys.contains(item.rfidTag?.uppercase())) {
                            combinedTools.add(item)
                        }
                    }
                }
            }

            binding.layoutDeptLoading.visibility = View.GONE
            if (combinedTools.isEmpty()) {
                Toast.makeText(this@ToolSearchActivity, "No tools found for selected departments", Toast.LENGTH_SHORT).show()
                return@launch
            }
            deptTools.clear()
            deptTools.addAll(combinedTools)
            deptFoundCount = 0
            deptUnknownCount = 0
            deptSeenTags.clear()
            binding.containerDeptResults.removeAllViews()
            binding.tvDeptFound.text = "Matched: 0"
            binding.tvDeptUnknown.text = "Unknown: 0"
            binding.tvDeptResultHeader.text = "DEPT: $deptLabel — Scanning..."
            binding.cardDeptResults.visibility = View.VISIBLE
            binding.btnStopDeptScan.visibility = View.VISIBLE
            scanMode = ScanMode.DEPT_SCAN
            startRfid()
        }
    }

    private fun showDeptSimulateDialog() {
        val input = EditText(this).apply {
            hint = "Enter EPC (e.g. E2806894000040…)"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
            setPadding(48, 32, 48, 16)
        }
        AlertDialog.Builder(this)
            .setTitle("Simulate RFID Scan")
            .setMessage("Enter tag EPC to simulate a scan in the department results:")
            .setView(input)
            .setPositiveButton("Scan") { _, _ ->
                val epc = input.text.toString().trim().uppercase()
                if (epc.isNotEmpty()) {
                    if (scanMode != ScanMode.DEPT_SCAN) {
                        Toast.makeText(this, "Start RFID Scan first", Toast.LENGTH_SHORT).show()
                    } else {
                        handleDeptScanTag(ScannedTag(epc = epc, rssi = -55, antenna = 1))
                    }
                } else {
                    Toast.makeText(this, "Enter an EPC", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun handleDeptScanTag(tag: ScannedTag) {
        val epc = normalizeEpc(tag.epc)
        if (deptSeenTags.contains(epc)) return
        deptSeenTags.add(epc)

        val matched = deptTools.find { normalizeEpc(it.rfidTag ?: "") == epc }
        runOnUiThread {
            if (matched != null) {
                deptFoundCount++
                binding.tvDeptFound.text = "Matched: $deptFoundCount"
                addDeptResultRow(epc, matched)
                playBeep()
            } else {
                deptUnknownCount++
                binding.tvDeptUnknown.text = "Unknown: $deptUnknownCount"
                addDeptResultRow(epc, null)
            }
        }
    }

    private fun addDeptResultRow(epc: String, tool: DeptToolItem?) {
        val dp = resources.displayMetrics.density
        val isMatched = tool != null
        val tagString = if (isMatched) "MATCHED" else "UNKNOWN"

        val row = LinearLayout(this).apply {
            tag = tagString
            val filter = when (binding.toggleDeptFilter.checkedButtonId) {
                R.id.btnFilterMatched -> "MATCHED"
                R.id.btnFilterUnknown -> "UNKNOWN"
                else -> "ALL"
            }
            visibility = if (filter == "ALL" || filter == tagString) View.VISIBLE else View.GONE

            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((12 * dp).toInt(), (10 * dp).toInt(), (12 * dp).toInt(), (10 * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                bottomMargin = (6 * dp).toInt()
            }
            background = GradientDrawable().apply {
                setColor(if (isMatched) Color.parseColor("#E8F5E9") else Color.parseColor("#FFF3E0"))
                cornerRadius = 8 * dp
            }
        }

        val dot = View(this).apply {
            layoutParams = LinearLayout.LayoutParams((10 * dp).toInt(), (10 * dp).toInt()).apply {
                marginEnd = (10 * dp).toInt()
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (isMatched) Color.parseColor("#2E7D32") else Color.parseColor("#E65100"))
            }
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
        }

        val tvName = TextView(this).apply {
            text = if (isMatched) "${tool!!.instrumentName ?: "Tool"}  •  ${tool.controlNo ?: ""}"
            else "Unknown Tag"
            textSize = 13f
            setTextColor(if (isMatched) Color.parseColor("#2E7D32") else Color.parseColor("#E65100"))
            setTypeface(null, Typeface.BOLD)
        }

        val tvDetail = TextView(this).apply {
            text = if (isMatched) "Dept: ${tool!!.department ?: "—"}   Cycle: ${tool.cycleName ?: "—"}   Status: ${tool.status ?: "—"}"
            else "EPC: ${epc.take(20)}${if (epc.length > 20) "…" else ""}"
            textSize = 11f
            setTextColor(Color.parseColor("#757575"))
        }

        content.addView(tvName)
        content.addView(tvDetail)
        row.addView(dot)
        row.addView(content)
        binding.containerDeptResults.addView(row)
    }

    // ─── TAB 2: Type Filter Scan ──────────────────────────────────────────────

    private fun setupTab2() {
        binding.btnSelectTypes.setOnClickListener { showTypeSelectionDialog() }
        binding.btnStartTypeScan.setOnClickListener { startTypeScan() }
        binding.btnStopTypeScan.setOnClickListener { stopScan() }
        binding.toggleTypeFilter.addOnButtonCheckedListener { _, _, isChecked ->
            if (isChecked) {
                applyTypeFilter()
            }
        }
        loadTypeCategories()
    }

    private fun applyTypeFilter() {
        val filter = when (binding.toggleTypeFilter.checkedButtonId) {
            R.id.btnTypeFilterMatched -> "MATCHED"
            R.id.btnTypeFilterUnknown -> "UNKNOWN"
            else -> "ALL"
        }
        for (i in 0 until binding.containerTypeResults.childCount) {
            val child = binding.containerTypeResults.getChildAt(i)
            val tagStr = child.tag as? String
            if (filter == "ALL") {
                child.visibility = View.VISIBLE
            } else {
                child.visibility = if (tagStr == filter) View.VISIBLE else View.GONE
            }
        }
    }

    private fun loadTypeCategories(onLoaded: (() -> Unit)? = null) {
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                safeRawApiCall {
                    RetrofitClient.getApiService(this@ToolSearchActivity).getTypeCategories()
                }
            }
            if (result is ApiResult.Success) {
                instruments.clear()
                gauges.clear()
                instruments.addAll(result.data.data.instruments)
                gauges.addAll(result.data.data.gauges)
                onLoaded?.invoke()
            } else {
                Toast.makeText(
                    this@ToolSearchActivity,
                    "Failed to load types. Check server connection.",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun updateTypeButton() {
        binding.btnSelectTypes.text = when {
            selectedTypes.isEmpty() -> "SELECT INSTRUMENTS & GAUGES  ▼"
            selectedTypes.size == 1 -> "${selectedTypes.first()}  ▼"
            else -> "${selectedTypes.size} TYPES SELECTED  ▼"
        }
    }

    private fun showTypeSelectionDialog() {
        if (instruments.isEmpty() && gauges.isEmpty()) {
            Toast.makeText(this, "Loading types, please wait...", Toast.LENGTH_SHORT).show()
            loadTypeCategories(onLoaded = { showTypeSelectionDialog() })
            return
        }

        val dp = resources.displayMetrics.density

        // Track checked state
        val instrChecked = instruments.map { selectedTypes.contains(it) }.toBooleanArray()
        val gaugeChecked = gauges.map { selectedTypes.contains(it) }.toBooleanArray()

        val columnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding((8 * dp).toInt(), (4 * dp).toInt(), (8 * dp).toInt(), (4 * dp).toInt())
        }

        // ── Left column: Instruments ──────────────────────────────────────────
        val leftCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply {
                marginEnd = (8 * dp).toInt()
            }
        }
        val tvInstr = TextView(this).apply {
            text = "INSTRUMENTS"
            textSize = 11f
            setTextColor(Color.parseColor("#2E7D32"))
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, (6 * dp).toInt())
        }
        leftCol.addView(tvInstr)
        instruments.forEachIndexed { i, name ->
            val cb = CheckBox(this).apply {
                text = name
                isChecked = instrChecked[i]
                textSize = 13f
                setTextColor(Color.parseColor("#1A1A1A"))
                setOnCheckedChangeListener { _, checked -> instrChecked[i] = checked }
            }
            leftCol.addView(cb)
        }
        if (instruments.isEmpty()) {
            leftCol.addView(TextView(this).apply {
                text = "None"
                textSize = 12f
                setTextColor(Color.parseColor("#9E9E9E"))
            })
        }

        // ── Right column: Gauges ──────────────────────────────────────────────
        val rightCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
        }
        val tvGauge = TextView(this).apply {
            text = "GAUGES"
            textSize = 11f
            setTextColor(Color.parseColor("#2E7D32"))
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, (6 * dp).toInt())
        }
        rightCol.addView(tvGauge)
        gauges.forEachIndexed { i, name ->
            val cb = CheckBox(this).apply {
                text = name
                isChecked = gaugeChecked[i]
                textSize = 13f
                setTextColor(Color.parseColor("#1A1A1A"))
                setOnCheckedChangeListener { _, checked -> gaugeChecked[i] = checked }
            }
            rightCol.addView(cb)
        }
        if (gauges.isEmpty()) {
            rightCol.addView(TextView(this).apply {
                text = "None"
                textSize = 12f
                setTextColor(Color.parseColor("#9E9E9E"))
            })
        }

        columnRow.addView(leftCol)
        columnRow.addView(rightCol)

        val scroll = ScrollView(this).apply {
            addView(columnRow)
        }

        AlertDialog.Builder(this)
            .setTitle("Select Instruments & Gauges")
            .setView(scroll)
            .setPositiveButton("Apply") { _, _ ->
                selectedTypes.clear()
                instruments.forEachIndexed { i, name -> if (instrChecked[i]) selectedTypes.add(name) }
                gauges.forEachIndexed { i, name -> if (gaugeChecked[i]) selectedTypes.add(name) }
                updateTypeButton()
            }
            .setNeutralButton("Clear All") { _, _ ->
                selectedTypes.clear()
                updateTypeButton()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun startTypeScan() {
        if (selectedTypes.isEmpty()) {
            Toast.makeText(this, "Select at least one instrument or gauge type", Toast.LENGTH_SHORT).show()
            return
        }
        val label = if (selectedTypes.size == 1) selectedTypes.first() else "${selectedTypes.size} types"
        binding.layoutMasterLoading.visibility = View.VISIBLE
        binding.cardTypeResults.visibility = View.GONE

        lifecycleScope.launch {
            val allTools = mutableListOf<MasterToolItem>()
            for (type in selectedTypes) {
                val result = withContext(Dispatchers.IO) {
                    safeRawApiCall {
                        RetrofitClient.getApiService(this@ToolSearchActivity).masterSearch(type)
                    }
                }
                if (result is ApiResult.Success) allTools.addAll(result.data.data)
            }

            binding.layoutMasterLoading.visibility = View.GONE

            typeToolMap.clear()
            allTools.forEach { tool ->
                val tag = tool.rfidTag?.let { normalizeEpc(it) }
                if (!tag.isNullOrBlank()) typeToolMap[tag] = tool
            }

            typeFoundCount = 0
            typeUnknownCount = 0
            typeSeenTags.clear()
            binding.containerTypeResults.removeAllViews()
            binding.tvTypeFound.text = "Matched: 0"
            binding.tvTypeUnknown.text = "Unknown: 0"
            binding.tvTypeResultHeader.text = "TYPES: $label — Scanning..."
            binding.cardTypeResults.visibility = View.VISIBLE
            binding.btnStopTypeScan.visibility = View.VISIBLE

            scanMode = ScanMode.TYPE_SCAN
            startRfid()
        }
    }

    private fun handleTypeScanTag(tag: ScannedTag) {
        val epc = normalizeEpc(tag.epc)
        if (typeSeenTags.contains(epc)) return
        typeSeenTags.add(epc)

        val matched = typeToolMap[epc]
        runOnUiThread {
            if (matched != null) {
                typeFoundCount++
                binding.tvTypeFound.text = "Matched: $typeFoundCount"
                addTypeScanRow(epc, matched)
                playBeep()
            } else {
                typeUnknownCount++
                binding.tvTypeUnknown.text = "Unknown: $typeUnknownCount"
                addTypeScanRow(epc, null)
            }
        }
    }

    private fun addTypeScanRow(epc: String, tool: MasterToolItem?) {
        val dp = resources.displayMetrics.density
        val isMatched = tool != null
        val tagString = if (isMatched) "MATCHED" else "UNKNOWN"

        val row = LinearLayout(this).apply {
            tag = tagString
            val filter = when (binding.toggleTypeFilter.checkedButtonId) {
                R.id.btnTypeFilterMatched -> "MATCHED"
                R.id.btnTypeFilterUnknown -> "UNKNOWN"
                else -> "ALL"
            }
            visibility = if (filter == "ALL" || filter == tagString) View.VISIBLE else View.GONE

            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((12 * dp).toInt(), (10 * dp).toInt(), (12 * dp).toInt(), (10 * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                bottomMargin = (6 * dp).toInt()
            }
            background = GradientDrawable().apply {
                setColor(if (isMatched) Color.parseColor("#E8F5E9") else Color.parseColor("#FFF3E0"))
                cornerRadius = 8 * dp
                setStroke(1.dpToPx(), if (isMatched) Color.parseColor("#A5D6A7") else Color.parseColor("#FFCC80"))
            }
        }

        val dot = View(this).apply {
            layoutParams = LinearLayout.LayoutParams((10 * dp).toInt(), (10 * dp).toInt()).apply {
                marginEnd = (10 * dp).toInt()
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (isMatched) Color.parseColor("#2E7D32") else Color.parseColor("#E65100"))
            }
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
        }

        val tvName = TextView(this).apply {
            text = if (isMatched)
                "${tool!!.toolName ?: tool.typeName ?: "Tool"}  •  ${tool.controlNo ?: ""}"
            else
                "Unknown Tag"
            textSize = 13f
            setTextColor(if (isMatched) Color.parseColor("#2E7D32") else Color.parseColor("#E65100"))
            setTypeface(null, Typeface.BOLD)
        }

        val tvDetail = TextView(this).apply {
            text = if (isMatched)
                "Type: ${tool!!.typeName ?: "—"}   Dept: ${tool.department ?: "—"}   Status: ${tool.status ?: "—"}"
            else
                "EPC: ${epc.take(20)}${if (epc.length > 20) "…" else ""}"
            textSize = 11f
            setTextColor(Color.parseColor("#757575"))
        }

        content.addView(tvName)
        content.addView(tvDetail)
        row.addView(dot)
        row.addView(content)
        binding.containerTypeResults.addView(row)
    }

    // ─── RFID ─────────────────────────────────────────────────────────────────

    private fun startRfid() {
        scanActive = true
        if (rfidHandler == null) {
            Log.e(TAG, "RFID handler not initialized")
            Toast.makeText(this, "RFID scanner not available", Toast.LENGTH_SHORT).show()
        }
    }

    private fun stopScan() {
        if (!scanActive) return
        scanActive = false
        val prevMode = scanMode
        scanMode = ScanMode.NONE
        try {
            rfidHandler?.stopInventory()
        } catch (e: Throwable) {
            Log.e(TAG, "Stop scan error: ${e.message}")
        }

        when (prevMode) {
            ScanMode.MULTI_LOCATE -> {
                binding.cardMultiScanning.visibility = View.GONE
                updateScanButton()
            }
            ScanMode.DEPT_SCAN -> {
                val header = binding.tvDeptResultHeader.text.toString()
                if (header.endsWith("— Scanning...")) {
                    binding.tvDeptResultHeader.text = header.replace("— Scanning...", "— Done")
                }
                binding.btnStopDeptScan.visibility = View.GONE
            }
            ScanMode.TYPE_SCAN -> {
                val header = binding.tvTypeResultHeader.text.toString()
                if (header.endsWith("— Scanning...")) {
                    binding.tvTypeResultHeader.text = header.replace("— Scanning...", "— Done")
                }
                binding.btnStopTypeScan.visibility = View.GONE
            }
            else -> {}
        }
    }

    override fun onTagRead(tag: ScannedTag) {
        if (!scanActive) return
        when (scanMode) {
            ScanMode.MULTI_LOCATE -> handleMultiLocateTag(tag)
            ScanMode.DEPT_SCAN -> handleDeptScanTag(tag)
            ScanMode.TYPE_SCAN -> handleTypeScanTag(tag)
            else -> {}
        }
    }

    override fun onStateChanged(state: ReaderState) {
        Log.d(TAG, "RFID state: $state")
    }

    override fun onError(message: String) {
        Log.e(TAG, "RFID error: $message")
        val noReader = message.contains("No RFID reader found", ignoreCase = true) ||
                message.contains("not available", ignoreCase = true)
        if (noReader) {
            // No physical reader — keep the scan session alive so "Simulate RFID Scan" still works.
            runOnUiThread {
                Toast.makeText(
                    this,
                    "No RFID reader found — use ⋮ Simulate to test without hardware",
                    Toast.LENGTH_LONG
                ).show()
            }
            return
        }
        if (scanActive) runOnUiThread { stopScan() }
    }

    // ─── Helpers ──────────────────────────────────────────────────────────────

    private fun playBeep(times: Int = 1) {
        if (!AppPreferences.isBeepEnabled(this)) return
        try {
            val toneGen = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 100)
            repeat(times) { i ->
                binding.root.postDelayed({
                    toneGen.startTone(ToneGenerator.TONE_PROP_BEEP, 200)
                }, i * 300L)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Beep error: ${e.message}")
        }
    }

    private fun hideKeyboard() {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        val focused = currentFocus ?: return
        imm.hideSoftInputFromWindow(focused.windowToken, 0)
    }

    private fun normalizeEpc(epc: String) = epc.replace("\\s+".toRegex(), "").uppercase()

    private fun Int.dpToPx(): Int = (this * resources.displayMetrics.density).toInt()

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.tool_search_menu, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.action_simulate -> { showSimulateDialog(); true }
            else -> super.onOptionsItemSelected(item)
        }
    }

    // ─── Simulate ─────────────────────────────────────────────────────────────

    private fun generateRandomEpc(): String {
        val hex = "0123456789ABCDEF"
        return "E280" + (1..12).map { hex.random() }.joinToString("")
    }

    private fun showSimulateDialog() {
        val dialogBinding = DialogSimulateScanBinding.inflate(layoutInflater)
        dialogBinding.etEpc.setText(generateRandomEpc())

        dialogBinding.btnRandomEpc.setOnClickListener {
            dialogBinding.etEpc.setText(generateRandomEpc())
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle("Simulate RFID Scan")
            .setView(dialogBinding.root)
            .setPositiveButton("Add Tag") { _, _ ->
                val epc = dialogBinding.etEpc.text.toString().trim().uppercase()
                if (epc.isNotEmpty()) simulateTagForCurrentTab(epc)
                else Toast.makeText(this, "Enter an EPC", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Close", null)
            .create()

        dialogBinding.btnSimulate5.setOnClickListener { addTagsWithDelay(5); dialog.dismiss() }
        dialogBinding.btnSimulate10.setOnClickListener { addTagsWithDelay(10); dialog.dismiss() }

        dialog.show()
    }

    private fun simulateTagForCurrentTab(epc: String) {
        val tag = ScannedTag(epc = epc, rssi = -55, antenna = 1)
        when (scanMode) {
            ScanMode.MULTI_LOCATE -> handleMultiLocateTag(tag)
            ScanMode.DEPT_SCAN    -> handleDeptScanTag(tag)
            ScanMode.TYPE_SCAN    -> handleTypeScanTag(tag)
            ScanMode.NONE         -> Toast.makeText(this, "Start an RFID scan first", Toast.LENGTH_SHORT).show()
        }
    }

    private fun addTagsWithDelay(count: Int) {
        val handler = Handler(Looper.getMainLooper())
        repeat(count) { i ->
            handler.postDelayed({ simulateTagForCurrentTab(generateRandomEpc()) }, i * 400L)
        }
        Toast.makeText(this, "Simulating $count tags…", Toast.LENGTH_SHORT).show()
    }

    override fun onSupportNavigateUp(): Boolean {
        onBackPressedDispatcher.onBackPressed()
        return true
    }

    override fun onDestroy() {
        stopScan()
        rfidHandler?.dispose()
        rfidHandler = null
        super.onDestroy()
    }

    companion object {
        private const val TAG = "ToolSearch"
    }
}
